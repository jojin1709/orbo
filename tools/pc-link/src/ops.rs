//! High-level PC-side operations built on the protocol in [`crate::proto`]:
//! pairing, status, text push, sending a file to the phone and receiving one
//! file from the phone.

use crate::crypto::*;
use crate::frame::*;
use crate::proto::*;
use crate::store::{now_unix, Store, StoreError};
use sha2::{Digest, Sha256};
use std::fmt;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Write};
use std::net::TcpStream;
use std::path::{Path, PathBuf};
use std::time::Duration;

/// Handshake reads time out after 15 s (protocol §6).
pub const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(15);
/// The phone user may need up to 120 s to tap Approve after the PC sends its proof.
pub const PAIR_WAIT_TIMEOUT: Duration = Duration::from_secs(140);
/// Default idle timeout while receiving a file (protocol §6).
pub const DEFAULT_RECEIVE_TIMEOUT: Duration = Duration::from_secs(1800);

#[derive(Debug)]
pub enum OpError {
    Proto(ProtoError),
    Store(StoreError),
    Io(io::Error),
    Msg(String),
}

impl fmt::Display for OpError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            OpError::Proto(e) => write!(f, "{e}"),
            OpError::Store(e) => write!(f, "{e}"),
            OpError::Io(e) => write!(f, "{e}"),
            OpError::Msg(m) => write!(f, "{m}"),
        }
    }
}

impl std::error::Error for OpError {}

impl From<ProtoError> for OpError {
    fn from(e: ProtoError) -> Self {
        OpError::Proto(e)
    }
}
impl From<StoreError> for OpError {
    fn from(e: StoreError) -> Self {
        OpError::Store(e)
    }
}
impl From<io::Error> for OpError {
    fn from(e: io::Error) -> Self {
        OpError::Io(e)
    }
}

fn io_timeout(e: &io::Error) -> bool {
    matches!(e.kind(), io::ErrorKind::TimedOut | io::ErrorKind::WouldBlock)
}

/// True when the protocol error was caused by a read timeout on the transport.
pub fn proto_is_timeout(e: &ProtoError) -> bool {
    match e {
        ProtoError::Io(e) => io_timeout(e),
        ProtoError::Frame(FrameError::Io(e)) => io_timeout(e),
        _ => false,
    }
}

/// True when the error is a read timeout on the transport.
pub fn is_timeout(e: &OpError) -> bool {
    match e {
        OpError::Io(e) => io_timeout(e),
        OpError::Proto(p) => proto_is_timeout(p),
        _ => false,
    }
}

fn prepare_for_handshake(stream: &TcpStream) -> Result<(), OpError> {
    stream.set_nodelay(true)?;
    stream.set_write_timeout(Some(Duration::from_secs(30)))?;
    stream.set_read_timeout(Some(HANDSHAKE_TIMEOUT))?;
    Ok(())
}

/// PC-side pairing. On success the phone is stored in the store.
pub fn pair(
    stream: &mut TcpStream,
    store: &Store,
    identity: &Identity,
    pc_name: &str,
    ask_code: impl FnMut(&HelloInfo, &str) -> Result<String, ProtoError>,
) -> Result<HelloInfo, OpError> {
    stream.set_nodelay(true)?;
    stream.set_write_timeout(Some(Duration::from_secs(30)))?;
    // Long enough for the phone user to read the code and tap Approve.
    stream.set_read_timeout(Some(PAIR_WAIT_TIMEOUT))?;
    let phone = pc_pair(stream, identity, pc_name, ask_code)?;
    store.upsert_peer(&phone.id, &phone.name, now_unix())?;
    Ok(phone)
}

#[derive(Debug, Clone)]
pub struct PhoneStatus {
    pub device_id: String,
    pub name: String,
    pub platform: String,
    pub app: String,
    pub version: String,
}

fn open_session(
    stream: TcpStream,
    identity: &Identity,
    pc_name: &str,
    peers: &[[u8; 32]],
) -> Result<PcSession<TcpStream>, OpError> {
    prepare_for_handshake(&stream)?;
    Ok(pc_session(stream, identity, pc_name, peers)?)
}

fn set_session_timeout(session: &mut PcSession<TcpStream>, timeout: Duration) -> Result<(), OpError> {
    session.stream.get_mut().set_read_timeout(Some(timeout))?;
    Ok(())
}

