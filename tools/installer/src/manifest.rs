//! Signed OS-image manifest (`orbo-os-image/v1`).
//!
//! The manifest is UTF-8 JSON describing one raw partition image for
//! `fastboot flash system`; its detached `.sig` (base64 ECDSA P-256 /
//! SHA256withECDSA over the exact raw manifest bytes) is verified before any
//! field is trusted.

use crate::urlcheck::validate_download_url;
use crate::verify::{
    check_against_expected, hash_file, read_signature_file, sha256_bytes, valid_sha256_hex,
    verify_digest_bytes, FileHash,
};
use crate::{fail, read_file_limited, Error, Result};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::path::Path;

pub const OS_MANIFEST_FORMAT: &str = "orbo-os-image/v1";
pub const MAX_MANIFEST_BYTES: u64 = 1024 * 1024;
pub const MAX_OS_IMAGE_BYTES: u64 = 8 * 1024 * 1024 * 1024;
const MAX_IMAGE_NAME_LEN: usize = 128;
const MAX_PRODUCTS: usize = 64;
const MAX_NOTES_LEN: usize = 4096;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
pub struct OsManifest {
    pub format: String,
    pub name: String,
    pub version: String,
    pub image_name: String,
    pub sha256: String,
    pub size: u64,
    #[serde(default)]
    pub products: Vec<String>,
    #[serde(default)]
    pub image_url: Option<String>,
    #[serde(default)]
    pub notes: String,
}

impl OsManifest {
    pub fn validate(&self) -> Result<()> {
        if self.format != OS_MANIFEST_FORMAT {
            return fail(format!(
                "unsupported manifest format `{}` (expected {OS_MANIFEST_FORMAT})",
                self.format
            ));
        }
        if self.name.trim().is_empty() || self.name.len() > 200 {
            return fail("manifest name must be 1..=200 characters");
        }
        if self.version.trim().is_empty() || self.version.len() > 100 {
            return fail("manifest version must be 1..=100 characters");
        }
        let image = &self.image_name;
        if image.is_empty()
            || image.len() > MAX_IMAGE_NAME_LEN
            || image == "."
            || image == ".."
            || image.contains('/')
            || image.contains('\\')
            || image.chars().any(|c| c.is_control())
        {
            return fail(format!(
                "manifest imageName `{image}` must be a plain file name (no folder or drive path)"
            ));
        }
        if !valid_sha256_hex(&self.sha256) {
            return fail("manifest sha256 must be 64 lowercase hex characters");
        }
        if self.size == 0 || self.size > MAX_OS_IMAGE_BYTES {
            return fail(format!(
                "manifest size {} is out of range (1..={MAX_OS_IMAGE_BYTES} bytes)",
                self.size
            ));
        }
        if self.products.len() > MAX_PRODUCTS {
            return fail(format!("manifest products has too many entries (limit {MAX_PRODUCTS})"));
        }
        let mut seen = HashSet::new();
        for product in &self.products {
            let ok = !product.is_empty()
                && product.len() <= 64
                && product
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'.');
            if !ok {
                return fail(format!(
                    "manifest product `{product}` is invalid (use letters, digits, _ - ., up to 64)"
                ));
            }
            if !seen.insert(product.to_ascii_lowercase()) {
                return fail(format!("manifest products lists `{product}` more than once"));
            }
        }
        if let Some(url) = &self.image_url {
            validate_download_url(url)
                .map_err(|e| Error::Msg(format!("manifest imageUrl is not allowed: {e}")))?;
        }
        if self.notes.chars().count() > MAX_NOTES_LEN {
            return fail(format!("manifest notes is too long (limit {MAX_NOTES_LEN} characters)"));
        }
        Ok(())
    }

    /// True when this image is allowed on the fastboot `product` value.
    /// An empty `products` list means any product (generic image).
    pub fn allows_product(&self, product: &str) -> bool {
        self.products.is_empty()
            || self
                .products
                .iter()
                .any(|p| p.eq_ignore_ascii_case(product.trim()))
    }

    pub fn products_text(&self) -> String {
        if self.products.is_empty() {
            "any product (generic image)".to_string()
        } else {
            self.products.join(", ")
        }
    }

    pub fn summary(&self) -> String {
        let mut out = String::new();
        out.push_str(&format!("Name: {}\n", self.name));
        out.push_str(&format!("Version: {}\n", self.version));
        out.push_str(&format!("Image: {} ({} bytes)\n", self.image_name, self.size));
        out.push_str(&format!("SHA-256: {}\n", self.sha256));
        out.push_str(&format!("Products: {}\n", self.products_text()));
        if let Some(url) = &self.image_url {
            out.push_str(&format!("Image URL: {url}\n"));
        }
        if !self.notes.is_empty() {
            out.push_str(&format!("Notes: {}\n", self.notes));
        }
        out
    }
}

