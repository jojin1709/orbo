//! Orbo Installer: verify releases, sideload Store packages over adb, and
//! flash Orbo OS images with fastboot — with plain-language checks at every
//! destructive step and no telemetry.
//!
//! The binary is `orbo-installer` (see `main.rs`); everything testable lives
//! in this library so device tools can be simulated without touching hardware.

pub mod catalog;
pub mod devices;
pub mod fetch;
pub mod flash;
pub mod manifest;
pub mod runner;
pub mod sideload;
pub mod trust;
pub mod urlcheck;
pub mod verify;

use std::fmt;
use std::fs;
use std::path::Path;

/// Error type for all Installer operations. Messages are written for humans:
/// they say what went wrong and, where useful, what to do next.
#[derive(Debug)]
pub enum Error {
    Io(std::io::Error),
    Msg(String),
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Io(e) => write!(f, "{e}"),
            Error::Msg(m) => write!(f, "{m}"),
        }
    }
}

impl std::error::Error for Error {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Error::Io(e) => Some(e),
            Error::Msg(_) => None,
        }
    }
}

impl From<std::io::Error> for Error {
    fn from(e: std::io::Error) -> Self {
        Error::Io(e)
    }
}

pub type Result<T> = std::result::Result<T, Error>;

/// Returns an error with a human-readable message.
pub fn fail<T>(message: impl Into<String>) -> Result<T> {
    Err(Error::Msg(message.into()))
}

/// Reads a file into memory, refusing anything larger than `max_bytes`
/// (checked before the read, so a huge file cannot exhaust memory).
pub fn read_file_limited(path: &Path, max_bytes: u64, what: &str) -> Result<Vec<u8>> {
    let display = path.display();
    let meta = fs::metadata(path)
        .map_err(|e| Error::Msg(format!("could not read {what} `{display}`: {e}")))?;
    if !meta.is_file() {
        return fail(format!("{what} `{display}` is not a file"));
    }
    if meta.len() > max_bytes {
        return fail(format!(
            "{what} `{display}` is too large ({} bytes; limit {max_bytes} bytes)",
            meta.len()
        ));
    }
    fs::read(path).map_err(|e| Error::Msg(format!("could not read {what} `{display}`: {e}")))
}