/// Connects to a paired phone and asks it who it is.
pub fn status(
    stream: TcpStream,
    identity: &Identity,
    pc_name: &str,
    peers: &[[u8; 32]],
) -> Result<PhoneStatus, OpError> {
    let mut session = open_session(stream, identity, pc_name, peers)?;
    set_session_timeout(&mut session, Duration::from_secs(60))?;
    let device_id = session.phone.device_id();
    let reply = session.request(&ControlMsg::Info)?;
    session.say_bye();
    match reply {
        ControlMsg::InfoOk { name, platform, app, version } => {
            Ok(PhoneStatus { device_id, name, platform, app, version })
        }
        ControlMsg::Error { code, message } => Err(OpError::Msg(format!("the phone reported {code}: {message}"))),
        other => Err(OpError::Msg(format!("unexpected reply to info: {}", describe_control(&other)))),
    }
}

/// Sends a text or link to the phone's inbox. Returns the text length in bytes.
pub fn push_text(
    stream: TcpStream,
    identity: &Identity,
    pc_name: &str,
    peers: &[[u8; 32]],
    text: &str,
) -> Result<usize, OpError> {
    if text.is_empty() {
        return Err(OpError::Msg("text is empty".into()));
    }
    if text.len() > MAX_TEXT_BYTES {
        return Err(OpError::Msg("text is longer than 64 KiB".into()));
    }
    let mut session = open_session(stream, identity, pc_name, peers)?;
    set_session_timeout(&mut session, Duration::from_secs(60))?;
    session.push_text(text)?;
    session.say_bye();
    Ok(text.len())
}

#[derive(Debug, Clone)]
pub struct SendReport {
    pub name: String,
    pub size: u64,
    pub sha256: String,
}

fn describe_control(m: &ControlMsg) -> String {
    match m {
        ControlMsg::Ready { v } => format!("ready({v})"),
        ControlMsg::Ping { n } => format!("ping({n})"),
        ControlMsg::Pong { n } => format!("pong({n})"),
        ControlMsg::Info => "info".into(),
        ControlMsg::InfoOk { .. } => "info_ok".into(),
        ControlMsg::Text { .. } => "text".into(),
        ControlMsg::TextOk => "text_ok".into(),
        ControlMsg::FileOffer { id, .. } => format!("file_offer({id})"),
        ControlMsg::FileAccept { id } => format!("file_accept({id})"),
        ControlMsg::FileReject { id, reason } => format!("file_reject({id}, {reason})"),
        ControlMsg::FileEnd { id } => format!("file_end({id})"),
        ControlMsg::FileDone { id, .. } => format!("file_done({id})"),
        ControlMsg::FileError { id, reason } => format!("file_error({id}, {reason})"),
        ControlMsg::Bye => "bye".into(),
        ControlMsg::Error { code, message } => format!("error({code}: {message})"),
    }
}

fn is_lower_hex(s: &str, len: usize) -> bool {
    s.len() == len && s.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

/// Hashing read of a whole file: (lowercase SHA-256 hex, bytes hashed).
pub fn sha256_file(path: &Path) -> Result<(String, u64), OpError> {
    let mut f = File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; CHUNK_SIZE];
    let mut total = 0u64;
    loop {
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
        total += n as u64;
    }
    Ok((hex_lower(&hasher.finalize()), total))
}

