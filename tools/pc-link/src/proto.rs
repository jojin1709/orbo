//! Orbo Link protocol v2: handshake, pairing, sessions and secure framing.
//!
//! See `docs/PC_LINK_PROTOCOL.md` for the wire specification. This module
//! implements the PC (initiator) side and the shared cryptographic
//! derivations that the Android app mirrors. Protocol v1 is rejected.

use crate::crypto::*;
use crate::frame::*;
use hkdf::Hkdf;
use serde::{Deserialize, Serialize};
use sha2::Sha256;
use std::fmt;
use std::io::{Read, Write};

pub const PROTOCOL_VERSION: u8 = 2;
pub const MAX_NAME_CHARS: usize = 64;
pub const PAIR_LABEL: &[u8] = b"orbo-link/v2 pair";
pub const SESSION_LABEL: &[u8] = b"orbo-link/v2 session";
pub const SAS_LABEL: &[u8] = b"orbo-link/v2 sas";
pub const PAIR_KEY_INFO: &[u8] = b"orbo-link/v2 pair-key";
pub const KEY_PC_TO_PHONE: &[u8] = b"orbo-link/v2 key pc->phone";
pub const KEY_PHONE_TO_PC: &[u8] = b"orbo-link/v2 key phone->pc";
pub const COMMIT_LABEL: &[u8] = b"orbo-link/v2 commit";
pub const PROOF_PC: &[u8] = b"pc-confirm";
pub const PROOF_PHONE: &[u8] = b"phone-approve";

#[derive(Debug)]
pub enum ProtoError {
    Io(std::io::Error),
    Frame(FrameError),
    Json(serde_json::Error),
    Crypto(CryptoError),
    BadMessage(String),
    UnsupportedVersion(u8),
    NotPaired,
    UnknownPeer,
    PairRejected,
    WrongCode,
    BadProof,
    Remote { code: String, message: String },
    Unexpected(String),
}

impl fmt::Display for ProtoError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            ProtoError::Io(e) => write!(f, "connection error: {e}"),
            ProtoError::Frame(e) => write!(f, "protocol framing error: {e}"),
            ProtoError::Json(e) => write!(f, "invalid JSON message: {e}"),
            ProtoError::Crypto(e) => write!(f, "cryptographic error: {e}"),
            ProtoError::BadMessage(m) => write!(f, "invalid message: {m}"),
            ProtoError::UnsupportedVersion(v) => write!(f, "unsupported protocol version {v}"),
            ProtoError::NotPaired => write!(f, "the phone does not have this PC paired; run `orbo-link pair` first"),
            ProtoError::UnknownPeer => write!(f, "the phone is not paired with this PC; run `orbo-link pair` first"),
            ProtoError::PairRejected => write!(f, "pairing was rejected on the phone"),
            ProtoError::WrongCode => write!(f, "the code did not match the one shown on the phone; pairing cancelled"),
            ProtoError::BadProof => write!(f, "pairing proof did not verify; pairing cancelled"),
            ProtoError::Remote { code, message } => write!(f, "phone reported {code}: {message}"),
            ProtoError::Unexpected(m) => write!(f, "unexpected message: {m}"),
        }
    }
}

impl std::error::Error for ProtoError {}

impl From<std::io::Error> for ProtoError {
    fn from(e: std::io::Error) -> Self {
        ProtoError::Io(e)
    }
}
impl From<FrameError> for ProtoError {
    fn from(e: FrameError) -> Self {
        ProtoError::Frame(e)
    }
}
impl From<serde_json::Error> for ProtoError {
    fn from(e: serde_json::Error) -> Self {
        ProtoError::Json(e)
    }
}
impl From<CryptoError> for ProtoError {
    fn from(e: CryptoError) -> Self {
        ProtoError::Crypto(e)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Role {
    Pc,
    Phone,
}

/// Strip control characters, trim, and cap at 64 characters.
pub fn sanitize_name(raw: &str) -> String {
    let cleaned: String = raw.chars().filter(|c| !c.is_control()).collect();
    cleaned.trim().chars().take(MAX_NAME_CHARS).collect::<String>().trim().to_string()
}

/// Parsed device identity + ephemeral key + nonce from a hello / pair_challenge.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HelloInfo {
    pub name: String,
    pub id: [u8; 32],
    pub eph: [u8; 32],
    pub nonce: [u8; 16],
}

impl HelloInfo {
    pub fn from_fields(v: u8, name: &str, id: &str, eph: &str, nonce: &str) -> Result<Self, ProtoError> {
        if v != PROTOCOL_VERSION {
            return Err(ProtoError::UnsupportedVersion(v));
        }
        let name = sanitize_name(name);
        if name.is_empty() {
            return Err(ProtoError::BadMessage("empty device name".into()));
        }
        let id = unb64_exact::<32>(id, "identity key")?;
        let eph = unb64_exact::<32>(eph, "ephemeral key")?;
        let nonce = unb64_exact::<16>(nonce, "nonce")?;
        Ok(Self { name, id, eph, nonce })
    }

