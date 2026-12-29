//! Store catalog v1 parsing and signature verification.
//!
//! This mirrors `apps/store/src/main/kotlin/org/orbo/store/data/Catalog.kt` and
//! `CatalogSecurity.kt`: the catalog is UTF-8 JSON signed with ECDSA P-256 /
//! SHA256withECDSA over the exact raw bytes (`catalog.json` +
//! `catalog.json.sig`, base64 DER).

use crate::urlcheck::validate_download_url;
use crate::verify::{read_signature_file, sha256_bytes, valid_sha256_hex, verify_digest_bytes};
use crate::{fail, read_file_limited, Error, Result};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::path::Path;

pub const MAX_CATALOG_BYTES: u64 = 1_000_000;
pub const MAX_APK_BYTES: u64 = 100_000_000;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogApp {
    pub package: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub version_name: String,
    pub apk_url: String,
    pub sha256: String,
    #[serde(default)]
    pub permissions: Vec<String>,
    #[serde(default)]
    pub notes: String,
}

impl CatalogApp {
    pub fn display_name(&self) -> &str {
        if self.name.trim().is_empty() {
            &self.package
        } else {
            &self.name
        }
    }

    pub fn permissions_text(&self) -> String {
        if self.permissions.is_empty() {
            "none listed".to_string()
        } else {
            self.permissions.join(", ")
        }
    }

    /// Detail block used by `catalog --package`.
    pub fn details(&self) -> String {
        let mut out = String::new();
        out.push_str(&format!("Package: {}\n", self.package));
        out.push_str(&format!("Name: {}\n", self.display_name()));
        out.push_str(&format!("Version: {}\n", self.version_name));
        out.push_str(&format!("APK URL: {}\n", self.apk_url));
        out.push_str(&format!("SHA-256: {}\n", self.sha256));
        out.push_str(&format!("Permissions: {}\n", self.permissions_text()));
        if !self.notes.trim().is_empty() {
            out.push_str(&format!("Notes: {}\n", self.notes));
        }
        out
    }

