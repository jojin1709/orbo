//! Store catalog v2 parsing, freshness and signature verification.
//!
//! This mirrors `apps/store/src/main/kotlin/org/orbo/store/data/Catalog.kt`
//! and `CatalogSecurity.kt`: the catalog is UTF-8 JSON signed with ECDSA
//! P-256 / SHA256withECDSA over the exact raw bytes (`catalog.json` +
//! `catalog.json.sig`, base64 DER).
//!
//! v2 adds a rising `sequence` number, an `expires` UTC date, and a
//! per-app `signerSha256`. Expired catalogs are rejected everywhere. The
//! Store keeps the last accepted sequence in its private preferences; the
//! CLI keeps a small per-URL sequence map under the user state directory
//! (`ORBO_INSTALLER_STATE_DIR` overrides the location).

use crate::urlcheck::validate_download_url;
use crate::verify::{read_signature_file, sha256_bytes, valid_sha256_hex, verify_digest_bytes};
use crate::{fail, read_file_limited, Error, Result};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashSet};
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

pub const CATALOG_FORMAT_VERSION: u32 = 2;
pub const MAX_CATALOG_BYTES: u64 = 1_000_000;
pub const MAX_APK_BYTES: u64 = 100_000_000;
const MAX_PACKAGE_NAME_LEN: usize = 255;
const SEQUENCE_FILE: &str = "catalog-sequence.json";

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
    pub signer_sha256: String,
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
        out.push_str(&format!("Signer SHA-256: {}\n", self.signer_sha256));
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
        out.push_str(&format!("    Signer SHA-256: {}\n", self.signer_sha256));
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
    pub sequence: u64,
    #[serde(default)]
    pub updated: String,
    pub expires: String,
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

/// Android application id: two or more dot-separated segments, each starting
/// with an ASCII letter and continuing with letters, digits or underscores.
pub fn valid_package_name(value: &str) -> bool {
    if value.is_empty() || value.len() > MAX_PACKAGE_NAME_LEN || !value.is_ascii() {
        return false;
    }
    let mut segments = 0usize;
    for segment in value.split('.') {
        segments += 1;
        let mut chars = segment.chars();
        match chars.next() {
            Some(first) if first.is_ascii_alphabetic() => {}
            _ => return false,
        }
        if !chars.all(|c| c.is_ascii_alphanumeric() || c == '_') {
            return false;
        }
    }
    segments >= 2
}