    /// Parses a session `hello` (the initiator's full hello fields). Pairing
    /// hellos carry only a commitment and are rejected here.
    #[allow(clippy::too_many_arguments)]
    pub fn from_session_hello(
        v: u8,
        name: &str,
        id: Option<&str>,
        eph: Option<&str>,
        nonce: Option<&str>,
        commit: Option<&str>,
        pair: bool,
    ) -> Result<Self, ProtoError> {
        if pair || commit.is_some() {
            return Err(ProtoError::BadMessage("expected session hello, got pairing hello".into()));
        }
        let id = id.ok_or_else(|| ProtoError::BadMessage("missing identity key".into()))?;
        let eph = eph.ok_or_else(|| ProtoError::BadMessage("missing ephemeral key".into()))?;
        let nonce = nonce.ok_or_else(|| ProtoError::BadMessage("missing nonce".into()))?;
        Self::from_fields(v, name, id, eph, nonce)
    }

    pub fn device_id(&self) -> String {
        device_id(&self.id)
    }

    /// Phone's full `hello` used by a session (never by pairing).
    pub fn to_session_hello(&self) -> HandshakeMsg {
        HandshakeMsg::Hello {
            v: PROTOCOL_VERSION,
            name: self.name.clone(),
            id: Some(b64(&self.id)),
            eph: Some(b64(&self.eph)),
            nonce: Some(b64(&self.nonce)),
            commit: None,
            pair: false,
        }
    }

    pub fn to_challenge(&self) -> HandshakeMsg {
        HandshakeMsg::PairChallenge {
            v: PROTOCOL_VERSION,
            name: self.name.clone(),
            id: b64(&self.id),
            eph: b64(&self.eph),
            nonce: b64(&self.nonce),
        }
    }
}

/// Pairing commitment: SHA-256("orbo-link/v2 commit" ‖ id ‖ eph ‖ nonce).
pub fn commit_to(id: &[u8; 32], eph: &[u8; 32], nonce: &[u8; 16]) -> [u8; 32] {
    use sha2::Digest;
    let mut h = Sha256::new();
    h.update(COMMIT_LABEL);
    h.update(id);
    h.update(eph);
    h.update(nonce);
    h.finalize().into()
}

/// Constant-time check of a pairing commitment against the revealed fields.
pub fn verify_commit(commit: &[u8; 32], id: &[u8; 32], eph: &[u8; 32], nonce: &[u8; 16]) -> bool {
    constant_time_eq(commit, &commit_to(id, eph, nonce))
}

/// Plaintext handshake frames.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "t", rename_all = "snake_case")]
pub enum HandshakeMsg {
    Hello {
        v: u8,
        name: String,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        id: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        eph: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        nonce: Option<String>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        commit: Option<String>,
        #[serde(default)]
        pair: bool,
    },
    PairChallenge {
        v: u8,
        name: String,
        id: String,
        eph: String,
        nonce: String,
    },
    Reveal {
        id: String,
        eph: String,
        nonce: String,
    },
    PairReady,
    PairProof {
        proof: String,
    },
    PairConfirm {
        proof: String,
    },
    PairReject,
    PairFinish,
    Error {
        code: String,
        message: String,
    },
}

fn hs_name(m: &HandshakeMsg) -> &'static str {
    match m {
        HandshakeMsg::Hello { .. } => "hello",
        HandshakeMsg::PairChallenge { .. } => "pair_challenge",
        HandshakeMsg::Reveal { .. } => "reveal",
        HandshakeMsg::PairReady => "pair_ready",
        HandshakeMsg::PairProof { .. } => "pair_proof",
        HandshakeMsg::PairConfirm { .. } => "pair_confirm",
        HandshakeMsg::PairReject => "pair_reject",
        HandshakeMsg::PairFinish => "pair_finish",
        HandshakeMsg::Error { .. } => "error",
    }
}

