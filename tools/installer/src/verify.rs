//! Artifact verification: SHA-256 hashing and detached ECDSA P-256 /
//! SHA256withECDSA signatures (ASN.1 DER, base64 text) — the same scheme the
//! Store uses for its catalog, so one key format and one signing tool cover
//! both.
//!
//! Public keys are X.509 SubjectPublicKeyInfo DER (as a `.der`/byte file,
//! PEM, base64 text, or a base64 string) or a raw 65-byte uncompressed SEC1
//! point. Private keys are never needed here.

use crate::{fail, read_file_limited, Error, Result};
use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use p256::ecdsa::signature::hazmat::PrehashVerifier;
use p256::ecdsa::{Signature, VerifyingKey};
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::{BufReader, Read};
use std::path::Path;

/// A detached signature file is short base64 text; anything bigger is a mistake.
pub const MAX_SIGNATURE_FILE_BYTES: u64 = 4096;

/// DER encoding of the fixed P-256 SubjectPublicKeyInfo header:
/// SEQUENCE { SEQUENCE { OID ecPublicKey, OID prime256v1 }, BIT STRING (0 unused bits) }
const P256_SPKI_PREFIX: [u8; 26] = [
    0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a,
    0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00,
];

/// `true` for exactly 64 lowercase hexadecimal characters (the Store and
/// manifest format).
pub fn valid_sha256_hex(value: &str) -> bool {
    value.len() == 64 && value.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

pub fn sha256_bytes(data: &[u8]) -> [u8; 32] {
    let mut hasher = Sha256::new();
    hasher.update(data);
    let digest = hasher.finalize();
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

pub fn sha256_hex_bytes(data: &[u8]) -> String {
    hex::encode(sha256_bytes(data))
}

/// Result of hashing a file: lowercase hex SHA-256 and the exact byte size.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FileHash {
    pub sha256: String,
    pub size: u64,
}

/// Streams a file through SHA-256 (no full-file buffering).
pub fn hash_file(path: &Path) -> Result<FileHash> {
    let display = path.display();
    let file = File::open(path)
        .map_err(|e| Error::Msg(format!("could not open `{display}`: {e}")))?;
    let meta = file
        .metadata()
        .map_err(|e| Error::Msg(format!("could not read `{display}`: {e}")))?;
    if !meta.is_file() {
        return fail(format!("`{display}` is not a file"));
    }
    let mut reader = BufReader::new(file);
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 65536];
    let mut size = 0u64;
    loop {
        let n = reader
            .read(&mut buf)
            .map_err(|e| Error::Msg(format!("could not read `{display}`: {e}")))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
        size += n as u64;
    }
    Ok(FileHash {
        sha256: hex::encode(hasher.finalize()),
        size,
    })
}

/// Checks a file's hash and optional size against expected values with
/// human-readable mismatch errors.
pub fn check_against_expected(
    actual: &FileHash,
    expected_sha256: &str,
    expected_size: Option<u64>,
    label: &str,
) -> Result<()> {
    if !valid_sha256_hex(expected_sha256) {
        return fail(format!(
            "invalid expected SHA-256 `{expected_sha256}` (need 64 lowercase hex characters)"
        ));
    }
    if actual.sha256 != expected_sha256 {
        return fail(format!(
            "SHA-256 mismatch for {label}: expected {expected_sha256}, got {}",
            actual.sha256
        ));
    }
    if let Some(size) = expected_size {
        if actual.size != size {
            return fail(format!(
                "size mismatch for {label}: expected {size} bytes, got {} bytes",
                actual.size
            ));
        }
    }
    Ok(())
}

fn decode_pem_public_key(text: &str) -> Result<Vec<u8>> {
    let mut body = String::new();
    let mut inside = false;
    for line in text.lines() {
        let line = line.trim();
        if line.starts_with("-----BEGIN PUBLIC KEY-----") {
            inside = true;
            continue;
        }
        if line.starts_with("-----END PUBLIC KEY-----") {
            if !inside {
                return fail("public key PEM has an unexpected END line");
            }
            break;
        }
        if inside {
            body.push_str(line);
        }
    }
    if body.is_empty() {
        return fail("public key PEM has no key data");
    }
    B64.decode(body.as_bytes())
        .map_err(|_| Error::Msg("public key PEM is not valid base64".to_string()))
}