    /// Compact list line plus indented details for `catalog` / `catalog --list`.
    pub fn list_block(&self) -> String {
        let mut out = String::new();
        let version = if self.version_name.trim().is_empty() {
            String::new()
        } else {
            format!(" {}", self.version_name)
        };
        out.push_str(&format!("- {} — {}{}\n", self.package, self.display_name(), version));
        out.push_str(&format!("    SHA-256: {}\n", self.sha256));
        out.push_str(&format!("    APK: {}\n", self.apk_url));
        out.push_str(&format!("    Permissions: {}\n", self.permissions_text()));
        if !self.notes.trim().is_empty() {
            out.push_str(&format!("    Notes: {}\n", self.notes));
        }
        out
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Catalog {
    pub version: u32,
    #[serde(default)]
    pub updated: String,
    pub apps: Vec<CatalogApp>,
}

impl Catalog {
    pub fn find(&self, package: &str) -> Result<&CatalogApp> {
        match self.apps.iter().find(|a| a.package == package) {
            Some(app) => Ok(app),
            None => {
                let available: Vec<&str> = self.apps.iter().map(|a| a.package.as_str()).collect();
                fail(format!(
                    "package `{package}` is not in the catalog (available: {})",
                    if available.is_empty() { "none".to_string() } else { available.join(", ") }
                ))
            }
        }
    }
}

/// Parses and validates catalog JSON (size-capped). Does not check a signature.
pub fn parse_catalog(raw: &[u8]) -> Result<Catalog> {
    if raw.len() as u64 > MAX_CATALOG_BYTES {
        return fail(format!(
            "catalog is too large ({} bytes; limit {MAX_CATALOG_BYTES} bytes)",
            raw.len()
        ));
    }
    let mut catalog: Catalog = serde_json::from_slice(raw)
        .map_err(|e| Error::Msg(format!("not valid Store catalog JSON: {e}")))?;
    if catalog.version != 1 {
        return fail(format!(
            "unsupported catalog version {} (expected 1)",
            catalog.version
        ));
    }
    let mut seen = HashSet::new();
    for app in &mut catalog.apps {
        if app.package.trim().is_empty() || app.package.len() > 255 {
            return fail("catalog entry has an empty or overlong package name");
        }
        if app.package.chars().any(|c| c.is_whitespace() || c.is_control()) {
            return fail(format!("catalog package `{}` contains whitespace or control characters", app.package));
        }
        validate_download_url(&app.apk_url).map_err(|e| {
            Error::Msg(format!("catalog entry `{}` has an apkUrl that is not allowed: {e}", app.package))
        })?;
        if !valid_sha256_hex(&app.sha256) {
            return fail(format!("invalid SHA-256 for {}", app.package));
        }
        if app.name.trim().is_empty() {
            app.name = app.package.clone();
        }
        if !seen.insert(app.package.clone()) {
            return fail(format!("catalog lists package `{}` more than once", app.package));
        }
    }
    Ok(catalog)
}

/// Verifies the detached signature over the raw catalog bytes, then parses
/// and validates the catalog.
pub fn verify_catalog(raw: &[u8], signature_text: &str, pubkey: &str) -> Result<Catalog> {
    if raw.len() as u64 > MAX_CATALOG_BYTES {
        return fail(format!(
            "catalog is too large ({} bytes; limit {MAX_CATALOG_BYTES} bytes)",
            raw.len()
        ));
    }
    verify_digest_bytes(pubkey, &sha256_bytes(raw), signature_text)?;
    parse_catalog(raw)
}

/// Reads `catalog.json` and its `.sig` from disk, verifies the signature, and
/// returns the catalog.
pub fn load_signed_catalog(catalog_path: &Path, sig_path: &Path, pubkey: &str) -> Result<Catalog> {
    let raw = read_file_limited(catalog_path, MAX_CATALOG_BYTES, "catalog")?;
    let signature_text = read_signature_file(sig_path)?;
    verify_catalog(&raw, &signature_text, pubkey)
}

#[cfg(test)]
mod tests {
    use super::*;

    const CATALOG_RAW: &[u8] = include_bytes!("../tests/fixtures/catalog.json");
    const CATALOG_SIG: &str = include_str!("../tests/fixtures/catalog.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");

    #[test]
    fn fixture_catalog_verifies_and_parses() {
        let c = verify_catalog(CATALOG_RAW, CATALOG_SIG, PUB_B64).unwrap();
        assert_eq!(c.version, 1);
        assert_eq!(c.updated, "2026-12-29");
        assert_eq!(c.apps.len(), 1);
        let app = c.find("org.orbo.demo").unwrap();
        assert_eq!(app.name, "Orbo Demo");
        assert_eq!(app.version_name, "1.0");
        assert_eq!(app.display_name(), "Orbo Demo");
        assert_eq!(
            app.apk_url,
            "https://example.invalid/apks/org.orbo.demo-1.0.apk"
        );
        assert!(valid_sha256_hex(&app.sha256));
        assert!(app.details().contains("Package: org.orbo.demo"));
        assert!(app.list_block().contains("- org.orbo.demo — Orbo Demo 1.0"));
        let e = c.find("org.orbo.missing").unwrap_err().to_string();
        assert!(e.contains("not in the catalog") && e.contains("org.orbo.demo"), "{e}");
    }

    #[test]
    fn tampered_catalog_or_wrong_key_fails() {
        let mut tampered = CATALOG_RAW.to_vec();
        tampered[5] ^= 0x01;
        assert!(verify_catalog(&tampered, CATALOG_SIG, PUB_B64).is_err());
        let e = verify_catalog(CATALOG_RAW, CATALOG_SIG, "not-a-key").unwrap_err().to_string();
        assert!(e.contains("P-256 public key"), "{e}");
        // Signature from another file must fail.
        let other = include_str!("../tests/fixtures/os-manifest.json.sig");
        assert!(verify_catalog(CATALOG_RAW, other, PUB_B64).is_err());
    }

    #[test]
    fn name_defaults_to_package_when_missing() {
        let raw = br#"{"version":1,"apps":[{"package":"org.orbo.x","apkUrl":"https://example.org/x.apk","sha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"}]}"#;
        let c = parse_catalog(raw).unwrap();
        assert_eq!(c.apps[0].name, "org.orbo.x");
        assert_eq!(c.apps[0].display_name(), "org.orbo.x");
        assert_eq!(c.apps[0].version_name, "");
        assert_eq!(c.apps[0].permissions_text(), "none listed");
    }

    #[test]
    fn invalid_catalogs_are_rejected() {
        let base = r#"{"version":1,"updated":"2026-12-29","apps":[{"package":"org.orbo.x","name":"X","versionName":"1.0","apkUrl":"https://example.org/x.apk","sha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855","permissions":["none"],"notes":""}]}"#;
        parse_catalog(base.as_bytes()).unwrap();

        for (label, bad) in [
            ("not json", "{".to_string()),
            ("version 2", base.replace("\"version\":1", "\"version\":2")),
            ("http apkUrl", base.replace("https://example.org/x.apk", "http://example.org/x.apk")),
            ("bad sha", base.replace("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "abc")),
            ("empty package", base.replace("org.orbo.x", "")),
            ("missing apkUrl", base.replace(",\"apkUrl\":\"https://example.org/x.apk\"", "")),
            ("duplicate package", base.replace("\"apps\":[", "\"apps\":[{\"package\":\"org.orbo.x\",\"apkUrl\":\"https://example.org/x.apk\",\"sha256\":\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\"},")),
        ] {
            assert!(parse_catalog(bad.as_bytes()).is_err(), "{label} should be rejected");
        }
    }

    #[test]
    fn oversized_catalog_is_rejected_before_parsing() {
        let huge = vec![b' '; (MAX_CATALOG_BYTES + 1) as usize];
        let e = parse_catalog(&huge).unwrap_err().to_string();
        assert!(e.contains("too large"), "{e}");
    }
}