/// Parses and validates manifest JSON (size-capped). Does not check a signature.
pub fn parse_os_manifest(raw: &[u8]) -> Result<OsManifest> {
    if raw.len() as u64 > MAX_MANIFEST_BYTES {
        return fail(format!(
            "manifest is too large ({} bytes; limit {MAX_MANIFEST_BYTES} bytes)",
            raw.len()
        ));
    }
    let manifest: OsManifest = serde_json::from_slice(raw)
        .map_err(|e| Error::Msg(format!("not valid {OS_MANIFEST_FORMAT} JSON: {e}")))?;
    manifest.validate()?;
    Ok(manifest)
}

/// Verifies the detached signature over the raw manifest bytes, then parses
/// and validates them.
pub fn verify_os_manifest(raw: &[u8], signature_text: &str, pubkey: &str) -> Result<OsManifest> {
    if raw.len() as u64 > MAX_MANIFEST_BYTES {
        return fail(format!(
            "manifest is too large ({} bytes; limit {MAX_MANIFEST_BYTES} bytes)",
            raw.len()
        ));
    }
    verify_digest_bytes(pubkey, &sha256_bytes(raw), signature_text)?;
    parse_os_manifest(raw)
}

/// Reads a manifest and its `.sig` from disk, verifies the signature, and
/// returns the validated manifest.
pub fn load_signed_manifest(manifest_path: &Path, sig_path: &Path, pubkey: &str) -> Result<OsManifest> {
    let raw = read_file_limited(manifest_path, MAX_MANIFEST_BYTES, "manifest")?;
    let signature_text = read_signature_file(sig_path)?;
    verify_os_manifest(&raw, &signature_text, pubkey)
}

/// Checks an image file's size and SHA-256 against the manifest.
pub fn verify_image_against_manifest(image: &Path, manifest: &OsManifest) -> Result<FileHash> {
    let actual = hash_file(image)?;
    let label = format!("`{}`", image.display());
    if actual.size != manifest.size {
        return fail(format!(
            "image size mismatch: manifest says {} bytes, `{}` is {} bytes",
            manifest.size,
            image.display(),
            actual.size
        ));
    }
    check_against_expected(&actual, &manifest.sha256, Some(manifest.size), &label)?;
    Ok(actual)
}

#[cfg(test)]
mod tests {
    use super::*;

    const FIX: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/fixtures");
    const MANIFEST_RAW: &[u8] = include_bytes!("../tests/fixtures/os-manifest.json");
    const MANIFEST_SIG: &str = include_str!("../tests/fixtures/os-manifest.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");

    fn fixture_manifest() -> OsManifest {
        serde_json::from_slice(MANIFEST_RAW).unwrap()
    }

    #[test]
    fn fixture_manifest_verifies_and_parses() {
        let m = verify_os_manifest(MANIFEST_RAW, MANIFEST_SIG, PUB_B64).unwrap();
        assert_eq!(m.format, OS_MANIFEST_FORMAT);
        assert_eq!(m.name, "Orbo OS test image");
        assert_eq!(m.version, "0.1");
        assert_eq!(m.image_name, "dummy-system.img");
        assert_eq!(m.size, 4096);
        assert_eq!(m.products, vec!["orbo_test"]);
        assert!(m.allows_product("orbo_test"));
        assert!(!m.allows_product("other"));
        assert!(m.summary().contains("Products: orbo_test"));
    }

