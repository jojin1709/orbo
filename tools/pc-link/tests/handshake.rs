//! Loopback handshake tests: the real PC handshake functions against a mock
//! phone built from the same protocol primitives (mirrors what the Android
//! app does).

use orbo_link::crypto::*;
use orbo_link::proto::*;
use std::net::{TcpListener, TcpStream};
use std::sync::mpsc::{self, Receiver};
use std::thread;
use std::time::Duration;

#[derive(Default, Debug)]
struct PhoneResult {
    paired_with: Option<[u8; 32]>,
    text: Option<String>,
    saw_pair_reject: bool,
    info_requested: bool,
}

#[derive(Default, Clone, Copy)]
struct PhoneOpts {
    reject_pair: bool,
    bad_confirm_proof: bool,
    not_paired: bool,
    bad_commit: bool,
}

fn mock_phone(
    listener: &TcpListener,
    identity: Identity,
    paired: Vec<[u8; 32]>,
    opts: PhoneOpts,
) -> (thread::JoinHandle<PhoneResult>, Receiver<String>) {
    let (tx, rx) = mpsc::channel::<String>();
    let listener = listener.try_clone().expect("clone listener");
    let handle = thread::spawn(move || {
        let mut result = PhoneResult::default();
        let (mut stream, _) = listener.accept().expect("accept");
        stream.set_read_timeout(Some(Duration::from_secs(10))).expect("timeout");
        let hello = match recv_handshake(&mut stream) {
            Ok(HandshakeMsg::Hello { v, name, id, eph, nonce, commit, pair }) => (v, name, id, eph, nonce, commit, pair),
            _ => return result,
        };
        let (v, name, id, eph, nonce, commit, pair) = hello;
        if v != PROTOCOL_VERSION {
            return result;
        }
        let ph_eph = Identity::generate();
        let ph = HelloInfo {
            name: "Phone".into(),
            id: identity.public_bytes(),
            eph: ph_eph.public_bytes(),
            nonce: random_bytes::<16>(),
        };
        if pair {
            // Protocol v2: the pairing hello carries only a commitment; the
            // phone sends its challenge first, then the PC reveals.
            if id.is_some() || eph.is_some() || nonce.is_some() {
                result.saw_pair_reject = true;
                return result;
            }
            let commit = unb64_exact::<32>(commit.as_deref().expect("pair hello has commit"), "commit").expect("commit b64");
            send_handshake(&mut stream, &ph.to_challenge()).expect("send challenge");
            let (rid, reph, rnonce) = match recv_handshake(&mut stream) {
                Ok(HandshakeMsg::Reveal { id, eph, nonce }) => (id, eph, nonce),
                Ok(HandshakeMsg::PairReject) => {
                    result.saw_pair_reject = true;
                    return result;
                }
                _ => return result,
            };
            let pc_id = unb64_exact::<32>(&rid, "identity key").expect("id b64");
            let pc_eph = unb64_exact::<32>(&reph, "ephemeral key").expect("eph b64");
            let pc_nonce = unb64_exact::<16>(&rnonce, "nonce").expect("nonce b64");
            if opts.bad_commit || !verify_commit(&commit, &pc_id, &pc_eph, &pc_nonce) {
                let _ = send_handshake(
                    &mut stream,
                    &HandshakeMsg::Error { code: "bad_commit".into(), message: "pairing commit did not match".into() },
                );
                return result;
            }
            let pc = HelloInfo { name: sanitize_name(&name), id: pc_id, eph: pc_eph, nonce: pc_nonce };
            send_handshake(&mut stream, &HandshakeMsg::PairReady).expect("send pair_ready");
            let keys = compute_pairing(Role::Phone, &identity, &ph_eph, &pc, &ph).expect("pair keys");
            tx.send(keys.sas.clone()).ok();
            match recv_handshake(&mut stream) {
                Ok(HandshakeMsg::PairReject) => {
                    result.saw_pair_reject = true;
                    return result;
                }
                Ok(HandshakeMsg::PairProof { proof }) => {
                    let got = unb64(&proof, "proof").expect("proof b64");
                    if !constant_time_eq(&got, &pc_proof(&keys.pair_key)) {
                        let _ = send_handshake(&mut stream, &HandshakeMsg::PairReject);
                        return result;
                    }
                    if opts.reject_pair {
                        let _ = send_handshake(&mut stream, &HandshakeMsg::PairReject);
                        return result;
                    }
                    let out = if opts.bad_confirm_proof { [0u8; 32] } else { phone_proof(&keys.pair_key) };
                    let _ = send_handshake(&mut stream, &HandshakeMsg::PairConfirm { proof: b64(&out) });
                    match recv_handshake(&mut stream) {
                        Ok(HandshakeMsg::PairFinish) if !opts.bad_confirm_proof => {
                            result.paired_with = Some(pc.id);
                        }
                        _ => {}
                    }
                    result
                }
                _ => result,
            }
        } else {
            let pc = match HelloInfo::from_session_hello(
                v,
                &name,
                id.as_deref(),
                eph.as_deref(),
                nonce.as_deref(),
                commit.as_deref(),
                pair,
            ) {
                Ok(pc) => pc,
                Err(_) => return result,
            };
            if opts.not_paired || !paired.iter().any(|p| constant_time_eq(p, &pc.id)) {
                let _ = send_handshake(
                    &mut stream,
                    &HandshakeMsg::Error { code: "not_paired".into(), message: "Run orbo-link pair on the PC.".into() },
                );
                return result;
            }
            send_handshake(&mut stream, &ph.to_session_hello()).expect("send hello");
            let keys = compute_session(Role::Phone, &identity, &ph_eph, &pc, &ph).expect("session keys");
            let mut s = SecureStream::new(stream, keys);
            if s.send_json(&ControlMsg::Ready { v: PROTOCOL_VERSION }).is_err() {
                return result;
            }
            match s.recv() {
                Ok(SecureFrame::Json(ControlMsg::Ready { v })) if v == PROTOCOL_VERSION => {}
                _ => return result,
            }
            loop {
                match s.recv() {
                    Ok(SecureFrame::Json(ControlMsg::Info)) => {
                        result.info_requested = true;
                        let _ = s.send_json(&ControlMsg::InfoOk {
                            name: "Phone".into(),
                            platform: "android".into(),
                            app: "Orbo Link".into(),
                            version: "1.0".into(),
                        });
                    }
                    Ok(SecureFrame::Json(ControlMsg::Text { text })) => {
                        result.text = Some(text);
                        let _ = s.send_json(&ControlMsg::TextOk);
                    }
                    Ok(SecureFrame::Json(ControlMsg::Ping { n })) => {
                        let _ = s.send_json(&ControlMsg::Pong { n });
                    }
                    Ok(SecureFrame::Json(ControlMsg::Bye)) | Err(_) => break,
                    Ok(_) => break,
                }
            }
            result
        }
    });
    (handle, rx)
}

