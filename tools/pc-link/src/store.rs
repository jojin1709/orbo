//! Local state for the desktop CLI: the PC's identity keypair and the list
//! of phones it has paired with. Nothing here leaves the PC.
//!
//! Files (under the state directory, default `%APPDATA%\orbo-link`):
//! - `identity.json` — X25519 identity secret (base64), PC display name.
//! - `peers.json` — paired phone identity public keys, names, dates.
//!
//! Pairing records hold only the phone's public key, name and date; the
//! shared secret is recomputed from the public key on each connection.

use crate::crypto::{b64, unb64_exact, Identity};
use serde::{Deserialize, Serialize};
use std::fmt;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

pub const IDENTITY_FILE: &str = "identity.json";
pub const PEERS_FILE: &str = "peers.json";

#[derive(Debug)]
pub enum StoreError {
    Io(io::Error),
    Format(String),
}

impl fmt::Display for StoreError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            StoreError::Io(e) => write!(f, "{e}"),
            StoreError::Format(m) => write!(f, "{m}"),
        }
    }
}

impl std::error::Error for StoreError {}

impl From<io::Error> for StoreError {
    fn from(e: io::Error) -> Self {
        StoreError::Io(e)
    }
}

#[derive(Serialize, Deserialize, Debug, Clone)]
struct IdentityFile {
    version: u32,
    secret: String,
    #[serde(default)]
    name: String,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
struct PeersFile {
    version: u32,
    #[serde(default)]
    peers: Vec<PeerRecord>,
}

#[derive(Serialize, Deserialize, Debug, Clone, PartialEq, Eq)]
pub struct PeerRecord {
    /// Base64 of the phone's 32-byte X25519 identity public key.
    pub id: String,
    pub name: String,
    /// Unix seconds when the pairing was completed.
    pub added: u64,
}

impl PeerRecord {
    pub fn public_key(&self) -> Result<[u8; 32], StoreError> {
        unb64_exact::<32>(&self.id, "peer identity key").map_err(|e| StoreError::Format(e.to_string()))
    }

    pub fn device_id(&self) -> Result<String, StoreError> {
        Ok(crate::crypto::device_id(&self.public_key()?))
    }
}

/// The PC's own identity plus the name shown to phones.
#[derive(Clone)]
pub struct IdentityState {
    pub identity: Identity,
    pub name: String,
}

pub struct Store {
    dir: PathBuf,
}

impl Store {
    /// Opens (and creates, if needed) a state directory.
    pub fn open(dir: &Path) -> Result<Store, StoreError> {
        fs::create_dir_all(dir)?;
        restrict_dir(dir);
        Ok(Store { dir: dir.to_path_buf() })
    }

    /// Default state directory: `%APPDATA%\orbo-link` on Windows,
    /// `$XDG_STATE_HOME/orbo-link` or `~/.local/state/orbo-link` elsewhere.
    pub fn default_dir() -> PathBuf {
        if let Ok(appdata) = std::env::var("APPDATA") {
            if !appdata.is_empty() {
                return PathBuf::from(appdata).join("orbo-link");
            }
        }
        if let Ok(state) = std::env::var("XDG_STATE_HOME") {
            if !state.is_empty() {
                return PathBuf::from(state).join("orbo-link");
            }
        }
        if let Ok(home) = std::env::var("HOME") {
            if !home.is_empty() {
                return PathBuf::from(home).join(".local").join("state").join("orbo-link");
            }
        }
        PathBuf::from(".orbo-link")
    }

    pub fn dir(&self) -> &Path {
        &self.dir
    }

    fn identity_path(&self) -> PathBuf {
        self.dir.join(IDENTITY_FILE)
    }

    fn peers_path(&self) -> PathBuf {
        self.dir.join(PEERS_FILE)
    }