fn sec1_point(bytes: &[u8]) -> Result<Vec<u8>> {
    fn from_der(der: &[u8]) -> Option<Vec<u8>> {
        if der.len() == 91 && der.starts_with(&P256_SPKI_PREFIX) && der[26] == 0x04 {
            Some(der[26..].to_vec())
        } else {
            None
        }
    }
    if let Some(point) = from_der(bytes) {
        return Ok(point);
    }
    if bytes.len() == 65 && bytes[0] == 0x04 {
        return Ok(bytes.to_vec());
    }
    // A file may hold base64 text (with or without line breaks).
    if let Ok(text) = std::str::from_utf8(bytes) {
        let compact: String = text.chars().filter(|c| !c.is_whitespace()).collect();
        if !compact.is_empty() && compact.len() <= 4096 {
            if let Ok(decoded) = B64.decode(compact.as_bytes()) {
                if let Some(point) = from_der(&decoded) {
                    return Ok(point);
                }
                if decoded.len() == 65 && decoded[0] == 0x04 {
                    return Ok(decoded);
                }
            }
        }
    }
    fail(
        "not a P-256 public key: expected X.509 SubjectPublicKeyInfo DER, PEM, or base64, or a 65-byte uncompressed SEC1 point",
    )
}

/// Parses a P-256 public key from a path (DER, PEM, base64 text, or raw SEC1
/// point) or directly from a PEM / base64 string.
pub fn parse_public_key(input: &str) -> Result<VerifyingKey> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return fail("public key is empty");
    }
    let raw: Vec<u8> = if trimmed.contains("-----BEGIN PUBLIC KEY-----") {
        decode_pem_public_key(trimmed)?
    } else {
        let path = Path::new(trimmed);
        if path.is_file() {
            let bytes = std::fs::read(path)
                .map_err(|e| Error::Msg(format!("could not read public key `{trimmed}`: {e}")))?;
            if let Ok(text) = std::str::from_utf8(&bytes) {
                if text.contains("-----BEGIN PUBLIC KEY-----") {
                    decode_pem_public_key(text)?
                } else {
                    bytes
                }
            } else {
                bytes
            }
        } else {
            trimmed.as_bytes().to_vec()
        }
    };
    let point = sec1_point(&raw)?;
    VerifyingKey::from_sec1_bytes(&point)
        .map_err(|_| Error::Msg("public key is not a valid point on P-256".to_string()))
}

/// Parses a detached signature: base64 text (whitespace ignored) wrapping an
/// ASN.1 DER ECDSA signature.
pub fn parse_signature(signature_text: &str) -> Result<Signature> {
    let compact: String = signature_text.chars().filter(|c| !c.is_whitespace()).collect();
    if compact.is_empty() {
        return fail("signature is empty");
    }
    if compact.len() > MAX_SIGNATURE_FILE_BYTES as usize {
        return fail("signature text is too long");
    }
    let der = B64
        .decode(compact.as_bytes())
        .map_err(|_| Error::Msg("signature is not valid base64".to_string()))?;
    if der.is_empty() || der.len() > 256 {
        return fail("signature has an unexpected length");
    }
    if der[0] != 0x30 {
        return fail("signature is not an ASN.1 DER ECDSA signature");
    }
    Signature::from_der(&der)
        .map_err(|_| Error::Msg("signature is not a valid ECDSA DER signature".to_string()))
}

/// Reads a detached signature file (bounded to 4 KiB) as UTF-8 base64 text.
pub fn read_signature_file(path: &Path) -> Result<String> {
    let bytes = read_file_limited(path, MAX_SIGNATURE_FILE_BYTES, "signature file")?;
    String::from_utf8(bytes)
        .map_err(|_| Error::Msg(format!("signature file `{}` is not UTF-8 text", path.display())))
}

/// Verifies `signature_text` over a SHA-256 digest under `pubkey`.
pub fn verify_digest_bytes(pubkey: &str, digest: &[u8; 32], signature_text: &str) -> Result<()> {
    let key = parse_public_key(pubkey)?;
    let signature = parse_signature(signature_text)?;
    key.verify_prehash(digest, &signature).map_err(|_| {
        Error::Msg(
            "signature does not match (wrong public key, wrong file, or tampered data)".to_string(),
        )
    })
}