fn listener() -> TcpListener {
    TcpListener::bind("127.0.0.1:0").expect("bind loopback")
}

fn client(listener: &TcpListener) -> TcpStream {
    let stream = TcpStream::connect(listener.local_addr().unwrap()).expect("connect");
    stream.set_read_timeout(Some(Duration::from_secs(10))).expect("timeout");
    stream
}

#[test]
fn pairing_happy_path_then_session_text_and_info() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();

    // 1. Pairing.
    let l = listener();
    let (handle, rx) = mock_phone(&l, phone_id.clone(), vec![], PhoneOpts::default());
    let mut stream = client(&l);
    let mut asked = false;
    let phone = pc_pair(&mut stream, &pc_id, "Test PC", |_ph, sas| {
        asked = true;
        // The phone shows its code only after reading our hello; the PC's
        // computed code must equal the phone's code.
        let phone_code = rx.recv_timeout(Duration::from_secs(5)).expect("phone code");
        assert_eq!(sas, phone_code);
        Ok(phone_code)
    })
    .expect("pairing succeeds");
    let result = handle.join().expect("phone thread");
    assert!(asked);
    assert_eq!(phone.name, "Phone");
    assert_eq!(phone.id, phone_id.public_bytes());
    assert_eq!(result.paired_with, Some(pc_id.public_bytes()));

    // 2. Session with the stored phone identity.
    let l = listener();
    let (handle, _rx) = mock_phone(&l, phone_id.clone(), vec![pc_id.public_bytes()], PhoneOpts::default());
    let stream = client(&l);
    let mut session = pc_session(stream, &pc_id, "Test PC", &[phone_id.public_bytes()]).expect("session");
    assert_eq!(session.phone.id, phone_id.public_bytes());
    match session.request(&ControlMsg::Info).expect("info") {
        ControlMsg::InfoOk { name, platform, app, version } => {
            assert_eq!(name, "Phone");
            assert_eq!(platform, "android");
            assert_eq!(app, "Orbo Link");
            assert_eq!(version, "1.0");
        }
        other => panic!("unexpected reply: {other:?}"),
    }
    session.push_text("hello from the PC").expect("text");
    session.say_bye();
    drop(session);
    let result = handle.join().expect("phone thread");
    assert!(result.info_requested);
    assert_eq!(result.text.as_deref(), Some("hello from the PC"));
}