    /// Loads the identity, creating one on first use. [preferred_name] is
    /// used only when creating the identity; the default comes from the
    /// computer name.
    pub fn load_or_create_identity(&self, preferred_name: Option<&str>) -> Result<IdentityState, StoreError> {
        let path = self.identity_path();
        match fs::read(&path) {
            Ok(bytes) => {
                let parsed: IdentityFile = serde_json::from_slice(&bytes)
                    .map_err(|e| StoreError::Format(format!("{} is not valid: {e}", path.display())))?;
                if parsed.version != 1 {
                    return Err(StoreError::Format(format!("{} has unsupported version {}", path.display(), parsed.version)));
                }
                let secret = unb64_exact::<32>(&parsed.secret, "identity secret")
                    .map_err(|e| StoreError::Format(format!("{}: {e}", path.display())))?;
                let mut name = crate::proto::sanitize_name(&parsed.name);
                if name.is_empty() {
                    name = default_pc_name();
                }
                Ok(IdentityState { identity: Identity::from_secret(secret), name })
            }
            Err(e) if e.kind() == io::ErrorKind::NotFound => {
                let identity = Identity::generate();
                let name = preferred_name
                    .map(crate::proto::sanitize_name)
                    .filter(|n| !n.is_empty())
                    .unwrap_or_else(default_pc_name);
                self.save_identity(&identity, &name)?;
                Ok(IdentityState { identity, name })
            }
            Err(e) => Err(StoreError::Io(e)),
        }
    }

    pub fn save_identity(&self, identity: &Identity, name: &str) -> Result<(), StoreError> {
        let file = IdentityFile {
            version: 1,
            secret: b64(&identity.secret_bytes()),
            name: crate::proto::sanitize_name(name),
        };
        let bytes = serde_json::to_vec_pretty(&file).map_err(|e| StoreError::Format(e.to_string()))?;
        let path = self.identity_path();
        write_atomic(&path, &bytes)?;
        restrict_file(&path);
        Ok(())
    }

    pub fn load_peers(&self) -> Result<Vec<PeerRecord>, StoreError> {
        let path = self.peers_path();
        match fs::read(&path) {
            Ok(bytes) => {
                let parsed: PeersFile = serde_json::from_slice(&bytes)
                    .map_err(|e| StoreError::Format(format!("{} is not valid: {e}", path.display())))?;
                if parsed.version != 1 {
                    return Err(StoreError::Format(format!("{} has unsupported version {}", path.display(), parsed.version)));
                }
                // Validate every key up front so a corrupt file is noticed.
                for p in &parsed.peers {
                    p.public_key()?;
                }
                Ok(parsed.peers)
            }
            Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Vec::new()),
            Err(e) => Err(StoreError::Io(e)),
        }
    }

    fn save_peers(&self, peers: &[PeerRecord]) -> Result<(), StoreError> {
        let file = PeersFile { version: 1, peers: peers.to_vec() };
        let bytes = serde_json::to_vec_pretty(&file).map_err(|e| StoreError::Format(e.to_string()))?;
        write_atomic(&self.peers_path(), &bytes)
    }

    /// Adds or replaces a pairing. Returns true when an existing record for
    /// the same phone was replaced.
    pub fn upsert_peer(&self, public_key: &[u8; 32], name: &str, added_unix: u64) -> Result<bool, StoreError> {
        let mut peers = self.load_peers()?;
        let id = b64(public_key);
        let existed = peers.iter().any(|p| p.id == id);
        peers.retain(|p| p.id != id);
        let name = crate::proto::sanitize_name(name);
        peers.push(PeerRecord {
            id,
            name: if name.is_empty() { "Phone".to_string() } else { name },
            added: added_unix,
        });
        self.save_peers(&peers)?;
        Ok(existed)
    }

    pub fn remove_peer(&self, public_key: &[u8; 32]) -> Result<bool, StoreError> {
        let mut peers = self.load_peers()?;
        let before = peers.len();
        let id = b64(public_key);
        peers.retain(|p| p.id != id);
        if peers.len() == before {
            return Ok(false);
        }
        self.save_peers(&peers)?;
        Ok(true)
    }

    /// All paired phone identity keys (what `pc_session` needs).
    pub fn peer_keys(&self) -> Result<Vec<[u8; 32]>, StoreError> {
        self.load_peers()?.iter().map(|p| p.public_key()).collect()
    }
}

/// Finds one peer by 16-hex device id or by name (case-insensitive).
pub fn find_peer<'a>(peers: &'a [PeerRecord], selector: &str) -> Result<&'a PeerRecord, String> {
    let sel = selector.trim();
    if sel.is_empty() {
        return Err("give a paired phone's id or name".into());
    }
    let mut matches: Vec<&PeerRecord> = Vec::new();
    for p in peers {
        let id = p.device_id().unwrap_or_default();
        if id.eq_ignore_ascii_case(sel) || p.name.eq_ignore_ascii_case(sel) {
            matches.push(p);
        }
    }
    match matches.len() {
        0 => Err(format!("no paired phone matches \"{sel}\" (see `orbo-link peers`)")),
        1 => Ok(matches[0]),
        _ => Err(format!("\"{sel}\" matches more than one pairing; use the id from `orbo-link peers`")),
    }
}

