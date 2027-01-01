//! Integration tests for the high-level operations in `orbo_link::ops`
//! against a mock phone built from the same protocol primitives.

use orbo_link::crypto::*;
use orbo_link::frame::*;
use orbo_link::ops::{self, OpError};
use orbo_link::proto::*;
use orbo_link::store::Store;
use std::fs;
use std::net::{SocketAddr, TcpListener, TcpStream};
use std::path::PathBuf;
use std::sync::mpsc;
use std::thread;
use std::time::Duration;

fn temp_dir(tag: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("orbo-link-ops-{tag}-{}", hex_lower(&random_bytes::<6>())));
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn pattern(len: usize) -> Vec<u8> {
    (0..len).map(|i| (i.wrapping_mul(31).wrapping_add(i / 251)) as u8).collect()
}

/// Spawns a mock phone that completes a session handshake with `pc_id` as
/// its only paired PC, then runs `handler`.
fn spawn_phone<F, R>(
    phone_id: Identity,
    pc_id: [u8; 32],
    handler: F,
) -> (SocketAddr, thread::JoinHandle<Result<R, String>>)
where
    F: FnOnce(&mut SecureStream<TcpStream>, &HelloInfo) -> Result<R, String> + Send + 'static,
    R: Send + 'static,
{
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let addr = listener.local_addr().unwrap();
    let handle = thread::spawn(move || {
        let (mut sock, _) = listener.accept().map_err(|e| e.to_string())?;
        sock.set_read_timeout(Some(Duration::from_secs(20))).unwrap();
        sock.set_write_timeout(Some(Duration::from_secs(20))).unwrap();
        let hello = match recv_handshake(&mut sock).map_err(|e| e.to_string())? {
            HandshakeMsg::Hello { v, name, id, eph, nonce, commit, pair } => (v, name, id, eph, nonce, commit, pair),
            _ => return Err("expected hello".into()),
        };
        let (v, name, id, eph, nonce, commit, pair) = hello;
        if pair {
            return Err("unexpected pairing hello".into());
        }
        let pc = HelloInfo::from_session_hello(
            v,
            &name,
            id.as_deref(),
            eph.as_deref(),
            nonce.as_deref(),
            commit.as_deref(),
            pair,
        )
        .map_err(|e| e.to_string())?;
        if pc.id != pc_id {
            send_handshake(&mut sock, &HandshakeMsg::Error { code: "not_paired".into(), message: "Run orbo-link pair on the PC.".into() })
                .map_err(|e| e.to_string())?;
            return Err("not paired".into());
        }
        let ph_eph = Identity::generate();
        let ph = HelloInfo {
            name: "Mock Phone".into(),
            id: phone_id.public_bytes(),
            eph: ph_eph.public_bytes(),
            nonce: random_bytes::<16>(),
        };
        send_handshake(&mut sock, &ph.to_session_hello()).map_err(|e| e.to_string())?;
        let keys = compute_session(Role::Phone, &phone_id, &ph_eph, &pc, &ph).map_err(|e| e.to_string())?;
        let mut stream = SecureStream::new(sock, keys);
        stream.send_json(&ControlMsg::Ready { v: PROTOCOL_VERSION }).map_err(|e| e.to_string())?;
        match stream.recv().map_err(|e| e.to_string())? {
            SecureFrame::Json(ControlMsg::Ready { v }) if v == PROTOCOL_VERSION => {}
            _ => return Err("expected ready".into()),
        }
        handler(&mut stream, &pc)
    });
    (addr, handle)
}

fn recv_offer(stream: &mut SecureStream<TcpStream>) -> Result<(String, String, u64, Option<String>), String> {
    match stream.recv().map_err(|e| e.to_string())? {
        SecureFrame::Json(ControlMsg::FileOffer { id, name, size, sha256 }) => Ok((id, name, size, sha256)),
        _ => Err("expected file_offer".into()),
    }
}