/// Encrypted JSON control messages.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "t", rename_all = "snake_case")]
pub enum ControlMsg {
    Ready { v: u8 },
    Ping { n: u32 },
    Pong { n: u32 },
    Info,
    InfoOk { name: String, platform: String, app: String, version: String },
    Text { text: String },
    TextOk,
    FileOffer { id: String, name: String, size: u64, #[serde(default)] sha256: Option<String> },
    FileAccept { id: String },
    FileReject { id: String, reason: String },
    FileEnd { id: String },
    FileDone { id: String, sha256: String },
    FileError { id: String, reason: String },
    Bye,
    Error { code: String, message: String },
}

pub struct PairingKeys {
    pub sas: String,
    pub pair_key: [u8; 32],
}

#[derive(Clone)]
pub struct SessionKeys {
    pub send_key: [u8; 32],
    pub recv_key: [u8; 32],
}

impl fmt::Debug for SessionKeys {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("SessionKeys(<redacted>)")
    }
}

fn transcript(label: &[u8], pc: &HelloInfo, ph: &HelloInfo) -> Vec<u8> {
    let mut t = Vec::with_capacity(label.len() + 160);
    t.extend_from_slice(label);
    t.extend_from_slice(&pc.id);
    t.extend_from_slice(&ph.id);
    t.extend_from_slice(&pc.eph);
    t.extend_from_slice(&ph.eph);
    t.extend_from_slice(&pc.nonce);
    t.extend_from_slice(&ph.nonce);
    t
}

/// 6-digit short authentication code derived from the pairing transcript.
pub fn sas_code(transcript: &[u8]) -> String {
    let mut h = Sha256::new();
    use sha2::Digest;
    h.update(SAS_LABEL);
    h.update(transcript);
    let d = h.finalize();
    let n = u32::from_be_bytes([d[0], d[1], d[2], d[3]]) % 1_000_000;
    format!("{:03} {:03}", n / 1000, n % 1000)
}

pub fn sas_digits(code: &str) -> String {
    code.chars().filter(|c| c.is_ascii_digit()).collect()
}

fn ikm_eph_static(eph: [u8; 32], stat: [u8; 32]) -> [u8; 64] {
    let mut ikm = [0u8; 64];
    ikm[..32].copy_from_slice(&eph);
    ikm[32..].copy_from_slice(&stat);
    ikm
}

/// Pairing key + short authentication code. `pc` is the PC's hello and `ph`
/// the phone's pair_challenge (roles are fixed by direction).
pub fn compute_pairing(
    role: Role,
    my_static: &Identity,
    my_eph: &Identity,
    pc: &HelloInfo,
    ph: &HelloInfo,
) -> Result<PairingKeys, ProtoError> {
    let (peer_static, peer_eph) = match role {
        Role::Pc => (&ph.id, &ph.eph),
        Role::Phone => (&pc.id, &pc.eph),
    };
    let s = my_static.agree(peer_static)?;
    let e = my_eph.agree(peer_eph)?;
    let t = transcript(PAIR_LABEL, pc, ph);
    let ikm = ikm_eph_static(e, s);
    let mut pair_key = [0u8; 32];
    hkdf_sha256(&t, &ikm, PAIR_KEY_INFO, &mut pair_key);
    Ok(PairingKeys { sas: sas_code(&t), pair_key })
}

/// Proof sent by the PC after the user typed the phone's code.
pub fn pc_proof(pair_key: &[u8; 32]) -> [u8; 32] {
    hmac_sha256(pair_key, PROOF_PC)
}

/// Proof sent by the phone once the user approved the pairing.
pub fn phone_proof(pair_key: &[u8; 32]) -> [u8; 32] {
    hmac_sha256(pair_key, PROOF_PHONE)
}

/// Per-direction session keys.
pub fn compute_session(
    role: Role,
    my_static: &Identity,
    my_eph: &Identity,
    pc: &HelloInfo,
    ph: &HelloInfo,
) -> Result<SessionKeys, ProtoError> {
    let (peer_static, peer_eph) = match role {
        Role::Pc => (&ph.id, &ph.eph),
        Role::Phone => (&pc.id, &pc.eph),
    };
    let s = my_static.agree(peer_static)?;
    let e = my_eph.agree(peer_eph)?;
    let t = transcript(SESSION_LABEL, pc, ph);
    let ikm = ikm_eph_static(e, s);
    let hk = Hkdf::<Sha256>::new(Some(&t), &ikm);
    let mut pc_to_phone = [0u8; 32];
    let mut phone_to_pc = [0u8; 32];
    hk.expand(KEY_PC_TO_PHONE, &mut pc_to_phone).expect("32-byte HKDF output");
    hk.expand(KEY_PHONE_TO_PC, &mut phone_to_pc).expect("32-byte HKDF output");
    Ok(match role {
        Role::Pc => SessionKeys { send_key: pc_to_phone, recv_key: phone_to_pc },
        Role::Phone => SessionKeys { send_key: phone_to_pc, recv_key: pc_to_phone },
    })
}

