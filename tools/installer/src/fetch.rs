//! Explicit, verified downloads through the system `curl` executable.
//!
//! Nothing is downloaded unless the user runs a command with a URL. Plain
//! `http://` is accepted only for loopback hosts (local servers/tests);
//! everything else must be `https://` and curl is told to allow only HTTPS on
//! redirects too. Files are streamed to a temporary `.part` file, checked
//! against the expected size/hash/signature, and only then renamed into
//! place — an existing destination is never overwritten.

use crate::runner::{RunSpec, Runner};
use crate::urlcheck::validate_download_url;
use crate::verify::{self, valid_sha256_hex, FileHash};
use crate::{fail, Error, Result};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

/// Default cap for `fetch`: large enough for a raw system image (8 GiB),
/// matching the OS manifest limit.
pub const DEFAULT_MAX_BYTES: u64 = 8 * 1024 * 1024 * 1024;
/// A detached signature is small base64 text.
pub const MAX_SIGNATURE_DOWNLOAD_BYTES: u64 = 4096;

static TEMP_COUNTER: AtomicU64 = AtomicU64::new(0);

/// Picks the curl executable: `--curl`, then `ORBO_CURL`, then `curl` on PATH.
pub fn resolve_curl(explicit: Option<&str>) -> String {
    if let Some(e) = explicit {
        if !e.trim().is_empty() {
            return e.to_string();
        }
    }
    if let Ok(env) = std::env::var("ORBO_CURL") {
        if !env.trim().is_empty() {
            return env;
        }
    }
    "curl".to_string()
}

/// Builds the curl argument list for one download. Kept separate so tests can
/// assert the TLS and size-cap flags without running curl.
pub fn build_curl_args(url: &str, dest: &Path, max_bytes: u64) -> Result<Vec<String>> {
    validate_download_url(url)?;
    if max_bytes == 0 {
        return fail("download size cap must be at least 1 byte");
    }
    let mut args: Vec<String> = vec![
        "--fail".into(),
        "--silent".into(),
        "--show-error".into(),
        "--location".into(),
        "--globoff".into(),
        "--max-redirs".into(),
        "5".into(),
        "--connect-timeout".into(),
        "20".into(),
        "--max-time".into(),
        "900".into(),
        "--max-filesize".into(),
        max_bytes.to_string(),
    ];
    if url.starts_with("https://") {
        args.extend(["--proto".into(), "=https".into(), "--proto-redir".into(), "=https".into()]);
    } else {
        // Loopback HTTP only (validated above); redirects still have to be HTTPS.
        args.extend(["--proto".into(), "=http,https".into(), "--proto-redir".into(), "=https".into()]);
    }
    args.push("--output".into());
    args.push(dest.to_string_lossy().into_owned());
    args.push("--".into());
    args.push(url.to_string());
    Ok(args)
}

fn unique_temp_path(dir: &Path, extension: &str) -> PathBuf {
    loop {
        let n = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        // Partial downloads are hidden dot-files; a verified APK keeps a
        // visible `.apk` name (adb refuses to install anything else).
        let candidate = if extension == "apk" {
            dir.join(format!(
                "orbo-installer-{}-{nanos}-{n}.apk",
                std::process::id()
            ))
        } else {
            dir.join(format!(
                ".orbo-installer-{}-{nanos}-{n}.{extension}",
                std::process::id()
            ))
        };
        if fs::symlink_metadata(&candidate).is_err() {
            return candidate;
        }
    }
}

/// Removes the temporary download on drop unless it was finalised.
struct TempFile {
    path: PathBuf,
    armed: bool,
}

impl TempFile {
    fn new(path: PathBuf) -> Self {
        TempFile { path, armed: true }
    }
    fn path(&self) -> &Path {
        &self.path
    }
    fn keep(mut self) -> PathBuf {
        self.armed = false;
        self.path.clone()
    }
}

impl Drop for TempFile {
    fn drop(&mut self) {
        if self.armed {
            let _ = fs::remove_file(&self.path);
        }
    }
}