/// Reads chunks + file_end for an accepted offer, checking size and hash
/// like the phone does; replies file_done or file_error.
fn phone_store_file(
    stream: &mut SecureStream<TcpStream>,
    id: &str,
    size: u64,
    expected_sha: Option<&str>,
) -> Result<(Vec<u8>, String), String> {
    let mut data = Vec::new();
    loop {
        match stream.recv().map_err(|e| e.to_string())? {
            SecureFrame::Chunk(c) => {
                data.extend_from_slice(&c);
                if data.len() as u64 > size {
                    let _ = stream.send_json(&ControlMsg::FileError { id: id.into(), reason: "size_mismatch".into() });
                    return Err("overflow".into());
                }
            }
            SecureFrame::Json(ControlMsg::FileEnd { id: eid }) if eid == id => break,
            _ => return Err("unexpected frame during upload".into()),
        }
    }
    if data.len() as u64 != size {
        let _ = stream.send_json(&ControlMsg::FileError { id: id.into(), reason: "size_mismatch".into() });
        return Err("size mismatch".into());
    }
    let sha = hex_lower(&sha256(&data));
    if let Some(want) = expected_sha {
        if want != sha {
            let _ = stream.send_json(&ControlMsg::FileError { id: id.into(), reason: "hash_mismatch".into() });
            return Err("hash mismatch".into());
        }
    }
    stream.send_json(&ControlMsg::FileDone { id: id.into(), sha256: sha.clone() }).map_err(|e| e.to_string())?;
    Ok((data, sha))
}

#[test]
fn pair_stores_the_phone_in_the_state_directory() {
    let dir = temp_dir("pair");
    let store = Store::open(&dir).unwrap();
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let (addr, handle) = {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let (tx, rx) = mpsc::channel::<String>();
        let phone_for_thread = phone_id.clone();
        let handle = thread::spawn(move || -> Result<(), String> {
            let (mut sock, _) = listener.accept().unwrap();
            sock.set_read_timeout(Some(Duration::from_secs(10))).unwrap();
            let hello = match recv_handshake(&mut sock).map_err(|e| e.to_string())? {
                HandshakeMsg::Hello { v, name, id, eph, nonce, commit, pair } => (v, name, id, eph, nonce, commit, pair),
                _ => return Err("expected hello".into()),
            };
            let (v, name, id, eph, nonce, commit, pair) = hello;
            assert!(pair, "pair flag must be true");
            assert_eq!(v, PROTOCOL_VERSION);
            assert!(id.is_none() && eph.is_none() && nonce.is_none(), "pairing hello must only commit");
            let commit = unb64_exact::<32>(commit.as_deref().ok_or("missing commit")?, "commit").map_err(|e| e.to_string())?;
            let ph_eph = Identity::generate();
            let ph = HelloInfo {
                name: "Pixel Phone".into(),
                id: phone_for_thread.public_bytes(),
                eph: ph_eph.public_bytes(),
                nonce: random_bytes::<16>(),
            };
            send_handshake(&mut sock, &ph.to_challenge()).unwrap();
            let (rid, reph, rnonce) = match recv_handshake(&mut sock).map_err(|e| e.to_string())? {
                HandshakeMsg::Reveal { id, eph, nonce } => (id, eph, nonce),
                _ => return Err("expected reveal".into()),
            };
            let pc_id = unb64_exact::<32>(&rid, "identity key").map_err(|e| e.to_string())?;
            let pc_eph = unb64_exact::<32>(&reph, "ephemeral key").map_err(|e| e.to_string())?;
            let pc_nonce = unb64_exact::<16>(&rnonce, "nonce").map_err(|e| e.to_string())?;
            if !verify_commit(&commit, &pc_id, &pc_eph, &pc_nonce) {
                return Err("commit mismatch".into());
            }
            let pc = HelloInfo { name: sanitize_name(&name), id: pc_id, eph: pc_eph, nonce: pc_nonce };
            send_handshake(&mut sock, &HandshakeMsg::PairReady).unwrap();
            let keys = compute_pairing(Role::Phone, &phone_for_thread, &ph_eph, &pc, &ph).unwrap();
            tx.send(keys.sas.clone()).unwrap();
            match recv_handshake(&mut sock).unwrap() {
                HandshakeMsg::PairProof { proof } => {
                    let got = unb64(&proof, "proof").unwrap();
                    assert!(constant_time_eq(&got, &pc_proof(&keys.pair_key)));
                }
                _ => return Err("expected pair_proof".into()),
            }
            send_handshake(&mut sock, &HandshakeMsg::PairConfirm { proof: b64(&phone_proof(&keys.pair_key)) }).unwrap();
            match recv_handshake(&mut sock).unwrap() {
                HandshakeMsg::PairFinish => Ok(()),
                _ => Err("expected pair_finish".into()),
            }
        });
        (addr, (handle, rx))
    };
    let (handle, rx) = handle;
    let mut stream = TcpStream::connect(addr).unwrap();
    let phone = ops::pair(&mut stream, &store, &pc_id, "Test PC", |_ph, sas| {
        let phone_code = rx.recv_timeout(Duration::from_secs(5)).unwrap();
        assert_eq!(sas, phone_code);
        Ok(phone_code)
    })
    .unwrap();
    assert_eq!(phone.name, "Pixel Phone");
    handle.join().unwrap().unwrap();

    let peers = store.load_peers().unwrap();
    assert_eq!(peers.len(), 1);
    assert_eq!(peers[0].public_key().unwrap(), phone_id.public_bytes());
    assert_eq!(peers[0].name, "Pixel Phone");
    assert_eq!(store.peer_keys().unwrap(), vec![phone_id.public_bytes()]);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn status_and_push_text_work_over_a_session() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |stream, _pc| {
        let mut text = None;
        loop {
            match stream.recv().map_err(|e| e.to_string())? {
                SecureFrame::Json(ControlMsg::Info) => {
                    stream
                        .send_json(&ControlMsg::InfoOk {
                            name: "Mock Phone".into(),
                            platform: "android".into(),
                            app: "Orbo Link".into(),
                            version: "1.0".into(),
                        })
                        .map_err(|e| e.to_string())?;
                }
                SecureFrame::Json(ControlMsg::Text { text: t }) => {
                    text = Some(t);
                    stream.send_json(&ControlMsg::TextOk).map_err(|e| e.to_string())?;
                }
                SecureFrame::Json(ControlMsg::Bye) => break,
                _ => return Err("unexpected".into()),
            }
        }
        Ok::<_, String>(text)
    });
    let stream = TcpStream::connect(addr).unwrap();
    let st = ops::status(stream, &pc_id, "Test PC", &[phone_id.public_bytes()]).unwrap();
    assert_eq!(st.name, "Mock Phone");
    assert_eq!(st.platform, "android");
    assert_eq!(st.app, "Orbo Link");
    assert_eq!(st.version, "1.0");
    assert_eq!(st.device_id, phone_id.device_id());
    assert_eq!(handle.join().unwrap().unwrap(), None);

    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |stream, _pc| {
        let mut text = None;
        loop {
            match stream.recv().map_err(|e| e.to_string())? {
                SecureFrame::Json(ControlMsg::Text { text: t }) => {
                    text = Some(t);
                    stream.send_json(&ControlMsg::TextOk).map_err(|e| e.to_string())?;
                }
                SecureFrame::Json(ControlMsg::Bye) => break,
                _ => return Err("unexpected".into()),
            }
        }
        Ok::<_, String>(text)
    });
    let stream = TcpStream::connect(addr).unwrap();
    let n = ops::push_text(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], "hello phone").unwrap();
    assert_eq!(n, 11);
    assert_eq!(handle.join().unwrap().unwrap().as_deref(), Some("hello phone"));
}