pub fn send_handshake<W: Write>(w: &mut W, msg: &HandshakeMsg) -> Result<(), ProtoError> {
    let bytes = serde_json::to_vec(msg)?;
    if bytes.is_empty() || bytes.len() > MAX_HANDSHAKE_FRAME {
        return Err(ProtoError::BadMessage("handshake frame too large".into()));
    }
    write_frame(w, &bytes)?;
    Ok(())
}

pub fn recv_handshake<R: Read>(r: &mut R) -> Result<HandshakeMsg, ProtoError> {
    let bytes = read_frame(r, MAX_HANDSHAKE_FRAME)?;
    Ok(serde_json::from_slice(&bytes)?)
}

pub enum SecureFrame {
    Json(ControlMsg),
    Chunk(Vec<u8>),
}

/// Encrypts/decrypts frames over a byte stream after the session handshake.
pub struct SecureStream<S> {
    inner: S,
    send_key: [u8; 32],
    recv_key: [u8; 32],
    send_ctr: u64,
    recv_ctr: u64,
}

impl<S> SecureStream<S> {
    pub fn new(inner: S, keys: SessionKeys) -> Self {
        Self { inner, send_key: keys.send_key, recv_key: keys.recv_key, send_ctr: 0, recv_ctr: 0 }
    }

    pub fn into_inner(self) -> S {
        self.inner
    }

    /// Mutable access to the transport, e.g. to change socket timeouts.
    pub fn get_mut(&mut self) -> &mut S {
        &mut self.inner
    }
}

impl<S: Write> SecureStream<S> {
    fn take_nonce(ctr: &mut u64) -> Result<[u8; 12], ProtoError> {
        let nonce = counter_nonce(*ctr);
        *ctr = ctr.checked_add(1).ok_or_else(|| ProtoError::BadMessage("nonce counter exhausted".into()))?;
        Ok(nonce)
    }

    fn send_plain(&mut self, plain: &[u8]) -> Result<(), ProtoError> {
        if plain.is_empty() || plain.len() > MAX_PLAINTEXT {
            return Err(ProtoError::BadMessage("frame exceeds size limit".into()));
        }
        let nonce = Self::take_nonce(&mut self.send_ctr)?;
        let ciphertext = aead_seal(&self.send_key, &nonce, plain, AEAD_AAD)?;
        write_frame(&mut self.inner, &ciphertext)?;
        Ok(())
    }

    pub fn send_json(&mut self, msg: &ControlMsg) -> Result<(), ProtoError> {
        let json = serde_json::to_vec(msg)?;
        if json.len() + 1 > MAX_PLAINTEXT {
            return Err(ProtoError::BadMessage("control message too large".into()));
        }
        let mut plain = Vec::with_capacity(1 + json.len());
        plain.push(KIND_JSON);
        plain.extend_from_slice(&json);
        self.send_plain(&plain)
    }

    pub fn send_chunk(&mut self, data: &[u8]) -> Result<(), ProtoError> {
        if data.is_empty() || data.len() > CHUNK_SIZE {
            return Err(ProtoError::BadMessage("invalid chunk size".into()));
        }
        let mut plain = Vec::with_capacity(1 + data.len());
        plain.push(KIND_CHUNK);
        plain.extend_from_slice(data);
        self.send_plain(&plain)
    }
}

impl<S: Read> SecureStream<S> {
    fn recv_nonce(ctr: &mut u64) -> Result<[u8; 12], ProtoError> {
        let nonce = counter_nonce(*ctr);
        *ctr = ctr.checked_add(1).ok_or_else(|| ProtoError::BadMessage("nonce counter exhausted".into()))?;
        Ok(nonce)
    }

    pub fn recv(&mut self) -> Result<SecureFrame, ProtoError> {
        let ciphertext = read_frame(&mut self.inner, MAX_FRAME)?;
        let nonce = Self::recv_nonce(&mut self.recv_ctr)?;
        let plain = aead_open(&self.recv_key, &nonce, &ciphertext, AEAD_AAD)?;
        let (kind, rest) = plain
            .split_first()
            .ok_or_else(|| ProtoError::BadMessage("empty plaintext".into()))?;
        match *kind {
            KIND_JSON => Ok(SecureFrame::Json(serde_json::from_slice(rest)?)),
            KIND_CHUNK => {
                if rest.is_empty() || rest.len() > CHUNK_SIZE {
                    return Err(ProtoError::BadMessage("invalid file chunk length".into()));
                }
                Ok(SecureFrame::Chunk(rest.to_vec()))
            }
            _ => Err(ProtoError::BadMessage("unknown frame kind".into())),
        }
    }
}