/// Basic civil-date helpers (no chrono dependency).
fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if (year % 4 == 0 && year % 100 != 0) || year % 400 == 0 {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

/// Parses a strict `YYYY-MM-DD` civil date.
pub fn parse_iso_date(value: &str) -> Result<(i32, u32, u32)> {
    let bytes = value.as_bytes();
    if bytes.len() != 10 || bytes[4] != b'-' || bytes[7] != b'-' {
        return fail(format!("invalid date `{value}` (need YYYY-MM-DD)"));
    }
    if !bytes
        .iter()
        .enumerate()
        .all(|(i, b)| i == 4 || i == 7 || b.is_ascii_digit())
    {
        return fail(format!("invalid date `{value}` (need YYYY-MM-DD)"));
    }
    let year: i32 = value[0..4].parse().map_err(|_| Error::Msg(format!("invalid date `{value}`")))?;
    let month: u32 = value[5..7].parse().map_err(|_| Error::Msg(format!("invalid date `{value}`")))?;
    let day: u32 = value[8..10].parse().map_err(|_| Error::Msg(format!("invalid date `{value}`")))?;
    if !(1..=12).contains(&month) || day == 0 || day > days_in_month(year, month) {
        return fail(format!("invalid date `{value}`"));
    }
    Ok((year, month, day))
}

/// Civil date from days since 1970-01-01 (Howard Hinnant's algorithm).
fn civil_from_days(days: i64) -> (i32, u32, u32) {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    let y = if m <= 2 { y + 1 } else { y };
    (y as i32, m, d)
}

/// Today's UTC date as `(year, month, day)`.
pub fn today_utc() -> (i32, u32, u32) {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    civil_from_days((secs / 86_400) as i64)
}

/// True when `today` is after the catalog's expiry date (the expiry date
/// itself is still valid).
pub fn is_expired(expires: &str, today: (i32, u32, u32)) -> Result<bool> {
    let expiry = parse_iso_date(expires)?;
    Ok(today > expiry)
}

/// Parses and validates catalog JSON (size-capped). Does not check a signature.
pub fn parse_catalog(raw: &[u8]) -> Result<Catalog> {
    parse_catalog_at(raw, today_utc())
}

/// Same as [`parse_catalog`] with an explicit "today" (UTC date) for tests.
pub fn parse_catalog_at(raw: &[u8], today: (i32, u32, u32)) -> Result<Catalog> {
    if raw.len() as u64 > MAX_CATALOG_BYTES {
        return fail(format!(
            "catalog is too large ({} bytes; limit {MAX_CATALOG_BYTES} bytes)",
            raw.len()
        ));
    }
    let mut catalog: Catalog = serde_json::from_slice(raw)
        .map_err(|e| Error::Msg(format!("not valid Store catalog JSON: {e}")))?;
    if catalog.version != CATALOG_FORMAT_VERSION {
        return fail(format!(
            "unsupported catalog version {} (expected {CATALOG_FORMAT_VERSION})",
            catalog.version
        ));
    }
    if catalog.sequence < 1 {
        return fail("catalog sequence must be a positive integer");
    }
    if is_expired(&catalog.expires, today)? {
        return fail(format!(
            "catalog expired on {} (today is UTC {}-{:02}-{:02})",
            catalog.expires, today.0, today.1, today.2
        ));
    }
    let mut seen = HashSet::new();
    for app in &mut catalog.apps {
        if !valid_package_name(&app.package) {
            return fail(format!(
                "catalog entry has an invalid package name `{}` (need at least two dot-separated segments of letters, digits or underscore)",
                app.package
            ));
        }
        validate_download_url(&app.apk_url).map_err(|e| {
            Error::Msg(format!("catalog entry `{}` has an apkUrl that is not allowed: {e}", app.package))
        })?;
        if !valid_sha256_hex(&app.sha256) {
            return fail(format!("invalid SHA-256 for {}", app.package));
        }
        if !valid_sha256_hex(&app.signer_sha256) {
            return fail(format!("invalid signer SHA-256 for {}", app.package));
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

/// Directory holding the small catalog-sequence state file.
pub fn state_dir() -> Option<PathBuf> {
    if let Ok(dir) = std::env::var("ORBO_INSTALLER_STATE_DIR") {
        if !dir.trim().is_empty() {
            return Some(PathBuf::from(dir));
        }
    }
    if let Ok(local) = std::env::var("LOCALAPPDATA") {
        if !local.trim().is_empty() {
            return Some(PathBuf::from(local).join("orbo-installer"));
        }
    }
    if let Ok(state) = std::env::var("XDG_STATE_HOME") {
        if !state.trim().is_empty() {
            return Some(PathBuf::from(state).join("orbo-installer"));
        }
    }
    std::env::var("HOME")
        .ok()
        .filter(|h| !h.trim().is_empty())
        .map(|h| PathBuf::from(h).join(".local").join("state").join("orbo-installer"))
}

/// Rejects a catalog URL whose sequence is not strictly higher than the last
/// one accepted from that exact URL, then records the new high-water mark.
pub fn accept_url_sequence(url: &str, sequence: u64) -> Result<()> {
    let dir = match state_dir() {
        Some(d) => d,
        None => {
            return fail(
                "cannot store the catalog replay high-water mark: no state directory (set ORBO_INSTALLER_STATE_DIR)",
            );
        }
    };
    accept_url_sequence_in(&dir, url, sequence)
}

/// Testable core of [`accept_url_sequence`] with an explicit state directory.
pub fn accept_url_sequence_in(dir: &Path, url: &str, sequence: u64) -> Result<()> {
    let path = dir.join(SEQUENCE_FILE);
    let mut map: BTreeMap<String, u64> = if path.exists() {
        let raw = std::fs::read(&path)
            .map_err(|e| Error::Msg(format!("could not read `{}`: {e}", path.display())))?;
        if raw.len() as u64 > 4 * 1024 * 1024 {
            return fail(format!("catalog sequence state `{}` is too large", path.display()));
        }
        serde_json::from_slice(&raw)
            .map_err(|e| Error::Msg(format!("catalog sequence state `{}` is not valid JSON: {e}", path.display())))?
    } else {
        BTreeMap::new()
    };
    if let Some(&last) = map.get(url) {
        if sequence <= last {
            return fail(format!(
                "catalog replay rejected: sequence {sequence} is not newer than the last accepted sequence {last} for this URL"
            ));
        }
    }
    map.insert(url.to_string(), sequence);
    std::fs::create_dir_all(dir)
        .map_err(|e| Error::Msg(format!("could not create `{}`: {e}", dir.display())))?;
    let data = serde_json::to_vec_pretty(&map)
        .map_err(|e| Error::Msg(format!("could not encode catalog sequence state: {e}")))?;
    std::fs::write(&path, data)
        .map_err(|e| Error::Msg(format!("could not write `{}`: {e}", path.display())))?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    const CATALOG_RAW: &[u8] = include_bytes!("../tests/fixtures/catalog.json");
    const CATALOG_SIG: &str = include_str!("../tests/fixtures/catalog.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");
    const TODAY: (i32, u32, u32) = (2027, 1, 1);

    fn unique_state_dir(tag: &str) -> PathBuf {
        let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("orbo-catalog-state-{tag}-{}-{nanos}", std::process::id()))
    }

    #[test]
    fn fixture_catalog_verifies_and_parses() {
        let raw_catalog = verify_catalog(CATALOG_RAW, CATALOG_SIG, PUB_B64).unwrap();
        let c = parse_catalog_at(CATALOG_RAW, TODAY).unwrap();
        assert_eq!(raw_catalog, c);
        assert_eq!(c.version, 2);
        assert_eq!(c.sequence, 1);
        assert_eq!(c.updated, "2026-12-29");
        assert_eq!(c.expires, "2099-12-31");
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
        assert!(valid_sha256_hex(&app.signer_sha256));
        assert!(app.details().contains("Package: org.orbo.demo"));
        assert!(app.details().contains("Signer SHA-256: a1a1"));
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
        let raw = br#"{"version":2,"sequence":1,"expires":"2099-12-31","apps":[{"package":"org.orbo.x","apkUrl":"https://example.org/x.apk","sha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855","signerSha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"}]}"#;
        let c = parse_catalog_at(raw, TODAY).unwrap();
        assert_eq!(c.apps[0].name, "org.orbo.x");
        assert_eq!(c.apps[0].display_name(), "org.orbo.x");
        assert_eq!(c.apps[0].version_name, "");
        assert_eq!(c.apps[0].permissions_text(), "none listed");
    }

    #[test]
    fn invalid_catalogs_are_rejected() {
        let base = r#"{"version":2,"sequence":1,"updated":"2026-12-29","expires":"2099-12-31","apps":[{"package":"org.orbo.x","name":"X","versionName":"1.0","apkUrl":"https://example.org/x.apk","sha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855","signerSha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855","permissions":["none"],"notes":""}]}"#;
        parse_catalog_at(base.as_bytes(), TODAY).unwrap();

        for (label, bad) in [
            ("not json", "{".to_string()),
            ("version 1", base.replace("\"version\":2", "\"version\":1")),
            ("version 3", base.replace("\"version\":2", "\"version\":3")),
            ("sequence 0", base.replace("\"sequence\":1", "\"sequence\":0")),
            ("missing sequence", base.replace("\"sequence\":1,", "")),
            ("missing expires", base.replace("\"expires\":\"2099-12-31\",", "")),
            ("bad expires", base.replace("2099-12-31", "2099-02-30")),
            ("expired", base.replace("2099-12-31", "2026-12-31")),
            ("expires today is valid", base.replace("2099-12-31", "2027-01-01")),
            ("http apkUrl", base.replace("https://example.org/x.apk", "http://example.org/x.apk")),
            ("bad sha", base.replace("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\",\"signerSha256", "abc\",\"signerSha256")),
            ("bad signer", base.replace("\"signerSha256\":\"e3b0", "\"signerSha256\":\"xyz")),
            ("empty package", base.replace("org.orbo.x", "")),
            ("path package", base.replace("org.orbo.x", "../../evil")),
            ("no-dot package", base.replace("org.orbo.x", "org")),
            ("missing apkUrl", base.replace(",\"apkUrl\":\"https://example.org/x.apk\"", "")),
            ("missing signerSha256", base.replace(",\"signerSha256\":\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\"", "")),
            ("duplicate package", base.replace("\"apps\":[", "\"apps\":[{\"package\":\"org.orbo.x\",\"apkUrl\":\"https://example.org/x.apk\",\"sha256\":\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\",\"signerSha256\":\"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\"},")),
        ] {
            if label == "expires today is valid" {
                assert!(parse_catalog_at(bad.as_bytes(), TODAY).is_ok(), "{label}");
            } else {
                assert!(parse_catalog_at(bad.as_bytes(), TODAY).is_err(), "{label} should be rejected");
            }
        }
        // The expiry date itself is inclusive; the day after is expired.
        assert!(parse_catalog_at(base.as_bytes(), (2099, 12, 31)).is_ok());
        let e = parse_catalog_at(base.as_bytes(), (2100, 1, 1)).unwrap_err().to_string();
        assert!(e.contains("expired on 2099-12-31"), "{e}");
    }

    #[test]
    fn package_names_follow_android_rules() {
        assert!(valid_package_name("org.orbo.notes"));
        assert!(valid_package_name("a.b_c2"));
        for bad in ["", "org", "org.", ".org", "org..x", "org.1x", "org.x-y", "org/x.y", "../../etc/x", "org.orbo.notes\n"] {
            assert!(!valid_package_name(bad), "{bad:?} should be rejected");
        }
        let long = format!("org.{}", "a".repeat(252));
        assert!(!valid_package_name(&long));
    }

    #[test]
    fn civil_date_helpers_match_known_dates() {
        assert_eq!(parse_iso_date("2027-01-01").unwrap(), (2027, 1, 1));
        assert_eq!(parse_iso_date("2024-02-29").unwrap(), (2024, 2, 29));
        assert!(parse_iso_date("2025-02-29").is_err());
        assert!(parse_iso_date("2027-1-1").is_err());
        assert_eq!(civil_from_days(0), (1970, 1, 1));
        assert_eq!(civil_from_days(19_723), (2024, 1, 1));
        assert_eq!(civil_from_days(20_454), (2026, 1, 1));
        assert_eq!(civil_from_days(20_819), (2027, 1, 1));
    }

    #[test]
    fn url_sequence_must_strictly_increase_per_url() {
        let dir = unique_state_dir("seq");
        let url = "https://example.org/catalog.json";
        accept_url_sequence_in(&dir, url, 3).unwrap();
        accept_url_sequence_in(&dir, url, 4).unwrap();
        let e = accept_url_sequence_in(&dir, url, 4).unwrap_err().to_string();
        assert!(e.contains("replay rejected") && e.contains("sequence 4"), "{e}");
        let e = accept_url_sequence_in(&dir, url, 2).unwrap_err().to_string();
        assert!(e.contains("replay rejected"), "{e}");
        // A different URL has its own high-water mark.
        accept_url_sequence_in(&dir, "https://example.org/other.json", 1).unwrap();
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn oversized_catalog_is_rejected_before_parsing() {
        let huge = vec![b' '; (MAX_CATALOG_BYTES + 1) as usize];
        let e = parse_catalog(&huge).unwrap_err().to_string();
        assert!(e.contains("too large"), "{e}");
    }
}
