//! Pinned public keys for release artifacts and the Store catalog.
//!
//! The installer binary trusts these keys by default instead of whatever
//! `*.pem` happens to sit next to a download. Both keys are ECDSA P-256
//! public halves (X.509 SubjectPublicKeyInfo DER, base64); their private
//! halves live offline outside the repository and are never read here.
//!
//! `--pubkey <key>` still overrides the pinned key for rotation, testing or
//! private catalogs; the fingerprint printed below is what users can compare
//! against the independently published release notes.

/// Orbo OS image release key (signs `orbo-os.json`).
pub const RELEASE_PUBLIC_KEY_BASE64: &str =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEDZqTDhBxphLn7BdmAQyoEYwTXSYXnjrzFBZ7nV3RYloCpVo3AVVmaUaDSSBF9SvdJRM8kXynVhbNIRlbQS/psg==";
/// SHA-256 of the release public key's SubjectPublicKeyInfo DER bytes.
pub const RELEASE_PUBLIC_KEY_SHA256: &str =
    "aa426cf08eab971275f095eaf8ab4f0c8aa3a2a965bfe72725c6ecad14e1e55e";

/// Orbo Store catalog signing key (separate from the OS release key).
pub const CATALOG_PUBLIC_KEY_BASE64: &str =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAExyopbkloc2GkwHZVGn0SEClRUQrrFHR45Rezh+mA2IKNsedTqKEzSXm1MxM21qC/TN054lqomnggbdWOlmQMTw==";
/// SHA-256 of the catalog public key's SubjectPublicKeyInfo DER bytes.
pub const CATALOG_PUBLIC_KEY_SHA256: &str =
    "98e427aabfc1130a57c504225eef3e9e7c99d476c2f2e17bb85ad3ff6fad51bb";