/// PC-side handshake state: own hello fields + ephemeral private key.
pub struct PcHello {
    pub hello: HelloInfo,
    pub eph: Identity,
}

impl PcHello {
    pub fn new(identity: &Identity, name: &str) -> Result<Self, ProtoError> {
        let name = sanitize_name(name);
        if name.is_empty() {
            return Err(ProtoError::BadMessage("empty device name".into()));
        }
        let eph = Identity::generate();
        let hello = HelloInfo {
            name,
            id: identity.public_bytes(),
            eph: eph.public_bytes(),
            nonce: random_bytes::<16>(),
        };
        Ok(Self { hello, eph })
    }

    fn commit(&self) -> [u8; 32] {
        commit_to(&self.hello.id, &self.hello.eph, &self.hello.nonce)
    }

    /// Pairing `hello`: carries only a commitment to id/eph/nonce.
    fn to_pair_hello(&self) -> HandshakeMsg {
        HandshakeMsg::Hello {
            v: PROTOCOL_VERSION,
            name: self.hello.name.clone(),
            id: None,
            eph: None,
            nonce: None,
            commit: Some(b64(&self.commit())),
            pair: true,
        }
    }

    /// Reveals the fields committed to in the pairing `hello`.
    fn reveal(&self) -> HandshakeMsg {
        HandshakeMsg::Reveal {
            id: b64(&self.hello.id),
            eph: b64(&self.hello.eph),
            nonce: b64(&self.hello.nonce),
        }
    }
}

/// Runs the PC side of the pairing handshake. `ask_code` receives the phone
/// info and the PC's computed code and returns the code the user typed from
/// the phone screen.
///
/// Protocol v2 commit-then-reveal: the PC's `hello` carries only a hash
/// commitment to its identity key, ephemeral key and nonce. The phone sends
/// its `pair_challenge` first, then the PC reveals its fields, the phone
/// verifies the commitment and replies `pair_ready`, and only then are the
/// codes shown. This stops an active MITM from grinding its own handshake
/// fields to force both SAS codes to match.
pub fn pc_pair<S: Read + Write, F>(
    stream: &mut S,
    identity: &Identity,
    name: &str,
    mut ask_code: F,
) -> Result<HelloInfo, ProtoError>
where
    F: FnMut(&HelloInfo, &str) -> Result<String, ProtoError>,
{
    let me = PcHello::new(identity, name)?;
    send_handshake(stream, &me.to_pair_hello())?;
    let phone = match recv_handshake(stream)? {
        HandshakeMsg::PairChallenge { v, name, id, eph, nonce } => HelloInfo::from_fields(v, &name, &id, &eph, &nonce)?,
        HandshakeMsg::Error { code, message } => return Err(ProtoError::Remote { code, message }),
        HandshakeMsg::PairReject => return Err(ProtoError::PairRejected),
        other => return Err(ProtoError::Unexpected(format!("expected pair_challenge, got {}", hs_name(&other)))),
    };
    send_handshake(stream, &me.reveal())?;
    match recv_handshake(stream)? {
        HandshakeMsg::PairReady => {}
        HandshakeMsg::PairReject => return Err(ProtoError::PairRejected),
        HandshakeMsg::Error { code, message } => return Err(ProtoError::Remote { code, message }),
        other => return Err(ProtoError::Unexpected(format!("expected pair_ready, got {}", hs_name(&other)))),
    }
    let keys = compute_pairing(Role::Pc, identity, &me.eph, &me.hello, &phone)?;
    let typed = ask_code(&phone, &keys.sas)?;
    if sas_digits(&typed) != sas_digits(&keys.sas) {
        let _ = send_handshake(stream, &HandshakeMsg::PairReject);
        return Err(ProtoError::WrongCode);
    }
    send_handshake(stream, &HandshakeMsg::PairProof { proof: b64(&pc_proof(&keys.pair_key)) })?;
    match recv_handshake(stream)? {
        HandshakeMsg::PairConfirm { proof } => {
            let got = unb64(&proof, "proof")?;
            if !constant_time_eq(&got, &phone_proof(&keys.pair_key)) {
                return Err(ProtoError::BadProof);
            }
            send_handshake(stream, &HandshakeMsg::PairFinish)?;
            Ok(phone)
        }
        HandshakeMsg::PairReject => Err(ProtoError::PairRejected),
        HandshakeMsg::Error { code, message } => Err(ProtoError::Remote { code, message }),
        other => Err(ProtoError::Unexpected(format!("expected pair_confirm, got {}", hs_name(&other)))),
    }
}

