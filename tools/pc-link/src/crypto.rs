//! Cryptographic primitives for Orbo Link protocol v1.
//!
//! X25519 (RFC 7748) + HKDF-SHA-256 (RFC 5869) + ChaCha20-Poly1305
//! (RFC 8439) + HMAC-SHA-256. No custom cryptography is invented here:
//! every construction is a standard one, combined as described in
//! `docs/PC_LINK_PROTOCOL.md`.

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use chacha20poly1305::{ChaCha20Poly1305, Key, Nonce};
use hkdf::Hkdf;
use hmac::{Hmac, Mac};
use rand_core::{OsRng, RngCore};
use sha2::{Digest, Sha256};
use std::fmt;
use x25519_dalek::{PublicKey, StaticSecret};

pub const LABEL: &[u8] = b"orbo-link/v1";
pub const AEAD_AAD: &[u8] = LABEL;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum CryptoError {
    BadEncoding(String),
    AllZeroSecret,
    Aead,
}

impl fmt::Display for CryptoError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            CryptoError::BadEncoding(what) => write!(f, "invalid base64 for {what}"),
            CryptoError::AllZeroSecret => write!(f, "peer key produced an all-zero shared secret"),
            CryptoError::Aead => write!(f, "message authentication failed"),
        }
    }
}

impl std::error::Error for CryptoError {}

pub fn random_bytes<const N: usize>() -> [u8; N] {
    let mut out = [0u8; N];
    OsRng.fill_bytes(&mut out);
    out
}

pub fn b64(bytes: &[u8]) -> String {
    B64.encode(bytes)
}

pub fn unb64(s: &str, what: &str) -> Result<Vec<u8>, CryptoError> {
    B64.decode(s).map_err(|_| CryptoError::BadEncoding(what.to_string()))
}

pub fn unb64_exact<const N: usize>(s: &str, what: &str) -> Result<[u8; N], CryptoError> {
    let v = unb64(s, what)?;
    v.try_into()
        .map_err(|_| CryptoError::BadEncoding(format!("{what} (wrong length)")))
}

pub fn sha256(bytes: &[u8]) -> [u8; 32] {
    Sha256::digest(bytes).into()
}

pub fn hex_lower(bytes: &[u8]) -> String {
    hex::encode(bytes)
}

/// Display/lookup id: first 8 bytes of SHA-256("orbo-link/v1 device" ‖ public key).
pub fn device_id(public: &[u8; 32]) -> String {
    let mut h = Sha256::new();
    h.update(b"orbo-link/v1 device");
    h.update(public);
    let d = h.finalize();
    hex::encode(&d[..8])
}

/// An X25519 keypair. Used for both long-term identities and per-connection
/// ephemeral keys.
#[derive(Clone)]
pub struct Identity {
    secret: StaticSecret,
    public: PublicKey,
}

impl Identity {
    pub fn generate() -> Self {
        Self::from_secret(random_bytes::<32>())
    }

    pub fn from_secret(secret: [u8; 32]) -> Self {
        let secret = StaticSecret::from(secret);
        let public = PublicKey::from(&secret);
        Self { secret, public }
    }

    pub fn secret_bytes(&self) -> [u8; 32] {
        self.secret.to_bytes()
    }

    pub fn public_bytes(&self) -> [u8; 32] {
        *self.public.as_bytes()
    }

    pub fn public_b64(&self) -> String {
        b64(self.public.as_bytes())
    }

    pub fn device_id(&self) -> String {
        device_id(self.public.as_bytes())
    }

    /// X25519 with the peer's public key; rejects the all-zero output.
    pub fn agree(&self, peer_public: &[u8; 32]) -> Result<[u8; 32], CryptoError> {
        let shared = self.secret.diffie_hellman(&PublicKey::from(*peer_public));
        let bytes = shared.to_bytes();
        if bytes == [0u8; 32] {
            return Err(CryptoError::AllZeroSecret);
        }
        Ok(bytes)
    }
}

impl fmt::Debug for Identity {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        // Never print the private half.
        f.debug_struct("Identity")
            .field("public", &self.public_b64())
            .finish()
    }
}

pub fn hkdf_sha256(salt: &[u8], ikm: &[u8], info: &[u8], out: &mut [u8]) {
    let hk = Hkdf::<Sha256>::new(Some(salt), ikm);
    hk.expand(info, out).expect("HKDF-SHA-256 output length is at most 255*32");
}

pub fn hmac_sha256(key: &[u8], msg: &[u8]) -> [u8; 32] {
    let mut mac = <Hmac<Sha256> as Mac>::new_from_slice(key).expect("HMAC accepts keys of any length");
    mac.update(msg);
    mac.finalize().into_bytes().into()
}