fn download_to_temp(
    runner: &dyn Runner,
    curl: &str,
    url: &str,
    dir: &Path,
    max_bytes: u64,
    what: &str,
    extension: &str,
) -> Result<TempFile> {
    let dest = unique_temp_path(dir, extension);
    let args = build_curl_args(url, &dest, max_bytes).map_err(|e| {
        Error::Msg(format!("{what} URL is not allowed: {e}"))
    })?;
    let guard = TempFile::new(dest);
    let output = runner.run(&RunSpec {
        program: curl.to_string(),
        args,
    })?;
    if !output.success() {
        let detail = output.combined();
        let detail = if detail.is_empty() {
            output.status_text()
        } else {
            format!("{}: {detail}", output.status_text())
        };
        return fail(format!(
            "{what} download failed (curl {detail}). Nothing was saved."
        ));
    }
    let meta = fs::symlink_metadata(guard.path()).map_err(|_| {
        Error::Msg(format!(
            "{what} download did not produce a file (curl reported success). Nothing was saved."
        ))
    })?;
    if !meta.is_file() {
        return fail(format!("{what} download did not produce a regular file"));
    }
    if meta.len() > max_bytes {
        return fail(format!(
            "{what} download is too large ({} bytes; limit {max_bytes} bytes). Nothing was saved.",
            meta.len()
        ));
    }
    Ok(guard)
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FetchReport {
    pub size: u64,
    pub sha256: String,
    pub hash_checked: bool,
    pub signature_checked: bool,
}

pub struct FetchOptions<'a> {
    pub url: &'a str,
    pub out: &'a Path,
    pub sha256: Option<&'a str>,
    pub size: Option<u64>,
    /// Local detached signature file (base64 ECDSA DER).
    pub sig: Option<&'a Path>,
    /// URL of a detached signature file (downloads `<url>.sig` separately).
    pub sig_url: Option<&'a str>,
    pub pubkey: Option<&'a str>,
    pub max_bytes: Option<u64>,
    pub curl: &'a str,
}