#[test]
fn pairing_wrong_code_is_rejected_before_any_proof() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let l = listener();
    let (handle, rx) = mock_phone(&l, phone_id.clone(), vec![], PhoneOpts::default());
    let mut stream = client(&l);
    let err = pc_pair(&mut stream, &pc_id, "Test PC", |_ph, _sas| {
        // Type a code that does not match (differs by one digit).
        let phone_code = rx.recv_timeout(Duration::from_secs(5)).expect("phone code");
        let digits: String = phone_code.chars().filter(|c| c.is_ascii_digit()).collect();
        let n: u32 = digits.parse().unwrap();
        let wrong = format!("{:03} {:03}", ((n + 1) % 1_000_000) / 1000, ((n + 1) % 1_000_000) % 1000);
        Ok(wrong)
    })
    .unwrap_err();
    assert!(matches!(err, ProtoError::WrongCode), "got {err:?}");
    let result = handle.join().expect("phone thread");
    assert!(result.saw_pair_reject);
    assert_eq!(result.paired_with, None);
}

#[test]
fn pairing_phone_decline_and_bad_proof_never_pair() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();

    // Phone user taps Reject after the PC proof.
    let l = listener();
    let (handle, rx) = mock_phone(&l, phone_id.clone(), vec![], PhoneOpts { reject_pair: true, ..Default::default() });
    let mut stream = client(&l);
    let err = pc_pair(&mut stream, &pc_id, "Test PC", |_, _| {
        Ok(rx.recv_timeout(Duration::from_secs(5)).expect("phone code"))
    })
    .unwrap_err();
    assert!(matches!(err, ProtoError::PairRejected), "got {err:?}");
    assert_eq!(handle.join().unwrap().paired_with, None);

    // Phone's confirmation proof does not verify.
    let l = listener();
    let (_handle, rx) = mock_phone(&l, phone_id.clone(), vec![], PhoneOpts { bad_confirm_proof: true, ..Default::default() });
    let mut stream = client(&l);
    let err = pc_pair(&mut stream, &pc_id, "Test PC", |_, _| {
        Ok(rx.recv_timeout(Duration::from_secs(5)).expect("phone code"))
    })
    .unwrap_err();
    assert!(matches!(err, ProtoError::BadProof), "got {err:?}");
}

#[test]
fn pairing_commit_mismatch_is_reported_before_any_code() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();
    let l = listener();
    let (handle, _rx) = mock_phone(&l, phone_id, vec![], PhoneOpts { bad_commit: true, ..Default::default() });
    let mut stream = client(&l);
    let mut asked = false;
    let err = pc_pair(&mut stream, &pc_id, "Test PC", |_, _| {
        asked = true;
        Ok(String::new())
    })
    .unwrap_err();
    match err {
        ProtoError::Remote { code, .. } => assert_eq!(code, "bad_commit"),
        other => panic!("got {other:?}"),
    }
    assert!(!asked, "the code must not be requested before pair_ready");
    let result = handle.join().expect("phone thread");
    assert_eq!(result.paired_with, None);
}

#[test]
fn session_rejections_are_clear_errors() {
    let pc_id = Identity::generate();
    let phone_id = Identity::generate();

    // Phone does not know this PC.
    let l = listener();
    let (handle, _rx) = mock_phone(&l, phone_id.clone(), vec![], PhoneOpts::default());
    let stream = client(&l);
    let err = pc_session(stream, &pc_id, "Test PC", &[phone_id.public_bytes()]).err().unwrap();
    assert!(matches!(err, ProtoError::NotPaired), "got {err:?}");
    handle.join().unwrap();

    // PC does not know this phone (even though the phone is paired).
    let l = listener();
    let (handle, _rx) = mock_phone(&l, phone_id.clone(), vec![pc_id.public_bytes()], PhoneOpts::default());
    let stream = client(&l);
    let err = pc_session(stream, &pc_id, "Test PC", &[]).err().unwrap();
    assert!(matches!(err, ProtoError::UnknownPeer), "got {err:?}");
    handle.join().unwrap();
}

#[test]
fn pairing_with_a_different_phone_identity_gives_a_different_code() {
    // Two "phones" responding to the same PC produce different codes because
    // their identity keys differ (MITM / wrong device is visible).
    let pc_id = Identity::generate();
    let phone_a = Identity::generate();
    let phone_b = Identity::generate();
    let l = listener();
    let (handle, rx) = mock_phone(&l, phone_a, vec![], PhoneOpts::default());
    let mut stream = client(&l);
    let mut seen_a = String::new();
    let _ = pc_pair(&mut stream, &pc_id, "Test PC", |_, sas| {
        seen_a = sas.to_string();
        Ok(rx.recv_timeout(Duration::from_secs(5)).expect("phone code"))
    });
    handle.join().unwrap();

    let l = listener();
    let (handle, rx) = mock_phone(&l, phone_b, vec![], PhoneOpts::default());
    let mut stream = client(&l);
    let mut seen_b = String::new();
    let _ = pc_pair(&mut stream, &pc_id, "Test PC", |_, sas| {
        seen_b = sas.to_string();
        Ok(rx.recv_timeout(Duration::from_secs(5)).expect("phone code"))
    });
    handle.join().unwrap();

    assert_ne!(seen_a, seen_b);
}