pub fn constant_time_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0u8;
    for (x, y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

/// 12-byte ChaCha20-Poly1305 nonce: 4 zero bytes + 8-byte big-endian counter.
pub fn counter_nonce(counter: u64) -> [u8; 12] {
    let mut nonce = [0u8; 12];
    nonce[4..].copy_from_slice(&counter.to_be_bytes());
    nonce
}

pub fn aead_seal(key: &[u8; 32], nonce: &[u8; 12], plaintext: &[u8], aad: &[u8]) -> Result<Vec<u8>, CryptoError> {
    let cipher = ChaCha20Poly1305::new(Key::from_slice(key));
    cipher
        .encrypt(Nonce::from_slice(nonce), Payload { msg: plaintext, aad })
        .map_err(|_| CryptoError::Aead)
}

pub fn aead_open(key: &[u8; 32], nonce: &[u8; 12], ciphertext: &[u8], aad: &[u8]) -> Result<Vec<u8>, CryptoError> {
    let cipher = ChaCha20Poly1305::new(Key::from_slice(key));
    cipher
        .decrypt(Nonce::from_slice(nonce), Payload { msg: ciphertext, aad })
        .map_err(|_| CryptoError::Aead)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn unhex(s: &str) -> Vec<u8> {
        hex::decode(s).expect("valid hex in test vector")
    }

    #[test]
    fn sha256_known_vector() {
        assert_eq!(
            hex_lower(&sha256(b"abc")),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }

    #[test]
    fn x25519_rfc7748_vector() {
        let alice = Identity::from_secret(unhex(
            "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a",
        ).try_into().unwrap());
        let bob = Identity::from_secret(unhex(
            "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb",
        ).try_into().unwrap());
        assert_eq!(
            hex_lower(&alice.public_bytes()),
            "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"
        );
        assert_eq!(
            hex_lower(&bob.public_bytes()),
            "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"
        );
        let shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742";
        assert_eq!(hex_lower(&alice.agree(&bob.public_bytes()).unwrap()), shared);
        assert_eq!(hex_lower(&bob.agree(&alice.public_bytes()).unwrap()), shared);
    }

    #[test]
    fn x25519_rejects_low_order_public_key() {
        let alice = Identity::generate();
        let zero = [0u8; 32];
        assert_eq!(alice.agree(&zero), Err(CryptoError::AllZeroSecret));
    }

    #[test]
    fn hkdf_rfc5869_case1() {
        let ikm = [0x0bu8; 22];
        let salt = unhex("000102030405060708090a0b0c");
        let info = unhex("f0f1f2f3f4f5f6f7f8f9");
        let mut okm = [0u8; 42];
        hkdf_sha256(&salt, &ikm, &info, &mut okm);
        assert_eq!(
            hex_lower(&okm),
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        );
    }

    #[test]
    fn chacha20poly1305_rfc8439_aead_vector() {
        let key: [u8; 32] = unhex(
            "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f",
        ).try_into().unwrap();
        let nonce: [u8; 12] = unhex("070000004041424344454647").try_into().unwrap();
        let aad = unhex("50515253c0c1c2c3c4c5c6c7");
        let plaintext = b"Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.";
        let expected = unhex(concat!(
            "d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6",
            "3dbea45e8ca9671282fafb69da92728b1a71de0a9e060b2905d6a5b67ecd3b36",
            "92ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc",
            "3ff4def08e4b7a9de576d26586cec64b61161ae10b594f09e26a7e902ecbd0600691"
        ));
        let sealed = aead_seal(&key, &nonce, plaintext, &aad).unwrap();
        assert_eq!(sealed, expected);
        assert_eq!(aead_open(&key, &nonce, &sealed, &aad).unwrap(), plaintext);
        // Tampered ciphertext or AAD must fail.
        let mut bad = sealed.clone();
        bad[0] ^= 1;
        assert!(aead_open(&key, &nonce, &bad, &aad).is_err());
        assert!(aead_open(&key, &nonce, &sealed, b"other").is_err());
    }

    #[test]
    fn counter_nonce_layout() {
        assert_eq!(counter_nonce(0), [0u8; 12]);
        assert_eq!(
            counter_nonce(1),
            [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1]
        );
        assert_eq!(
            counter_nonce(0x0102030405060708),
            [0, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8]
        );
    }

    #[test]
    fn hmac_and_constant_time_eq() {
        // RFC 4231 test case 1.
        let key = [0x0bu8; 20];
        assert_eq!(
            hex_lower(&hmac_sha256(&key, b"Hi There")),
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7"
        );
        assert!(constant_time_eq(b"abc", b"abc"));
        assert!(!constant_time_eq(b"abc", b"abd"));
        assert!(!constant_time_eq(b"abc", b"ab"));
    }

    #[test]
    fn device_id_shape() {
        let me = Identity::generate();
        let id = me.device_id();
        assert_eq!(id.len(), 16);
        assert!(id.chars().all(|c| c.is_ascii_hexdigit()));
        assert_eq!(id, device_id(&me.public_bytes()));
    }
}