/// A live, authenticated session from the PC's point of view.
pub struct PcSession<S> {
    pub phone: HelloInfo,
    pub stream: SecureStream<S>,
}

/// Runs the PC side of a session handshake. `peers` holds the identity
/// public keys of phones paired with this PC.
pub fn pc_session<S: Read + Write>(
    mut stream: S,
    identity: &Identity,
    name: &str,
    peers: &[[u8; 32]],
) -> Result<PcSession<S>, ProtoError> {
    let me = PcHello::new(identity, name)?;
    send_handshake(&mut stream, &me.hello.to_session_hello())?;
    let phone = match recv_handshake(&mut stream)? {
        HandshakeMsg::Hello { v, name, id, eph, nonce, commit, pair } => HelloInfo::from_session_hello(
            v,
            &name,
            id.as_deref(),
            eph.as_deref(),
            nonce.as_deref(),
            commit.as_deref(),
            pair,
        )?,
        HandshakeMsg::Error { code, .. } if code == "not_paired" => return Err(ProtoError::NotPaired),
        HandshakeMsg::Error { code, message } => return Err(ProtoError::Remote { code, message }),
        other => return Err(ProtoError::Unexpected(format!("expected hello, got {}", hs_name(&other)))),
    };
    if !peers.iter().any(|p| constant_time_eq(p, &phone.id)) {
        return Err(ProtoError::UnknownPeer);
    }
    let keys = compute_session(Role::Pc, identity, &me.eph, &me.hello, &phone)?;
    let mut stream = SecureStream::new(stream, keys);
    stream.send_json(&ControlMsg::Ready { v: PROTOCOL_VERSION })?;
    match stream.recv()? {
        SecureFrame::Json(ControlMsg::Ready { v }) if v == PROTOCOL_VERSION => {}
        SecureFrame::Json(ControlMsg::Ready { v }) => return Err(ProtoError::UnsupportedVersion(v)),
        SecureFrame::Json(ControlMsg::Error { code, message }) => return Err(ProtoError::Remote { code, message }),
        _ => return Err(ProtoError::Unexpected("expected ready".into())),
    }
    Ok(PcSession { phone, stream })
}

impl<S: Read + Write> PcSession<S> {
    /// Send a control message and wait for the next JSON message. Answers
    /// pings automatically; rejects an incoming file offer with `busy` so the
    /// phone user gets a clear answer instead of a hang.
    pub fn request(&mut self, msg: &ControlMsg) -> Result<ControlMsg, ProtoError> {
        self.stream.send_json(msg)?;
        loop {
            match self.stream.recv()? {
                SecureFrame::Json(ControlMsg::Ping { n }) => {
                    self.stream.send_json(&ControlMsg::Pong { n })?;
                }
                SecureFrame::Json(ControlMsg::FileOffer { id, .. }) => {
                    self.stream.send_json(&ControlMsg::FileReject { id, reason: "busy".into() })?;
                }
                SecureFrame::Json(m) => return Ok(m),
                SecureFrame::Chunk(_) => return Err(ProtoError::BadMessage("unexpected file chunk".into())),
            }
        }
    }

    pub fn push_text(&mut self, text: &str) -> Result<(), ProtoError> {
        if text.is_empty() {
            return Err(ProtoError::BadMessage("text is empty".into()));
        }
        if text.len() > MAX_TEXT_BYTES {
            return Err(ProtoError::BadMessage("text is longer than 64 KiB".into()));
        }
        match self.request(&ControlMsg::Text { text: text.to_string() })? {
            ControlMsg::TextOk => Ok(()),
            ControlMsg::Error { code, message } => Err(ProtoError::Remote { code, message }),
            _ => Err(ProtoError::Unexpected("expected text_ok".into())),
        }
    }