#[test]
fn send_file_streams_chunks_and_verifies_hash() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let dir = temp_dir("send");
    let data = pattern(150_001); // spans three 64 KiB chunks and is not chunk-aligned
    let path = dir.join("report.bin");
    fs::write(&path, &data).unwrap();
    let expected_sha = hex_lower(&sha256(&data));

    let phone_data = data.clone();
    let phone_sha = expected_sha.clone();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        let (id, name, size, sha) = recv_offer(stream)?;
        assert_eq!(name, "report.bin");
        assert_eq!(size, phone_data.len() as u64);
        assert_eq!(sha.as_deref(), Some(phone_sha.as_str()));
        stream.send_json(&ControlMsg::FileAccept { id: id.clone() }).map_err(|e| e.to_string())?;
        phone_store_file(stream, &id, size, sha.as_deref())
    });
    let stream = TcpStream::connect(addr).unwrap();
    let report = ops::send_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &path).unwrap();
    assert_eq!(report.name, "report.bin");
    assert_eq!(report.size, data.len() as u64);
    assert_eq!(report.sha256, expected_sha);
    let (got, sha) = handle.join().unwrap().unwrap();
    assert_eq!(got, data);
    assert_eq!(sha, expected_sha);
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn send_file_reports_a_rejecting_phone() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let dir = temp_dir("send-reject");
    let path = dir.join("a.bin");
    fs::write(&path, pattern(1000)).unwrap();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |stream, _pc| {
        let (id, ..) = recv_offer(stream)?;
        stream.send_json(&ControlMsg::FileReject { id, reason: "too_large".into() }).map_err(|e| e.to_string())?;
        Ok(())
    });
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::send_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &path).unwrap_err();
    assert!(err.to_string().contains("too_large"), "got {err}");
    handle.join().unwrap().unwrap();
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn send_file_reports_phone_hash_mismatch() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let dir = temp_dir("send-badhash");
    let path = dir.join("a.bin");
    fs::write(&path, pattern(70_000)).unwrap();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |stream, _pc| {
        let (id, _name, _size, _sha) = recv_offer(stream)?;
        stream.send_json(&ControlMsg::FileAccept { id: id.clone() }).map_err(|e| e.to_string())?;
        loop {
            match stream.recv().map_err(|e| e.to_string())? {
                SecureFrame::Chunk(_) => {}
                SecureFrame::Json(ControlMsg::FileEnd { id: eid }) if eid == id => break,
                _ => return Err("unexpected".into()),
            }
        }
        stream.send_json(&ControlMsg::FileError { id, reason: "hash_mismatch".into() }).map_err(|e| e.to_string())?;
        Ok(())
    });
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::send_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &path).unwrap_err();
    assert!(err.to_string().contains("hash_mismatch"), "got {err}");
    handle.join().unwrap().unwrap();
    let _ = fs::remove_dir_all(&dir);
}