/// Downloads `url` to `out` after verifying it with a SHA-256 and/or a
/// detached ECDSA P-256 signature. Refuses to overwrite an existing `out`;
/// on any failure no output and no temp file is left behind.
pub fn fetch_verified(runner: &dyn Runner, opts: &FetchOptions) -> Result<FetchReport> {
    if opts.sig.is_some() && opts.sig_url.is_some() {
        return fail("use either --sig <file> or --sig-url <url>, not both");
    }
    let sig_requested = opts.sig.is_some() || opts.sig_url.is_some();
    if sig_requested && opts.pubkey.is_none() {
        return fail("verifying a signature needs --pubkey <key>");
    }
    if opts.pubkey.is_some() && !sig_requested {
        return fail("--pubkey is only used with --sig or --sig-url");
    }
    if opts.sha256.is_none() && !sig_requested {
        return fail(
            "a download must be verified with --sha256 <hex> or a signature (--sig/--sig-url with --pubkey)",
        );
    }
    if let Some(sha) = opts.sha256 {
        if !valid_sha256_hex(sha) {
            return fail(format!(
                "invalid --sha256 `{sha}` (need 64 lowercase hex characters)"
            ));
        }
    }
    validate_download_url(opts.url)?;
    if let Some(sig_url) = opts.sig_url {
        validate_download_url(sig_url).map_err(|e| Error::Msg(format!("signature URL is not allowed: {e}")))?;
    }
    let max_bytes = opts.max_bytes.unwrap_or(DEFAULT_MAX_BYTES);
    if max_bytes == 0 {
        return fail("download size cap must be at least 1 byte");
    }
    if opts.out.file_name().is_none() {
        return fail(format!(
            "output path `{}` must name a file",
            opts.out.display()
        ));
    }
    if fs::symlink_metadata(opts.out).is_ok() {
        return fail(format!(
            "`{}` already exists; this installer never overwrites files — choose another path",
            opts.out.display()
        ));
    }
    let parent = match opts.out.parent() {
        Some(p) if !p.as_os_str().is_empty() => p.to_path_buf(),
        _ => PathBuf::from("."),
    };
    fs::create_dir_all(&parent).map_err(|e| {
        Error::Msg(format!(
            "could not create output folder `{}`: {e}",
            parent.display()
        ))
    })?;

    // Optional signature download; dropped (and deleted) when this function returns.
    let mut downloaded_sig: Option<TempFile> = None;
    let sig_text: Option<String> = if let Some(path) = opts.sig {
        Some(verify::read_signature_file(path)?)
    } else if let Some(sig_url) = opts.sig_url {
        let temp = download_to_temp(
            runner,
            opts.curl,
            sig_url,
            &parent,
            MAX_SIGNATURE_DOWNLOAD_BYTES,
            "signature",
            "part",
        )?;
        let bytes = fs::read(temp.path())
            .map_err(|e| Error::Msg(format!("could not read downloaded signature: {e}")))?;
        let text = String::from_utf8(bytes)
            .map_err(|_| Error::Msg("downloaded signature is not UTF-8 text".to_string()))?;
        downloaded_sig = Some(temp);
        Some(text)
    } else {
        None
    };

    let temp = download_to_temp(runner, opts.curl, opts.url, &parent, max_bytes, "file", "part")?;
    let actual = verify::hash_file(temp.path())?;
    if let Some(size) = opts.size {
        if actual.size != size {
            return fail(format!(
                "size mismatch for downloaded file: expected {size} bytes, got {} bytes. Nothing was saved.",
                actual.size
            ));
        }
    }
    let hash_checked = opts.sha256.is_some();
    if let Some(sha) = opts.sha256 {
        verify::check_against_expected(&actual, sha, opts.size, "downloaded file").map_err(|e| {
            Error::Msg(format!("{e}. Nothing was saved."))
        })?;
    }
    let signature_checked = if let Some(text) = &sig_text {
        let raw = hex::decode(&actual.sha256)
            .map_err(|_| Error::Msg("internal error: invalid computed SHA-256".to_string()))?;
        let mut digest = [0u8; 32];
        digest.copy_from_slice(&raw);
        verify::verify_digest_bytes(opts.pubkey.unwrap(), &digest, text).map_err(|e| {
            Error::Msg(format!(
                "downloaded file failed signature verification: {e}. Nothing was saved."
            ))
        })?;
        true
    } else {
        false
    };

    if fs::symlink_metadata(opts.out).is_ok() {
        return fail(format!(
            "`{}` appeared while downloading; refusing to overwrite it",
            opts.out.display()
        ));
    }
    fs::rename(temp.path(), opts.out).map_err(|e| {
        Error::Msg(format!(
            "could not move the verified download to `{}`: {e}",
            opts.out.display()
        ))
    })?;
    let _ = temp.keep();
    drop(downloaded_sig);
    Ok(FetchReport {
        size: actual.size,
        sha256: actual.sha256,
        hash_checked,
        signature_checked,
    })
}

/// A verified download that lives in a temporary file and is deleted when
/// dropped (used for APKs installed via sideload).
pub struct TempDownload {
    guard: TempFile,
}

impl TempDownload {
    pub fn path(&self) -> &Path {
        self.guard.path()
    }
}

/// Downloads `url` into a fresh temporary file in `dir`, checks its SHA-256
/// against `expected_sha256`, and returns the still-temporary file plus its
/// hash and size. The file is deleted on any failure and when the guard is
/// dropped.
pub fn download_verified_to_temp(
    runner: &dyn Runner,
    curl: &str,
    url: &str,
    dir: &Path,
    max_bytes: u64,
    expected_sha256: &str,
    what: &str,
) -> Result<(TempDownload, FileHash)> {
    if !valid_sha256_hex(expected_sha256) {
        return fail(format!(
            "invalid expected SHA-256 `{expected_sha256}` for {what}"
        ));
    }
    validate_download_url(url)?;
    if max_bytes == 0 {
        return fail("download size cap must be at least 1 byte");
    }
    fs::create_dir_all(dir)
        .map_err(|e| Error::Msg(format!("could not open temporary folder `{}`: {e}", dir.display())))?;
    // The temp file must end in `.apk`: adb refuses to install any other name.
    let temp = download_to_temp(runner, curl, url, dir, max_bytes, what, "apk")?;
    let actual = verify::hash_file(temp.path())?;
    if let Err(e) = verify::check_against_expected(
        &actual,
        expected_sha256,
        None,
        &format!("downloaded {what}"),
    ) {
        return fail(format!("{e}. The downloaded file was discarded."));
    }
    Ok((TempDownload { guard: temp }, actual))
}

