//! Length-prefixed framing for Orbo Link protocol v1: u32 big-endian length
//! followed by that many payload bytes.

use std::fmt;
use std::io::{self, Read, Write};

pub const MAX_HANDSHAKE_FRAME: usize = 8_192;
/// Largest secure frame on the wire (ciphertext, including the 16-byte tag).
pub const MAX_FRAME: usize = 131_072;
pub const TAG_BYTES: usize = 16;
pub const MAX_PLAINTEXT: usize = MAX_FRAME - TAG_BYTES;
pub const KIND_JSON: u8 = 0x01;
pub const KIND_CHUNK: u8 = 0x02;
pub const CHUNK_SIZE: usize = 64 * 1024;
pub const MAX_TEXT_BYTES: usize = 64 * 1024;
pub const MAX_FILE_BYTES: u64 = 200 * 1024 * 1024;
pub const MAX_FILE_NAME_CHARS: usize = 200;

#[derive(Debug)]
pub enum FrameError {
    Io(io::Error),
    TooLarge(usize),
    BadLength,
}

impl fmt::Display for FrameError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            FrameError::Io(e) => write!(f, "transport error: {e}"),
            FrameError::TooLarge(n) => write!(f, "frame of {n} bytes exceeds the limit"),
            FrameError::BadLength => write!(f, "invalid frame length"),
        }
    }
}

impl std::error::Error for FrameError {}

impl From<io::Error> for FrameError {
    fn from(e: io::Error) -> Self {
        FrameError::Io(e)
    }
}

fn check_len(len: usize) -> Result<u32, FrameError> {
    if len == 0 {
        return Err(FrameError::BadLength);
    }
    if len > u32::MAX as usize {
        return Err(FrameError::TooLarge(len));
    }
    Ok(len as u32)
}

pub fn write_frame<W: Write>(w: &mut W, payload: &[u8]) -> Result<(), FrameError> {
    let len = check_len(payload.len())?.to_be_bytes();
    w.write_all(&len)?;
    w.write_all(payload)?;
    w.flush()?;
    Ok(())
}

pub fn read_frame<R: Read>(r: &mut R, max: usize) -> Result<Vec<u8>, FrameError> {
    let mut len_bytes = [0u8; 4];
    read_exact_or_eof(r, &mut len_bytes)?;
    let len = u32::from_be_bytes(len_bytes) as usize;
    if len == 0 {
        return Err(FrameError::BadLength);
    }
    if len > max {
        return Err(FrameError::TooLarge(len));
    }
    let mut buf = vec![0u8; len];
    r.read_exact(&mut buf)?;
    Ok(buf)
}

fn read_exact_or_eof<R: Read>(r: &mut R, buf: &mut [u8]) -> Result<(), FrameError> {
    let mut filled = 0;
    while filled < buf.len() {
        match r.read(&mut buf[filled..]) {
            Ok(0) => {
                return Err(FrameError::Io(io::Error::new(
                    io::ErrorKind::UnexpectedEof,
                    "connection closed mid-frame",
                )))
            }
            Ok(n) => filled += n,
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            Err(e) => return Err(FrameError::Io(e)),
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    #[test]
    fn roundtrip_and_limits() {
        let mut buf = Vec::new();
        write_frame(&mut buf, b"hello").unwrap();
        assert_eq!(&buf[..4], &[0, 0, 0, 5]);
        let mut cur = Cursor::new(buf.clone());
        assert_eq!(read_frame(&mut cur, 16).unwrap(), b"hello");

        let mut cur = Cursor::new(buf);
        assert!(matches!(read_frame(&mut cur, 4), Err(FrameError::TooLarge(5))));
    }

    #[test]
    fn empty_and_truncated_frames_are_rejected() {
        let mut buf = Vec::new();
        assert!(matches!(write_frame(&mut buf, b""), Err(FrameError::BadLength)));

        let zero_len = vec![0u8, 0, 0, 0];
        let mut cur = Cursor::new(zero_len);
        assert!(matches!(read_frame(&mut cur, 16), Err(FrameError::BadLength)));

        let truncated = vec![0u8, 0, 0, 5, 1, 2];
        let mut cur = Cursor::new(truncated);
        assert!(matches!(read_frame(&mut cur, 16), Err(FrameError::Io(_))));

        let empty: Vec<u8> = Vec::new();
        let mut cur = Cursor::new(empty);
        assert!(matches!(read_frame(&mut cur, 16), Err(FrameError::Io(_))));
    }

    #[test]
    fn length_checks_do_not_allocate() {
        // Lengths larger than u32 are rejected before any buffer is touched.
        assert!(matches!(check_len(u32::MAX as usize + 1), Err(FrameError::TooLarge(_))));
        assert!(matches!(check_len(usize::MAX), Err(FrameError::TooLarge(_))));
        assert_eq!(check_len(u32::MAX as usize).unwrap(), u32::MAX);
        assert!(matches!(check_len(0), Err(FrameError::BadLength)));
    }

    #[test]
    fn read_frame_checks_the_limit_before_allocating() {
        // A 4 GiB length header must be rejected from the header alone.
        let header = vec![0xffu8, 0xff, 0xff, 0xff];
        let mut cur = Cursor::new(header);
        assert!(matches!(read_frame(&mut cur, MAX_FRAME), Err(FrameError::TooLarge(_))));
    }
}