pub fn now_unix() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

/// Formats unix seconds as a UTC `YYYY-MM-DD` date.
pub fn date_string(unix_secs: u64) -> String {
    let z = (unix_secs / 86_400) as i64 + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    format!("{y:04}-{m:02}-{d:02}")
}

fn default_pc_name() -> String {
    for key in ["COMPUTERNAME", "HOSTNAME"] {
        if let Ok(v) = std::env::var(key) {
            let name = crate::proto::sanitize_name(&v);
            if !name.is_empty() {
                return name;
            }
        }
    }
    "PC".to_string()
}

/// Writes `bytes` to `path` atomically: a temporary sibling file is written,
/// flushed and then renamed over the target.
fn write_atomic(path: &Path, bytes: &[u8]) -> Result<(), StoreError> {
    use std::io::Write;
    let tmp = path.with_extension(format!("tmp-{}", std::process::id()));
    {
        let mut f = fs::File::create(&tmp)?;
        f.write_all(bytes)?;
        f.sync_all()?;
    }
    match fs::rename(&tmp, path) {
        Ok(()) => Ok(()),
        Err(e) => {
            let _ = fs::remove_file(&tmp);
            Err(StoreError::Io(e))
        }
    }
}

#[cfg(unix)]
fn restrict_file(path: &Path) {
    use std::os::unix::fs::PermissionsExt;
    let _ = fs::set_permissions(path, fs::Permissions::from_mode(0o600));
}

#[cfg(not(unix))]
fn restrict_file(_path: &Path) {}

#[cfg(unix)]
fn restrict_dir(path: &Path) {
    use std::os::unix::fs::PermissionsExt;
    let _ = fs::set_permissions(path, fs::Permissions::from_mode(0o700));
}

#[cfg(not(unix))]
fn restrict_dir(_path: &Path) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn date_formatting() {
        assert_eq!(date_string(0), "1970-01-01");
        assert_eq!(date_string(951_782_400), "2000-02-29");
        assert_eq!(date_string(1_700_000_000), "2023-11-14");
        assert_eq!(date_string(1_767_000_000), "2025-12-29");
    }

    #[test]
    fn identity_is_created_once_and_reloaded() {
        let dir = std::env::temp_dir().join(format!("orbo-link-store-test-{}", crate::crypto::hex_lower(&crate::crypto::random_bytes::<8>())));
        let store = Store::open(&dir).unwrap();
        let first = store.load_or_create_identity(Some("Test PC")).unwrap();
        assert_eq!(first.name, "Test PC");
        let second = store.load_or_create_identity(Some("Other")).unwrap();
        assert_eq!(second.name, "Test PC");
        assert_eq!(first.identity.public_bytes(), second.identity.public_bytes());
        assert_eq!(first.identity.secret_bytes(), second.identity.secret_bytes());
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn peers_upsert_replace_and_remove() {
        let dir = std::env::temp_dir().join(format!("orbo-link-store-test-{}", crate::crypto::hex_lower(&crate::crypto::random_bytes::<8>())));
        let store = Store::open(&dir).unwrap();
        let key_a = Identity::generate().public_bytes();
        let key_b = Identity::generate().public_bytes();
        assert!(!store.upsert_peer(&key_a, "Phone A", 100).unwrap());
        assert!(store.upsert_peer(&key_a, "Phone A2", 200).unwrap());
        assert!(!store.upsert_peer(&key_b, "Phone B", 300).unwrap());
        let peers = store.load_peers().unwrap();
        assert_eq!(peers.len(), 2);
        assert_eq!(peers[0].name, "Phone A2");
        assert_eq!(peers[0].added, 200);
        assert_eq!(peers[1].name, "Phone B");
        assert_eq!(store.peer_keys().unwrap().len(), 2);

        let found = find_peer(&peers, "phone b").unwrap();
        assert_eq!(found.name, "Phone B");
        let by_id = find_peer(&peers, &peers[0].device_id().unwrap()).unwrap();
        assert_eq!(by_id.name, "Phone A2");
        assert!(find_peer(&peers, "nope").is_err());

        assert!(store.remove_peer(&key_a).unwrap());
        assert!(!store.remove_peer(&key_a).unwrap());
        assert_eq!(store.load_peers().unwrap().len(), 1);
        let _ = fs::remove_dir_all(&dir);
    }
}