/// Verifies a detached signature over the exact bytes of `file`.
pub fn verify_file_signature(file: &Path, sig_path: &Path, pubkey: &str) -> Result<()> {
    let signature_text = read_signature_file(sig_path)?;
    let hash = hash_file(file)?;
    let digest = hex::decode(&hash.sha256)
        .map_err(|_| Error::Msg("internal error: invalid computed SHA-256".to_string()))?;
    let mut digest_bytes = [0u8; 32];
    digest_bytes.copy_from_slice(&digest);
    verify_digest_bytes(pubkey, &digest_bytes, &signature_text)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    const FIX: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/fixtures");
    const MANIFEST: &[u8] = include_bytes!("../tests/fixtures/os-manifest.json");
    const MANIFEST_SIG: &str = include_str!("../tests/fixtures/os-manifest.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");
    const PUB_PEM: &str = include_str!("../tests/fixtures/test-public.pem");
    const STORE_TEST_PUB: &str = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElKutHNubycg0ypTns1r165576J7oKqD8DiM6FC7Pja8FtHjRMPtIqA6svyFikfZoER9jCQTLXWbkfAJlZjsIzg==";

    fn fx(name: &str) -> PathBuf {
        PathBuf::from(FIX).join(name)
    }

    #[test]
    fn sha256_matches_known_vectors() {
        assert_eq!(
            sha256_hex_bytes(b""),
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        );
        assert_eq!(
            sha256_hex_bytes(b"abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
        assert!(valid_sha256_hex(&sha256_hex_bytes(b"abc")));
        assert!(!valid_sha256_hex(&"A".repeat(64)));
        assert!(!valid_sha256_hex(&"a".repeat(63)));
        assert!(!valid_sha256_hex(&"g".repeat(64)));
    }

    #[test]
    fn hash_file_streams_and_reports_size() {
        let h = hash_file(&fx("os-manifest.json")).unwrap();
        assert_eq!(h.size, MANIFEST.len() as u64);
        assert_eq!(h.sha256, sha256_hex_bytes(MANIFEST));
    }

    #[test]
    fn public_key_parses_in_every_documented_form() {
        let expected_point_len = 65;
        for input in [
            fx("test-public.der").to_string_lossy().into_owned(),
            fx("test-public.sec1").to_string_lossy().into_owned(),
            fx("test-public.b64").to_string_lossy().into_owned(),
            fx("test-public.pem").to_string_lossy().into_owned(),
            PUB_B64.trim().to_string(),
            PUB_PEM.to_string(),
        ] {
            let key = parse_public_key(&input).unwrap_or_else(|e| panic!("{input}: {e}"));
            assert_eq!(key.to_encoded_point(false).as_bytes().len(), expected_point_len);
            verify_digest_bytes(&input, &sha256_bytes(MANIFEST), MANIFEST_SIG).unwrap();
        }
    }

    #[test]
    fn valid_signature_verifies_and_tampering_fails() {
        verify_digest_bytes(PUB_B64, &sha256_bytes(MANIFEST), MANIFEST_SIG).unwrap();
        let mut tampered = MANIFEST.to_vec();
        tampered[10] ^= 0x01;
        let e = verify_digest_bytes(PUB_B64, &sha256_bytes(&tampered), MANIFEST_SIG)
            .unwrap_err()
            .to_string();
        assert!(e.contains("does not match"), "{e}");
    }

    #[test]
    fn wrong_public_key_is_rejected() {
        let e = verify_digest_bytes(STORE_TEST_PUB, &sha256_bytes(MANIFEST), MANIFEST_SIG)
            .unwrap_err()
            .to_string();
        assert!(e.contains("does not match"), "{e}");
    }

    #[test]
    fn malformed_keys_and_signatures_are_rejected() {
        assert!(parse_public_key("").is_err());
        assert!(parse_public_key("not-a-key").is_err());
        assert!(parse_public_key("AAAA").is_err());
        assert!(parse_signature("").is_err());
        assert!(parse_signature("!!!not base64!!!").is_err());
        assert!(parse_signature(&B64.encode([0u8; 10])).is_err());
        let bad_der = B64.encode([0x30u8, 0x01, 0x00]);
        assert!(parse_signature(&bad_der).is_err());
    }

    #[test]
    fn file_signature_and_hash_checks_work() {
        verify_file_signature(&fx("os-manifest.json"), &fx("os-manifest.json.sig"), PUB_B64).unwrap();
        let h = hash_file(&fx("os-manifest.json")).unwrap();
        check_against_expected(&h, &sha256_hex_bytes(MANIFEST), Some(MANIFEST.len() as u64), "manifest")
            .unwrap();
        let e = check_against_expected(&h, &"0".repeat(64), None, "manifest")
            .unwrap_err()
            .to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");
        let e = check_against_expected(&h, &h.sha256, Some(h.size + 1), "manifest")
            .unwrap_err()
            .to_string();
        assert!(e.contains("size mismatch"), "{e}");
    }

    #[test]
    fn signature_file_limit_is_enforced() {
        let big = fx("too-big.sig");
        std::fs::write(&big, vec![b'A'; (MAX_SIGNATURE_FILE_BYTES + 1) as usize]).unwrap();
        let e = read_signature_file(&big).unwrap_err().to_string();
        std::fs::remove_file(&big).ok();
        assert!(e.contains("too large"), "{e}");
    }
}