/// Sends one file to the phone (PC → phone). The phone stores it in its
/// inbox and replies with the SHA-256 of what it stored.
pub fn send_file(
    stream: TcpStream,
    identity: &Identity,
    pc_name: &str,
    peers: &[[u8; 32]],
    path: &Path,
) -> Result<SendReport, OpError> {
    let meta = fs::metadata(path).map_err(|e| OpError::Msg(format!("cannot read {}: {e}", path.display())))?;
    if !meta.is_file() {
        return Err(OpError::Msg(format!("{} is not a file", path.display())));
    }
    let raw_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or_else(|| OpError::Msg("the file name is not valid UTF-8".into()))?;
    let name = sanitize_file_name(raw_name).ok_or_else(|| OpError::Msg("the file name is not usable".into()))?;
    let (sha256, size) = sha256_file(path)?;
    if size > MAX_FILE_BYTES {
        return Err(OpError::Msg("the file is larger than the 200 MiB limit".into()));
    }

    let mut session = open_session(stream, identity, pc_name, peers)?;
    set_session_timeout(&mut session, Duration::from_secs(300))?;
    let id = hex_lower(&random_bytes::<8>());
    match session.request(&ControlMsg::FileOffer {
        id: id.clone(),
        name: name.clone(),
        size,
        sha256: Some(sha256.clone()),
    })? {
        ControlMsg::FileAccept { id: got } if got == id => {}
        ControlMsg::FileReject { id: got, reason } if got == id => {
            return Err(OpError::Msg(format!("the phone rejected the file: {reason}")));
        }
        ControlMsg::Error { code, message } => {
            return Err(OpError::Msg(format!("the phone reported {code}: {message}")));
        }
        other => {
            return Err(OpError::Msg(format!("unexpected reply to the file offer: {}", describe_control(&other))));
        }
    }

    // Stream the file. If it changed since hashing, the phone's size/hash
    // check reports the mismatch.
    let mut f = File::open(path)?;
    let mut buf = vec![0u8; CHUNK_SIZE];
    let mut sent = 0u64;
    loop {
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        session.stream.send_chunk(&buf[..n])?;
        sent += n as u64;
        if sent > size {
            // The phone answers size_mismatch; stop reading.
            break;
        }
    }
    session.stream.send_json(&ControlMsg::FileEnd { id: id.clone() })?;

    loop {
        match session.stream.recv()? {
            SecureFrame::Json(ControlMsg::Ping { n }) => {
                session.stream.send_json(&ControlMsg::Pong { n })?;
            }
            SecureFrame::Json(ControlMsg::Pong { .. }) => {}
            SecureFrame::Json(ControlMsg::FileOffer { id: other, .. }) => {
                session.stream.send_json(&ControlMsg::FileReject { id: other, reason: "busy".into() })?;
            }
            SecureFrame::Json(ControlMsg::FileDone { id: got, sha256: phone_sha }) if got == id => {
                if sent != size {
                    return Err(OpError::Msg("the file changed while it was being sent".into()));
                }
                if !constant_time_eq(phone_sha.as_bytes(), sha256.as_bytes()) {
                    return Err(OpError::Msg("the phone stored a different SHA-256 than the file that was sent".into()));
                }
                session.say_bye();
                return Ok(SendReport { name, size, sha256 });
            }
            SecureFrame::Json(ControlMsg::FileError { id: got, reason }) if got == id => {
                return Err(OpError::Msg(format!("the phone could not store the file: {reason}")));
            }
            SecureFrame::Json(ControlMsg::Error { code, message }) => {
                return Err(OpError::Msg(format!("the phone reported {code}: {message}")));
            }
            SecureFrame::Json(ControlMsg::Bye) => {
                return Err(OpError::Msg("the phone closed the connection before confirming the file".into()));
            }
            _ => return Err(OpError::Msg("unexpected message while the file was being sent".into())),
        }
    }
}

/// Applies the protocol §4 receiver-side file name rule: keep the final path
/// component (both `/` and `\` separate), strip control characters, trim,
/// reject empty, `.` and `..`, cap at 200 characters.
pub fn sanitize_file_name(raw: &str) -> Option<String> {
    let base = raw.rsplit(|c| c == '/' || c == '\\').next().unwrap_or("");
    let cleaned: String = base.chars().filter(|c| !c.is_control()).collect();
    let capped: String = cleaned.trim().chars().take(MAX_FILE_NAME_CHARS).collect();
    let capped = capped.trim();
    if capped.is_empty() || capped == "." || capped == ".." {
        None
    } else {
        Some(capped.to_string())
    }
}

fn windows_reserved(name: &str) -> bool {
    let stem = name.split('.').next().unwrap_or("").trim_end().to_ascii_uppercase();
    matches!(stem.as_str(), "CON" | "PRN" | "AUX" | "NUL")
        || (stem.len() == 4
            && (stem.starts_with("COM") || stem.starts_with("LPT"))
            && stem.as_bytes()[3].is_ascii_digit()
            && stem.as_bytes()[3] != b'0')
}