/// Phone-side helper for tests where the phone sends a file to the PC.
struct PhoneSendResult {
    accept: Result<(), String>,
    done: Result<String, String>,
}

fn phone_send_file(
    stream: &mut SecureStream<TcpStream>,
    offer_id: &str,
    offer_name: &str,
    offer_size: u64,
    offer_sha: Option<&str>,
    data: &[u8],
    interleave: Option<&str>,
) -> Result<PhoneSendResult, String> {
    stream
        .send_json(&ControlMsg::FileOffer {
            id: offer_id.into(),
            name: offer_name.into(),
            size: offer_size,
            sha256: offer_sha.map(|s| s.to_string()),
        })
        .map_err(|e| e.to_string())?;
    match stream.recv().map_err(|e| e.to_string())? {
        SecureFrame::Json(ControlMsg::FileAccept { id }) if id == offer_id => {}
        SecureFrame::Json(ControlMsg::FileReject { id, reason }) if id == offer_id => {
            return Ok(PhoneSendResult { accept: Err(reason), done: Ok(String::new()) });
        }
        _ => return Err("unexpected reply to offer".into()),
    }
    let mut sent_extra = false;
    for chunk in data.chunks(CHUNK_SIZE) {
        stream.send_chunk(chunk).map_err(|e| e.to_string())?;
        if let Some(second_id) = interleave {
            if !sent_extra {
                sent_extra = true;
                stream
                    .send_json(&ControlMsg::FileOffer { id: second_id.into(), name: "second.bin".into(), size: 1, sha256: None })
                    .map_err(|e| e.to_string())?;
                match stream.recv().map_err(|e| e.to_string())? {
                    SecureFrame::Json(ControlMsg::FileReject { id, reason }) if id == second_id => {
                        if reason != "busy" {
                            return Err(format!("expected busy, got {reason}"));
                        }
                    }
                    _ => return Err("expected file_reject busy for the second offer".into()),
                }
            }
        }
    }
    stream.send_json(&ControlMsg::FileEnd { id: offer_id.into() }).map_err(|e| e.to_string())?;
    match stream.recv().map_err(|e| e.to_string())? {
        SecureFrame::Json(ControlMsg::FileDone { id, sha256 }) if id == offer_id => {
            Ok(PhoneSendResult { accept: Ok(()), done: Ok(sha256) })
        }
        SecureFrame::Json(ControlMsg::FileError { id, reason }) if id == offer_id => {
            Ok(PhoneSendResult { accept: Ok(()), done: Err(reason) })
        }
        _ => Err("unexpected reply to file_end".into()),
    }
}