    #[test]
    fn tampered_or_wrongly_signed_manifest_fails() {
        let mut tampered = MANIFEST_RAW.to_vec();
        tampered[20] ^= 0x01;
        assert!(verify_os_manifest(&tampered, MANIFEST_SIG, PUB_B64).is_err());
        let other_key = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElKutHNubycg0ypTns1r165576J7oKqD8DiM6FC7Pja8FtHjRMPtIqA6svyFikfZoER9jCQTLXWbkfAJlZjsIzg==";
        assert!(verify_os_manifest(MANIFEST_RAW, MANIFEST_SIG, other_key).is_err());
    }

    #[test]
    fn unknown_fields_and_bad_values_are_rejected() {
        let base = fixture_manifest();
        let with_extra = String::from_utf8(MANIFEST_RAW.to_vec()).unwrap().replacen(
            "\"format\":",
            "\"extra\": true,\n  \"format\":",
            1,
        );
        let e = parse_os_manifest(with_extra.as_bytes()).unwrap_err().to_string();
        assert!(e.contains("JSON"), "{e}");

        let mut m = base.clone();
        m.format = "orbo-os-image/v2".into();
        assert!(m.validate().unwrap_err().to_string().contains("unsupported"));

        for bad_image in ["", ".", "..", "a/b.img", "a\\b.img", "dir/../x.img", &"x".repeat(129)] {
            let mut m = base.clone();
            m.image_name = bad_image.to_string();
            assert!(m.validate().is_err(), "image {bad_image:?} should be rejected");
        }

        let mut m = base.clone();
        m.sha256 = "ABC".into();
        assert!(m.validate().is_err());

        let mut m = base.clone();
        m.size = 0;
        assert!(m.validate().is_err());
        m.size = MAX_OS_IMAGE_BYTES + 1;
        assert!(m.validate().is_err());

        let mut m = base.clone();
        m.products = vec!["ok".into(), "OK".into()];
        assert!(m.validate().unwrap_err().to_string().contains("more than once"));
        m.products = vec!["bad product!".into()];
        assert!(m.validate().is_err());

        let mut m = base.clone();
        m.image_url = Some("http://example.org/image.img".into());
        assert!(m.validate().unwrap_err().to_string().contains("imageUrl"));
        m.image_url = None;
        m.validate().unwrap();

        let mut m = base;
        m.notes = "x".repeat(MAX_NOTES_LEN + 1);
        assert!(m.validate().is_err());
    }

    #[test]
    fn empty_products_allow_any_product() {
        let mut m = fixture_manifest();
        m.products.clear();
        m.validate().unwrap();
        assert!(m.allows_product("anything"));
        assert_eq!(m.products_text(), "any product (generic image)");
    }

    #[test]
    fn image_matches_manifest_fixture() {
        let manifest = fixture_manifest();
        let image = Path::new(FIX).join("dummy-system.img");
        let hash = verify_image_against_manifest(&image, &manifest).unwrap();
        assert_eq!(hash.size, 4096);
        assert_eq!(hash.sha256, manifest.sha256);

        let mut wrong = manifest.clone();
        wrong.sha256 = "0".repeat(64);
        let e = verify_image_against_manifest(&image, &wrong).unwrap_err().to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");

        let mut wrong_size = manifest;
        wrong_size.size = 4095;
        let e = verify_image_against_manifest(&image, &wrong_size).unwrap_err().to_string();
        assert!(e.contains("size mismatch"), "{e}");
    }

    #[test]
    fn load_signed_manifest_reads_files() {
        let dir = Path::new(FIX);
        let m = load_signed_manifest(
            &dir.join("os-manifest.json"),
            &dir.join("os-manifest.json.sig"),
            PUB_B64,
        )
        .unwrap();
        assert_eq!(m.image_name, "dummy-system.img");
    }
}