/// Downloads `url` (size-capped) into a temporary file, reads it into memory,
/// and removes the temp file. Used for catalogs/signatures fetched by URL.
pub fn download_bytes(runner: &dyn Runner, curl: &str, url: &str, max_bytes: u64, what: &str) -> Result<Vec<u8>> {
    validate_download_url(url).map_err(|e| Error::Msg(format!("{what} URL is not allowed: {e}")))?;
    let dir = std::env::temp_dir();
    fs::create_dir_all(&dir)
        .map_err(|e| Error::Msg(format!("could not open temporary folder `{}`: {e}", dir.display())))?;
    let temp = download_to_temp(runner, curl, url, &dir, max_bytes, what, "part")?;
    fs::read(temp.path()).map_err(|e| Error::Msg(format!("could not read downloaded {what}: {e}")))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::runner::test_support::{out, MockRunner};
    use std::cell::Cell;
    use std::rc::Rc;
    use std::sync::atomic::AtomicU32;

    const FIX: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/fixtures");
    const MANIFEST: &[u8] = include_bytes!("../tests/fixtures/os-manifest.json");
    const MANIFEST_SIG: &str = include_str!("../tests/fixtures/os-manifest.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");

    static DIR_SEQ: AtomicU32 = AtomicU32::new(0);

    fn scratch_dir(name: &str) -> PathBuf {
        let n = DIR_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "orbo-installer-fetch-unit-{}-{n}-{name}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn output_arg(spec: &RunSpec) -> PathBuf {
        let idx = spec.args.iter().position(|a| a == "--output").expect("--output arg");
        PathBuf::from(&spec.args[idx + 1])
    }

    fn manifest_sha() -> String {
        verify::sha256_hex_bytes(MANIFEST)
    }

    fn mock_curl(files: Vec<(String, Vec<u8>)>) -> impl Fn(&RunSpec) -> Result<crate::runner::RunOutput> {
        move |spec: &RunSpec| {
            let url = spec.args.last().unwrap();
            let (_, bytes) = files.iter().find(|(u, _)| u == url).unwrap_or_else(|| panic!("unexpected url {url}"));
            fs::write(output_arg(spec), bytes).unwrap();
            Ok(out(0, "", ""))
        }
    }

    fn manifest_file() -> Vec<(String, Vec<u8>)> {
        vec![("https://example.invalid/m.json".to_string(), MANIFEST.to_vec())]
    }

    #[test]
    fn curl_args_enforce_https_and_caps() {
        let dest = PathBuf::from("C:/tmp/out.bin");
        let args = build_curl_args("https://example.org/x", &dest, 1234).unwrap();
        let joined = args.join(" ");
        assert!(joined.contains("--proto =https --proto-redir =https"), "{joined}");
        assert!(joined.contains("--max-filesize 1234"), "{joined}");
        assert!(joined.contains("--fail --silent --show-error --location --globoff"), "{joined}");
        assert_eq!(args[args.len() - 2], "--");
        assert_eq!(args[args.len() - 1], "https://example.org/x");
        assert_eq!(args[args.len() - 3], dest.to_string_lossy());

        let http_args = build_curl_args("http://127.0.0.1:8123/x", &dest, 5).unwrap();
        let joined = http_args.join(" ");
        assert!(joined.contains("--proto =http,https --proto-redir =https"), "{joined}");

        assert!(build_curl_args("http://example.org/x", &dest, 5).is_err());
        assert!(build_curl_args("https://example.org/x", &dest, 0).is_err());
    }

    #[test]
    fn fetch_with_sha_and_local_signature_writes_file() {
        let dir = scratch_dir("ok");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(mock_curl(manifest_file()));
        let sha = manifest_sha();
        let sig_path = PathBuf::from(FIX).join("os-manifest.json.sig");
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: Some(&sha),
            size: Some(MANIFEST.len() as u64),
            sig: Some(&sig_path),
            sig_url: None,
            pubkey: Some(PUB_B64),
            max_bytes: None,
            curl: "curl",
        };
        let report = fetch_verified(&runner, &opts).unwrap();
        assert!(report.hash_checked && report.signature_checked);
        assert_eq!(report.size, MANIFEST.len() as u64);
        assert_eq!(fs::read(&out_path).unwrap(), MANIFEST);
        let leftover: Vec<_> = fs::read_dir(&dir).unwrap().map(|e| e.unwrap().file_name()).collect();
        assert_eq!(leftover.len(), 1, "only the final file should remain: {leftover:?}");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn fetch_with_sig_url_downloads_and_verifies_both() {
        let dir = scratch_dir("sigurl");
        let out_path = dir.join("out.json");
        let files = vec![
            ("https://example.invalid/m.json".to_string(), MANIFEST.to_vec()),
            ("https://example.invalid/m.json.sig".to_string(), MANIFEST_SIG.as_bytes().to_vec()),
        ];
        let runner = MockRunner::new(mock_curl(files));
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: None,
            size: None,
            sig: None,
            sig_url: Some("https://example.invalid/m.json.sig"),
            pubkey: Some(PUB_B64),
            max_bytes: Some(1024 * 1024),
            curl: "curl",
        };
        let report = fetch_verified(&runner, &opts).unwrap();
        assert!(!report.hash_checked && report.signature_checked);
        assert_eq!(fs::read(&out_path).unwrap(), MANIFEST);
        let calls = runner.calls();
        assert_eq!(calls.len(), 2);
        let sig_call = calls.iter().find(|c| c.args.last().unwrap().ends_with(".sig")).unwrap();
        assert!(sig_call.args.join(" ").contains("--max-filesize 4096"));
        let leftover: Vec<_> = fs::read_dir(&dir).unwrap().map(|e| e.unwrap().file_name()).collect();
        assert_eq!(leftover.len(), 1, "{leftover:?}");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn fetch_hash_mismatch_leaves_nothing_behind() {
        let dir = scratch_dir("badhash");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(mock_curl(manifest_file()));
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: Some(&"0".repeat(64)),
            size: None,
            sig: None,
            sig_url: None,
            pubkey: None,
            max_bytes: None,
            curl: "curl",
        };
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");
        assert!(e.contains("Nothing was saved"), "{e}");
        assert!(!out_path.exists());
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 0, "temp file must be removed");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn fetch_size_mismatch_cap_and_bad_signature_clean_up() {
        let sha = manifest_sha();

        // Wrong expected size.
        let dir = scratch_dir("badsize");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(mock_curl(manifest_file()));
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: Some(&sha),
            size: Some(MANIFEST.len() as u64 + 1),
            sig: None,
            sig_url: None,
            pubkey: None,
            max_bytes: None,
            curl: "curl",
        };
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("size mismatch"), "{e}");
        assert!(!out_path.exists());
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 0);
        let _ = fs::remove_dir_all(&dir);

        // Size cap smaller than the file (curl ignored in the mock, post-check must catch it).
        let dir = scratch_dir("cap");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(mock_curl(manifest_file()));
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: Some(&sha),
            size: None,
            sig: None,
            sig_url: None,
            pubkey: None,
            max_bytes: Some(10),
            curl: "curl",
        };
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("too large"), "{e}");
        assert!(!out_path.exists());
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 0);
        let _ = fs::remove_dir_all(&dir);

        // Wrong public key: signature does not match; nothing left behind.
        let dir = scratch_dir("badsig");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(mock_curl(manifest_file()));
        let sig_path = PathBuf::from(FIX).join("os-manifest.json.sig");
        let wrong_key = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElKutHNubycg0ypTns1r165576J7oKqD8DiM6FC7Pja8FtHjRMPtIqA6svyFikfZoER9jCQTLXWbkfAJlZjsIzg==";
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: None,
            size: None,
            sig: Some(&sig_path),
            sig_url: None,
            pubkey: Some(wrong_key),
            max_bytes: None,
            curl: "curl",
        };
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("failed signature verification"), "{e}");
        assert!(!out_path.exists());
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 0);
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn fetch_refuses_existing_target_and_bad_options_without_running_curl() {
        let dir = scratch_dir("guards");
        let out_path = dir.join("out.json");
        fs::write(&out_path, b"keep me").unwrap();
        let calls = Rc::new(Cell::new(0));
        let counter = Rc::clone(&calls);
        let runner = MockRunner::new(move |_| {
            counter.set(counter.get() + 1);
            Ok(out(0, "", ""))
        });
        let sha = manifest_sha();
        fn base<'a>(out: &'a Path, sha: &'a str) -> FetchOptions<'a> {
            FetchOptions {
                url: "https://example.invalid/m.json",
                out,
                sha256: Some(sha),
                size: None,
                sig: None,
                sig_url: None,
                pubkey: None,
                max_bytes: None,
                curl: "curl",
            }
        }
        let opts = base(&out_path, &sha);
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("already exists"), "{e}");
        assert_eq!(fs::read(&out_path).unwrap(), b"keep me");
        assert_eq!(calls.get(), 0);

        let fresh = dir.join("fresh.json");
        // no verification
        let o = FetchOptions { sha256: None, ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("must be verified"));
        // sig without pubkey
        let sig_path = PathBuf::from(FIX).join("os-manifest.json.sig");
        let o = FetchOptions { sha256: None, sig: Some(&sig_path), ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("--pubkey"));
        // pubkey without sig
        let o = FetchOptions { pubkey: Some(PUB_B64), ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("only used with"));
        // both sig forms
        let o = FetchOptions { sig: Some(&sig_path), sig_url: Some("https://example.invalid/s.sig"), pubkey: Some(PUB_B64), sha256: None, ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("either --sig"));
        // bad sha format
        let o = FetchOptions { sha256: Some("XYZ"), ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("invalid --sha256"));
        // plain http to a non-loopback host
        let o = FetchOptions { url: "http://example.invalid/m.json", ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).is_err());
        // zero cap
        let o = FetchOptions { max_bytes: Some(0), ..base(&fresh, &sha) };
        assert!(fetch_verified(&runner, &o).unwrap_err().to_string().contains("size cap"));
        assert_eq!(calls.get(), 0, "no curl call should happen for rejected options");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn curl_failure_reports_detail_and_leaves_no_files() {
        let dir = scratch_dir("curlfail");
        let out_path = dir.join("out.json");
        let runner = MockRunner::new(|spec: &RunSpec| {
            // Simulate curl writing a partial file then failing (--fail after headers).
            fs::write(output_arg(spec), b"partial").unwrap();
            Ok(out(22, "", "curl: (22) The requested URL returned error: 404"))
        });
        let sha = manifest_sha();
        let opts = FetchOptions {
            url: "https://example.invalid/m.json",
            out: &out_path,
            sha256: Some(&sha),
            size: None,
            sig: None,
            sig_url: None,
            pubkey: None,
            max_bytes: None,
            curl: "curl",
        };
        let e = fetch_verified(&runner, &opts).unwrap_err().to_string();
        assert!(e.contains("download failed"), "{e}");
        assert!(e.contains("404"), "{e}");
        assert!(!out_path.exists());
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 0);
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn download_bytes_reads_and_removes_temp() {
        let runner = MockRunner::new(mock_curl(vec![(
            "https://example.invalid/c.json".to_string(),
            b"hello".to_vec(),
        )]));
        let bytes = download_bytes(&runner, "curl", "https://example.invalid/c.json", 100, "catalog").unwrap();
        assert_eq!(bytes, b"hello");
        let temp_path = output_arg(&runner.calls()[0]);
        assert!(!temp_path.exists(), "temp file should be removed after reading");
    }
}