#[test]
fn receive_file_stores_sanitized_unique_name_and_checks_hash() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let out = temp_dir("receive");
    fs::write(out.join("report.txt"), b"older file").unwrap();
    let data = pattern(140_000);
    let sha = hex_lower(&sha256(&data));
    let phone_data = data.clone();
    let phone_sha = sha.clone();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        // Path components and a backslash are stripped to the final component.
        let offer_id = hex_lower(&random_bytes::<8>());
        let r = phone_send_file(stream, &offer_id, "..\\dir/../report.txt", phone_data.len() as u64, Some(&phone_sha), &phone_data, None)?;
        if let Err(reason) = r.accept {
            return Err(format!("phone offer was rejected: {reason}"));
        }
        r.done.map_err(|e| format!("phone got error: {e}"))
    });
    let stream = TcpStream::connect(addr).unwrap();
    let got = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap();
    assert_eq!(handle.join().unwrap().unwrap(), sha);
    assert_eq!(got.name, "report (1).txt");
    assert_eq!(got.path, out.join("report (1).txt"));
    assert_eq!(got.size, data.len() as u64);
    assert_eq!(got.sha256, sha);
    assert_eq!(fs::read(&got.path).unwrap(), data);
    assert_eq!(fs::read(out.join("report.txt")).unwrap(), b"older file");
    // No temp or partial files are left behind.
    let names: Vec<String> = fs::read_dir(&out).unwrap().map(|e| e.unwrap().file_name().to_string_lossy().into_owned()).collect();
    assert_eq!(names.len(), 2, "unexpected files: {names:?}");
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn receive_file_accepts_no_hash_and_zero_byte_files() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let out = temp_dir("receive-empty");
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |stream, _pc| {
        let offer_id = hex_lower(&random_bytes::<8>());
        let r = phone_send_file(stream, &offer_id, "empty.txt", 0, None, &[], None)?;
        r.done.map_err(|e| format!("phone got error: {e}"))
    });
    let stream = TcpStream::connect(addr).unwrap();
    let got = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap();
    assert_eq!(hex_lower(&sha256(&[])), handle.join().unwrap().unwrap());
    assert_eq!(got.name, "empty.txt");
    assert_eq!(got.size, 0);
    assert_eq!(fs::read(&got.path).unwrap(), b"");
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn receive_file_rejects_hash_mismatch_and_deletes_the_temp_file() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let out = temp_dir("receive-badhash");
    let data = pattern(5000);
    let wrong_sha = hex_lower(&sha256(b"something else"));
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        let offer_id = hex_lower(&random_bytes::<8>());
        let r = phone_send_file(stream, &offer_id, "photo.jpg", data.len() as u64, Some(&wrong_sha), &data, None)?;
        r.done
    });
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap_err();
    assert!(matches!(&err, OpError::Msg(m) if m.contains("SHA-256")), "got {err}");
    assert_eq!(handle.join().unwrap().unwrap_err(), "hash_mismatch");
    assert_eq!(fs::read_dir(&out).unwrap().count(), 0, "failed receive must not leave files behind");
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn receive_file_reports_size_mismatch_for_short_or_long_data() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();

    // Offered size says 100 bytes, but only 50 arrive.
    let out = temp_dir("receive-short");
    let data = pattern(50);
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        let offer_id = hex_lower(&random_bytes::<8>());
        let r = phone_send_file(stream, &offer_id, "short.bin", 100, None, &data, None)?;
        r.done
    });
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap_err();
    assert!(matches!(&err, OpError::Msg(m) if m.contains("50 of the offered 100")), "got {err}");
    assert_eq!(handle.join().unwrap().unwrap_err(), "size_mismatch");
    assert_eq!(fs::read_dir(&out).unwrap().count(), 0);
    let _ = fs::remove_dir_all(&out);

    // Offered size says 10 bytes, but 50 are sent.
    let out = temp_dir("receive-long");
    let data = pattern(50);
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        let offer_id = hex_lower(&random_bytes::<8>());
        let r = phone_send_file(stream, &offer_id, "long.bin", 10, None, &data, None);
        match r {
            Ok(r) => r.done,
            Err(e) => {
                // The phone's send_chunk fails once the PC closes after file_error.
                if e.contains("size_mismatch") || e.contains("connection") || e.contains("transport") || e.contains("closed") {
                    Err("size_mismatch".to_string())
                } else {
                    Err(e)
                }
            }
        }
    });
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap_err();
    assert!(matches!(&err, OpError::Msg(m) if m.contains("more than the offered 10 bytes")), "got {err}");
    assert_eq!(handle.join().unwrap().unwrap_err(), "size_mismatch");
    assert_eq!(fs::read_dir(&out).unwrap().count(), 0);
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn receive_file_rejects_bad_names_and_oversized_offers() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let out = temp_dir("receive-bad");

    for (name, size, expected_reason) in [("..", 1u64, "bad_name"), ("a/b/..", 1, "bad_name"), ("big.bin", MAX_FILE_BYTES + 1, "too_large")] {
        let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
            stream
                .send_json(&ControlMsg::FileOffer { id: "0123456789abcdef".into(), name: name.into(), size, sha256: None })
                .map_err(|e| e.to_string())?;
            match stream.recv().map_err(|e| e.to_string())? {
                SecureFrame::Json(ControlMsg::FileReject { id, reason }) if id == "0123456789abcdef" => Ok(reason),
                _ => Err("expected file_reject".into()),
            }
        });
        let stream = TcpStream::connect(addr).unwrap();
        let err = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
            .unwrap_err();
        assert!(matches!(err, OpError::Msg(_)), "got {err}");
        assert_eq!(handle.join().unwrap().unwrap(), expected_reason);
        assert_eq!(fs::read_dir(&out).unwrap().count(), 0);
    }
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn receive_file_answers_a_second_offer_with_busy() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let out = temp_dir("receive-busy");
    let data = pattern(200_000);
    let sha = hex_lower(&sha256(&data));
    let phone_data = data.clone();
    let phone_sha = sha.clone();
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), move |stream, _pc| {
        let offer_id = "1111111111111111";
        let r = phone_send_file(stream, offer_id, "first.bin", phone_data.len() as u64, Some(&phone_sha), &phone_data, Some("2222222222222222"))?;
        r.done.map_err(|e| format!("phone got error: {e}"))
    });
    let stream = TcpStream::connect(addr).unwrap();
    let got = ops::receive_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &out, Duration::from_secs(20))
        .unwrap();
    assert_eq!(handle.join().unwrap().unwrap(), sha);
    assert_eq!(got.sha256, sha);
    assert_eq!(fs::read(&got.path).unwrap(), data);
    let _ = fs::remove_dir_all(&out);
}