/// Chooses a not-yet-existing path in `dir` for `name`, adding " (1)",
/// " (2)"… before the extension when needed. Never overwrites.
pub fn unique_destination(dir: &Path, name: &str) -> PathBuf {
    let mut base = name.to_string();
    if windows_reserved(&base) {
        base.insert(0, '_');
    }
    let (stem, ext) = match base.rfind('.') {
        Some(pos) if pos > 0 => (base[..pos].to_string(), base[pos..].to_string()),
        _ => (base.clone(), String::new()),
    };
    for n in 0u32.. {
        let candidate = if n == 0 { base.clone() } else { format!("{stem} ({n}){ext}") };
        let path = dir.join(&candidate);
        if !path.exists() {
            return path;
        }
    }
    unreachable!()
}

struct IncomingTemp {
    path: PathBuf,
    file: Option<File>,
    hasher: Sha256,
    received: u64,
    keep: bool,
}

impl Drop for IncomingTemp {
    fn drop(&mut self) {
        // Close the handle first; Windows cannot delete an open file.
        self.file.take();
        if !self.keep {
            let _ = fs::remove_file(&self.path);
        }
    }
}

#[derive(Debug, Clone)]
pub struct ReceivedFile {
    pub path: PathBuf,
    pub name: String,
    pub size: u64,
    pub sha256: String,
}

/// Opens a session and waits for the phone to send one file into `out_dir`.
/// [idle_timeout] bounds the wait for the offer and any stall mid-transfer.
pub fn receive_file(
    stream: TcpStream,
    identity: &Identity,
    pc_name: &str,
    peers: &[[u8; 32]],
    out_dir: &Path,
    idle_timeout: Duration,
) -> Result<ReceivedFile, OpError> {
    let mut session = open_session(stream, identity, pc_name, peers)?;
    set_session_timeout(&mut session, idle_timeout)?;
    let file = receive_one(&mut session, out_dir)?;
    session.say_bye();
    Ok(file)
}

/// Waits for one file offer from the phone, accepts it, and stores the file
/// in `out_dir` under a sanitized, non-clashing name.
pub fn receive_one(session: &mut PcSession<TcpStream>, out_dir: &Path) -> Result<ReceivedFile, OpError> {
    loop {
        match session.stream.recv() {
            Ok(SecureFrame::Json(ControlMsg::Ping { n })) => {
                session.stream.send_json(&ControlMsg::Pong { n })?;
            }
            Ok(SecureFrame::Json(ControlMsg::Pong { .. })) => {}
            Ok(SecureFrame::Json(ControlMsg::FileOffer { id, name, size, sha256 })) => {
                return accept_and_receive(session, out_dir, id, name, size, sha256);
            }
            Ok(SecureFrame::Json(ControlMsg::Bye)) => {
                return Err(OpError::Msg("the phone closed the connection without sending a file".into()));
            }
            Ok(SecureFrame::Json(ControlMsg::Error { code, message })) => {
                return Err(OpError::Msg(format!("the phone reported {code}: {message}")));
            }
            Ok(SecureFrame::Chunk(_)) => {
                return Err(OpError::Msg("unexpected file data before a file offer".into()));
            }
            Ok(_) => return Err(OpError::Msg("unexpected message while waiting for a file".into())),
            Err(e) => {
                if proto_is_timeout(&e) {
                    return Err(OpError::Msg("timed out waiting for the phone to send a file".into()));
                }
                return Err(OpError::Proto(e));
            }
        }
    }
}

fn reject_offer(session: &mut PcSession<TcpStream>, id: String, reason: &str, message: &str) -> Result<ReceivedFile, OpError> {
    session.stream.send_json(&ControlMsg::FileReject { id, reason: reason.to_string() })?;
    Err(OpError::Msg(message.to_string()))
}