    pub fn say_bye(&mut self) {
        let _ = self.stream.send_json(&ControlMsg::Bye);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn info(name: &str, id: &Identity, eph: &Identity, nonce: [u8; 16]) -> HelloInfo {
        HelloInfo { name: name.into(), id: id.public_bytes(), eph: eph.public_bytes(), nonce }
    }

    #[test]
    fn pairing_and_session_derivations_agree_between_roles() {
        let pc_static = Identity::generate();
        let pc_eph = Identity::generate();
        let ph_static = Identity::generate();
        let ph_eph = Identity::generate();
        let pc = info("pc", &pc_static, &pc_eph, [1u8; 16]);
        let ph = info("phone", &ph_static, &ph_eph, [2u8; 16]);

        let k_pc = compute_pairing(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
        let k_ph = compute_pairing(Role::Phone, &ph_static, &ph_eph, &pc, &ph).unwrap();
        assert_eq!(k_pc.sas, k_ph.sas);
        assert_eq!(k_pc.pair_key, k_ph.pair_key);
        assert_eq!(k_pc.sas.len(), 7);
        assert_eq!(sas_digits(&k_pc.sas).len(), 6);
        assert!(k_pc.sas.chars().all(|c| c.is_ascii_digit() || c == ' '));
        assert_eq!(pc_proof(&k_pc.pair_key), pc_proof(&k_ph.pair_key));
        assert_eq!(phone_proof(&k_pc.pair_key), phone_proof(&k_ph.pair_key));
        assert_ne!(pc_proof(&k_pc.pair_key), phone_proof(&k_pc.pair_key));

        let s_pc = compute_session(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
        let s_ph = compute_session(Role::Phone, &ph_static, &ph_eph, &pc, &ph).unwrap();
        assert_eq!(s_pc.send_key, s_ph.recv_key);
        assert_eq!(s_pc.recv_key, s_ph.send_key);
        assert_ne!(s_pc.send_key, s_pc.recv_key);
        // Pairing and session labels must produce different keys.
        assert_ne!(s_pc.send_key, k_pc.pair_key);

        // Swapping the two nonces changes the transcript and the code.
        let ph2 = info("phone", &ph_static, &ph_eph, [3u8; 16]);
        let k2 = compute_pairing(Role::Pc, &pc_static, &pc_eph, &pc, &ph2).unwrap();
        assert_ne!(k2.sas, k_pc.sas);
        assert_ne!(k2.pair_key, k_pc.pair_key);
    }

    #[test]
    fn pairing_detects_a_changed_identity() {
        let pc_static = Identity::generate();
        let pc_eph = Identity::generate();
        let ph_static = Identity::generate();
        let ph_eph = Identity::generate();
        let attacker = Identity::generate();
        let pc = info("pc", &pc_static, &pc_eph, [1u8; 16]);
        let ph = info("phone", &ph_static, &ph_eph, [2u8; 16]);
        let ph_mitm = info("phone", &attacker, &ph_eph, [2u8; 16]);
        let a = compute_pairing(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
        let b = compute_pairing(Role::Phone, &attacker, &ph_eph, &pc, &ph_mitm).unwrap();
        assert_ne!(a.sas, b.sas);
        assert_ne!(a.pair_key, b.pair_key);
    }

    #[test]
    fn secure_stream_roundtrip_and_tamper_detection() {
        let pc_static = Identity::generate();
        let pc_eph = Identity::generate();
        let ph_static = Identity::generate();
        let ph_eph = Identity::generate();
        let pc = info("pc", &pc_static, &pc_eph, [9u8; 16]);
        let ph = info("phone", &ph_static, &ph_eph, [7u8; 16]);
        let s_pc = compute_session(Role::Pc, &pc_static, &pc_eph, &pc, &ph).unwrap();
        let s_ph = compute_session(Role::Phone, &ph_static, &ph_eph, &pc, &ph).unwrap();

        // PC -> phone direction.
        let mut tx = SecureStream::new(Vec::<u8>::new(), s_pc.clone());
        tx.send_json(&ControlMsg::Ready { v: 1 }).unwrap();
        tx.send_json(&ControlMsg::Text { text: "hello".into() }).unwrap();
        tx.send_chunk(b"chunk-data").unwrap();
        let wire = tx.into_inner();
        let mut rx = SecureStream::new(std::io::Cursor::new(wire), s_ph.clone());
        match rx.recv().unwrap() {
            SecureFrame::Json(ControlMsg::Ready { v }) => assert_eq!(v, 1),
            _ => panic!("expected ready"),
        }
        match rx.recv().unwrap() {
            SecureFrame::Json(ControlMsg::Text { text }) => assert_eq!(text, "hello"),
            _ => panic!("expected text"),
        }
        match rx.recv().unwrap() {
            SecureFrame::Chunk(c) => assert_eq!(c, b"chunk-data"),
            _ => panic!("expected chunk"),
        }

        // Tampered ciphertext is rejected.
        let mut tx = SecureStream::new(Vec::<u8>::new(), s_pc.clone());
        tx.send_json(&ControlMsg::TextOk).unwrap();
        let mut wire = tx.into_inner();
        let last = wire.len() - 1;
        wire[last] ^= 0x01;
        let mut rx = SecureStream::new(std::io::Cursor::new(wire), s_ph.clone());
        assert!(matches!(rx.recv(), Err(ProtoError::Crypto(_))));

        // Replay of an earlier frame (nonce reuse) is rejected.
        let mut tx = SecureStream::new(Vec::<u8>::new(), s_pc.clone());
        tx.send_json(&ControlMsg::TextOk).unwrap();
        let first = tx.into_inner();
        let mut combined = first.clone();
        combined.extend_from_slice(&first);
        let mut rx = SecureStream::new(std::io::Cursor::new(combined), s_ph.clone());
        assert!(rx.recv().is_ok());
        assert!(matches!(rx.recv(), Err(ProtoError::Crypto(_))));
    }

    #[test]
    fn control_message_json_shapes() {
        let json = serde_json::to_string(&ControlMsg::Info).unwrap();
        assert_eq!(json, r#"{"t":"info"}"#);
        let json = serde_json::to_string(&ControlMsg::FileOffer { id: "ab".into(), name: "a.txt".into(), size: 3, sha256: None }).unwrap();
        assert_eq!(json, r#"{"t":"file_offer","id":"ab","name":"a.txt","size":3,"sha256":null}"#);
        let parsed: ControlMsg = serde_json::from_str(r#"{"t":"file_end","id":"ab"}"#).unwrap();
        assert_eq!(parsed, ControlMsg::FileEnd { id: "ab".into() });
        assert!(serde_json::from_str::<ControlMsg>(r#"{"t":"nope"}"#).is_err());
        let hs: HandshakeMsg = serde_json::from_str(r#"{"t":"hello","v":2,"name":"x","id":"a","eph":"b","nonce":"c"}"#).unwrap();
        assert!(matches!(hs, HandshakeMsg::Hello { pair: false, commit: None, .. }));
        let hs: HandshakeMsg =
            serde_json::from_str(r#"{"t":"hello","v":2,"name":"x","commit":"AAAA","pair":true}"#).unwrap();
        assert!(matches!(hs, HandshakeMsg::Hello { pair: true, commit: Some(_), id: None, .. }));
        assert_eq!(serde_json::to_string(&HandshakeMsg::PairReady).unwrap(), r#"{"t":"pair_ready"}"#);
        assert_eq!(
            serde_json::to_string(&HandshakeMsg::Reveal { id: "a".into(), eph: "b".into(), nonce: "c".into() }).unwrap(),
            r#"{"t":"reveal","id":"a","eph":"b","nonce":"c"}"#
        );
    }

    #[test]
    fn commit_binds_fields_and_v1_is_rejected() {
        let pc_static = Identity::generate();
        let pc_eph = Identity::generate();
        let ph_static = Identity::generate();
        let ph_eph = Identity::generate();
        let pc = info("pc", &pc_static, &pc_eph, [1u8; 16]);
        let ph = info("phone", &ph_static, &ph_eph, [2u8; 16]);

        let commit = commit_to(&pc.id, &pc.eph, &pc.nonce);
        assert!(verify_commit(&commit, &pc.id, &pc.eph, &pc.nonce));
        assert!(!verify_commit(&commit, &ph_static.public_bytes(), &pc.eph, &pc.nonce));
        assert!(!verify_commit(&commit, &pc.id, &ph_eph.public_bytes(), &pc.nonce));
        assert!(!verify_commit(&commit, &pc.id, &pc.eph, &ph.nonce));
        assert_ne!(commit, commit_to(&pc.id, &ph_eph.public_bytes(), &pc.nonce));

        // Protocol v1 hellos / challenges are rejected as unsupported.
        let id = b64(&pc.id);
        let eph = b64(&pc.eph);
        let nonce = b64(&pc.nonce);
        assert!(matches!(
            HelloInfo::from_fields(1, "Old PC", &id, &eph, &nonce),
            Err(ProtoError::UnsupportedVersion(1))
        ));
        assert_eq!(PROTOCOL_VERSION, 2);
        let _ = ph;
    }

    #[test]
    fn names_are_sanitized() {
        assert_eq!(sanitize_name("  My\u{0007} PC \n"), "My PC");
        assert_eq!(sanitize_name("").is_empty(), true);
        assert_eq!(sanitize_name(&"a".repeat(200)).len(), 64);
    }
}