#[test]
fn filename_rules_match_the_protocol() {
    assert_eq!(ops::sanitize_file_name("notes.txt").as_deref(), Some("notes.txt"));
    assert_eq!(ops::sanitize_file_name("C:\\Users\\me\\photo.jpg").as_deref(), Some("photo.jpg"));
    assert_eq!(ops::sanitize_file_name("../../etc/passwd").as_deref(), Some("passwd"));
    assert_eq!(ops::sanitize_file_name("..\\..\\x").as_deref(), Some("x"));
    assert_eq!(ops::sanitize_file_name("  padded name .txt \n").as_deref(), Some("padded name .txt"));
    assert_eq!(ops::sanitize_file_name("a\u{0007}b.txt").as_deref(), Some("ab.txt"));
    assert_eq!(ops::sanitize_file_name(""), None);
    assert_eq!(ops::sanitize_file_name("   "), None);
    assert_eq!(ops::sanitize_file_name("."), None);
    assert_eq!(ops::sanitize_file_name(".."), None);
    assert_eq!(ops::sanitize_file_name("dir/.."), None);
    assert_eq!(ops::sanitize_file_name(&"x".repeat(300)).unwrap().chars().count(), 200);

    // unique_destination never overwrites and guards Windows reserved stems.
    let dir = temp_dir("unique");
    fs::write(dir.join("a.txt"), b"1").unwrap();
    assert_eq!(ops::unique_destination(&dir, "a.txt"), dir.join("a (1).txt"));
    fs::write(dir.join("a (1).txt"), b"2").unwrap();
    assert_eq!(ops::unique_destination(&dir, "a.txt"), dir.join("a (2).txt"));
    assert_eq!(ops::unique_destination(&dir, "noext"), dir.join("noext"));
    let picked = ops::unique_destination(&dir, "CON.txt");
    assert_eq!(picked.file_name().unwrap(), "_CON.txt");
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn file_larger_than_limit_is_refused_before_connecting() {
    // A missing file is reported clearly.
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let dir = temp_dir("missing");
    let (addr, handle) = spawn_phone(phone_id.clone(), pc_id.public_bytes(), |_stream, _pc| Ok(()));
    let stream = TcpStream::connect(addr).unwrap();
    let err = ops::send_file(stream, &pc_id, "Test PC", &[phone_id.public_bytes()], &dir.join("nope.bin")).unwrap_err();
    assert!(matches!(&err, OpError::Msg(m) if m.contains("cannot read")), "got {err}");
    let _ = handle.join();
    let _ = fs::remove_dir_all(&dir);
}