fn accept_and_receive(
    session: &mut PcSession<TcpStream>,
    out_dir: &Path,
    id: String,
    raw_name: String,
    size: u64,
    sha256: Option<String>,
) -> Result<ReceivedFile, OpError> {
    if !is_lower_hex(&id, 16) {
        let _ = session.stream.send_json(&ControlMsg::Error {
            code: "bad_message".into(),
            message: "invalid file id".into(),
        });
        return Err(OpError::Msg("the phone sent an invalid file id".into()));
    }
    let Some(name) = sanitize_file_name(&raw_name) else {
        return reject_offer(session, id, "bad_name", "the phone offered a file with an unusable name");
    };
    if size > MAX_FILE_BYTES {
        return reject_offer(session, id, "too_large", "the phone offered a file larger than the 200 MiB limit");
    }
    if let Some(h) = &sha256 {
        if !is_lower_hex(h, 64) {
            let _ = session.stream.send_json(&ControlMsg::Error {
                code: "bad_message".into(),
                message: "invalid sha256".into(),
            });
            return Err(OpError::Msg("the phone sent an invalid SHA-256".into()));
        }
    }

    let temp_path = out_dir.join(format!(".orbo-link-{id}.part"));
    let _ = fs::remove_file(&temp_path);
    let file = match OpenOptions::new().write(true).create_new(true).open(&temp_path) {
        Ok(f) => f,
        Err(e) => {
            let _ = session.stream.send_json(&ControlMsg::FileReject { id, reason: "io_error".into() });
            return Err(OpError::Msg(format!("cannot create a file in {}: {e}", out_dir.display())));
        }
    };
    session.stream.send_json(&ControlMsg::FileAccept { id: id.clone() })?;

    let mut temp = IncomingTemp { path: temp_path, file: Some(file), hasher: Sha256::new(), received: 0, keep: false };
    loop {
        match session.stream.recv()? {
            SecureFrame::Chunk(data) => {
                temp.received += data.len() as u64;
                if temp.received > size {
                    let _ = session.stream.send_json(&ControlMsg::FileError {
                        id: id.clone(),
                        reason: "size_mismatch".into(),
                    });
                    return Err(OpError::Msg(format!("the phone sent more than the offered {size} bytes")));
                }
                if let Err(e) = temp.file.as_mut().expect("open").write_all(&data) {
                    let _ = session.stream.send_json(&ControlMsg::FileError {
                        id: id.clone(),
                        reason: "write_failed".into(),
                    });
                    return Err(OpError::Io(e));
                }
                temp.hasher.update(&data);
            }
            SecureFrame::Json(ControlMsg::Ping { n }) => {
                session.stream.send_json(&ControlMsg::Pong { n })?;
            }
            SecureFrame::Json(ControlMsg::Pong { .. }) => {}
            SecureFrame::Json(ControlMsg::FileOffer { id: other, .. }) => {
                session.stream.send_json(&ControlMsg::FileReject { id: other, reason: "busy".into() })?;
            }
            SecureFrame::Json(ControlMsg::FileEnd { id: end_id }) if end_id == id => break,
            SecureFrame::Json(ControlMsg::Bye) => {
                return Err(OpError::Msg("the phone closed the connection before sending the file".into()));
            }
            SecureFrame::Json(ControlMsg::Error { code, message }) => {
                return Err(OpError::Msg(format!("the phone reported {code}: {message}")));
            }
            _ => {
                let _ = session.stream.send_json(&ControlMsg::Error {
                    code: "bad_message".into(),
                    message: "unexpected message during file transfer".into(),
                });
                return Err(OpError::Msg("unexpected message during file transfer".into()));
            }
        }
    }

    if temp.received != size {
        session.stream.send_json(&ControlMsg::FileError {
            id: id.clone(),
            reason: "size_mismatch".into(),
        })?;
        return Err(OpError::Msg(format!("the phone sent {} of the offered {size} bytes", temp.received)));
    }
    let computed = hex_lower(&temp.hasher.clone().finalize());
    if let Some(expected) = &sha256 {
        if !constant_time_eq(computed.as_bytes(), expected.as_bytes()) {
            session.stream.send_json(&ControlMsg::FileError {
                id: id.clone(),
                reason: "hash_mismatch".into(),
            })?;
            return Err(OpError::Msg("the received file does not match the SHA-256 the phone offered".into()));
        }
    }
    temp.file.as_mut().expect("open").sync_all()?;
    temp.file.take(); // close before renaming

    let dest = unique_destination(out_dir, &name);
    fs::rename(&temp.path, &dest).map_err(|e| {
        let _ = session.stream.send_json(&ControlMsg::FileError {
            id: id.clone(),
            reason: "io_error".into(),
        });
        OpError::Msg(format!("cannot move the received file into place: {e}"))
    })?;
    temp.keep = true;
    let final_name = dest.file_name().and_then(|n| n.to_str()).unwrap_or(&name).to_string();
    session.stream.send_json(&ControlMsg::FileDone { id, sha256: computed.clone() })?;
    Ok(ReceivedFile { path: dest, name: final_name, size, sha256: computed })
}
