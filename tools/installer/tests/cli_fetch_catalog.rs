//! CLI integration tests for `orbo-installer fetch` and `orbo-installer catalog`.
//! Local tests need no network; the URL tests run the real `curl` against a
//! tiny loopback HTTP server on 127.0.0.1.

use std::collections::HashMap;
use std::fs;
use std::io::{BufRead, BufReader, Write};
use std::net::TcpListener;
use std::path::{Path, PathBuf};
use std::process::{Command, Output};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::{SystemTime, UNIX_EPOCH};

fn bin() -> Command {
    Command::new(env!("CARGO_BIN_EXE_orbo-installer"))
}

fn fixture(name: &str) -> String {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("tests")
        .join("fixtures")
        .join(name)
        .to_string_lossy()
        .into_owned()
}

fn state_dir() -> PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "orbo-installer-cli-state-{}",
        std::process::id()
    ));
    let _ = fs::create_dir_all(&dir);
    dir
}

fn run(args: &[&str]) -> Output {
    bin()
        .args(args)
        .env("ORBO_INSTALLER_STATE_DIR", state_dir())
        .output()
        .expect("run orbo-installer")
}

fn stdout(o: &Output) -> String {
    String::from_utf8_lossy(&o.stdout).into_owned()
}

fn stderr(o: &Output) -> String {
    String::from_utf8_lossy(&o.stderr).into_owned()
}

fn unique_dir(tag: &str) -> PathBuf {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap()
        .as_nanos();
    let dir = std::env::temp_dir().join(format!(
        "orbo-installer-cli-{tag}-{}-{nanos}",
        std::process::id()
    ));
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).unwrap();
    dir
}

/// Minimal loopback HTTP/1.0 server: serves an in-memory path -> bytes map.
struct TestServer {
    port: u16,
    stop: Arc<AtomicBool>,
    handle: Option<JoinHandle<()>>,
}

impl TestServer {
    fn start(routes: Vec<(&str, Vec<u8>)>) -> TestServer {
        let map: HashMap<String, Vec<u8>> = routes
            .into_iter()
            .map(|(p, b)| (p.to_string(), b))
            .collect();
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind loopback");
        let port = listener.local_addr().unwrap().port();
        listener.set_nonblocking(true).unwrap();
        let stop = Arc::new(AtomicBool::new(false));
        let stop_flag = Arc::clone(&stop);
        let handle = thread::spawn(move || {
            while !stop_flag.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((mut stream, _)) => {
                        let _ = stream.set_nonblocking(false);
                        let mut reader = BufReader::new(stream.try_clone().unwrap());
                        let mut line = String::new();
                        if reader.read_line(&mut line).unwrap_or(0) == 0 {
                            continue;
                        }
                        loop {
                            let mut h = String::new();
                            let n = reader.read_line(&mut h).unwrap_or(0);
                            if n == 0 || h == "\r\n" || h == "\n" {
                                break;
                            }
                        }
                        let path = line
                            .split_whitespace()
                            .nth(1)
                            .unwrap_or("/")
                            .to_string();
                        let response = match map.get(&path) {
                            Some(body) => {
                                let mut r = format!(
                                    "HTTP/1.0 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                                    body.len()
                                )
                                .into_bytes();
                                r.extend_from_slice(body);
                                r
                            }
                            None => b"HTTP/1.0 404 Not Found\r\nContent-Length: 9\r\nConnection: close\r\n\r\nnot found"
                                .to_vec(),
                        };
                        let _ = stream.write_all(&response);
                        let _ = stream.flush();
                    }
                    Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        thread::sleep(std::time::Duration::from_millis(5));
                    }
                    Err(_) => break,
                }
            }
        });
        TestServer {
            port,
            stop,
            handle: Some(handle),
        }
    }

    fn url(&self, path: &str) -> String {
        format!("http://127.0.0.1:{}{}", self.port, path)
    }
}

impl Drop for TestServer {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Relaxed);
        if let Some(h) = self.handle.take() {
            let _ = h.join();
        }
    }
}

fn catalog_routes() -> Vec<(&'static str, Vec<u8>)> {
    vec![
        ("/catalog.json", include_bytes!("fixtures/catalog.json").to_vec()),
        (
            "/catalog.json.sig",
            include_bytes!("fixtures/catalog.json.sig").to_vec(),
        ),
        (
            "/os-manifest.json",
            include_bytes!("fixtures/os-manifest.json").to_vec(),
        ),
        (
            "/os-manifest.json.sig",
            include_bytes!("fixtures/os-manifest.json.sig").to_vec(),
        ),
    ]
}

#[test]
fn catalog_local_list_and_package() {
    let catalog = fixture("catalog.json");
    let sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.der");
    let base = ["catalog", "--catalog", &catalog, "--sig", &sig, "--pubkey", &pubkey];

    let o = run(&base);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(
        out.contains("Catalog signature OK (ECDSA P-256 / SHA-256): 1 app(s), updated 2026-12-29"),
        "{out}"
    );
    assert!(out.contains("- org.orbo.demo — Orbo Demo 1.0"), "{out}");
    assert!(out.contains("APK: https://example.invalid/apks/org.orbo.demo-1.0.apk"), "{out}");

    let mut args = base.to_vec();
    args.extend(["--package", "org.orbo.demo"]);
    let o = run(&args);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("Package: org.orbo.demo"), "{out}");
    assert!(out.contains("Notes: Test fixture only; not a real APK."), "{out}");

    let mut args = base.to_vec();
    args.extend(["--package", "org.orbo.nope"]);
    let o = run(&args);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("not in the catalog"), "{}", stderr(&o));
}

#[test]
fn catalog_rejects_tampered_and_unsigned_input() {
    let dir = unique_dir("tamper");
    let tampered = dir.join("catalog.json");
    let mut bytes = fs::read(fixture("catalog.json")).unwrap();
    bytes[10] ^= 0x01;
    fs::write(&tampered, &bytes).unwrap();
    let o = bin()
        .args([
            "catalog",
            "--catalog",
            tampered.to_str().unwrap(),
            "--sig",
            &fixture("catalog.json.sig"),
            "--pubkey",
            &fixture("test-public.b64"),
        ])
        .output()
        .unwrap();
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));
    assert!(!stdout(&o).contains("Signature OK") && !stdout(&o).contains("signature OK"));

    // Wrong public key.
    let o = run(&[
        "catalog",
        "--catalog",
        &fixture("catalog.json"),
        "--sig",
        &fixture("catalog.json.sig"),
        "--pubkey",
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElKutHNubycg0ypTns1r165576J7oKqD8DiM6FC7Pja8FtHjRMPtIqA6svyFikfZoER9jCQTLXWbkfAJlZjsIzg==",
    ]);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn catalog_from_loopback_url_with_real_curl() {
    let server = TestServer::start(catalog_routes());
    let url = server.url("/catalog.json");
    let o = run(&["catalog", "--url", &url, "--pubkey", &fixture("test-public.pem")]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("Catalog signature OK"), "{out}");
    assert!(out.contains("sequence 1, expires 2099-12-31"), "{out}");
    assert!(out.contains("org.orbo.demo"), "{out}");

    // Replaying the same sequence from the same URL is refused (the state
    // directory remembers the last accepted sequence).
    let o = run(&["catalog", "--url", &url, "--pubkey", &fixture("test-public.pem")]);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("replay rejected"), "{}", stderr(&o));
    assert!(stderr(&o).contains("sequence 1"), "{}", stderr(&o));
    assert!(!stdout(&o).contains("Catalog signature OK"), "{}", stdout(&o));

    // Non-loopback http is refused before curl runs.
    let o = run(&[
        "catalog",
        "--url",
        "http://example.invalid/catalog.json",
        "--pubkey",
        &fixture("test-public.pem"),
        "--curl",
        "definitely-not-a-real-curl-program",
    ]);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("loopback"), "{}", stderr(&o));
    assert!(!stderr(&o).contains("could not run"), "{}", stderr(&o));
}

#[test]
fn fetch_from_loopback_url_with_signature_then_refuses_overwrite() {
    let server = TestServer::start(catalog_routes());
    let dir = unique_dir("fetch");
    let out_path = dir.join("os-manifest.json");
    let url = server.url("/os-manifest.json");
    let sig_url = server.url("/os-manifest.json.sig");
    let pubkey = fixture("test-public.der");
    let o = run(&[
        "fetch",
        &url,
        "--out",
        out_path.to_str().unwrap(),
        "--sig-url",
        &sig_url,
        "--pubkey",
        &pubkey,
    ]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("Downloaded and verified"), "{out}");
    assert!(out.contains("Signature OK (ECDSA P-256 / SHA-256)"), "{out}");
    assert_eq!(fs::read(&out_path).unwrap(), fs::read(fixture("os-manifest.json")).unwrap());
    let names: Vec<_> = fs::read_dir(&dir).unwrap().map(|e| e.unwrap().file_name()).collect();
    assert_eq!(names.len(), 1, "no temp files left: {names:?}");

    // Second fetch must refuse to overwrite and leave the original intact.
    let o = run(&[
        "fetch",
        &url,
        "--out",
        out_path.to_str().unwrap(),
        "--sig-url",
        &sig_url,
        "--pubkey",
        &pubkey,
    ]);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("already exists"), "{}", stderr(&o));
    assert_eq!(fs::read(&out_path).unwrap(), fs::read(fixture("os-manifest.json")).unwrap());
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn fetch_verifies_hash_with_real_curl_and_cleans_up_failures() {
    use sha2::{Digest, Sha256};
    let server = TestServer::start(catalog_routes());
    let dir = unique_dir("fetchhash");
    let url = server.url("/os-manifest.json");
    let raw = fs::read(fixture("os-manifest.json")).unwrap();
    let mut h = Sha256::new();
    h.update(&raw);
    let good = hex::encode(h.finalize());

    // Wrong hash: fails and leaves nothing behind.
    let bad_out = dir.join("bad.json");
    let o = run(&[
        "fetch",
        &url,
        "--out",
        bad_out.to_str().unwrap(),
        "--sha256",
        &"0".repeat(64),
    ]);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("SHA-256 mismatch"), "{err}");
    assert!(err.contains("Nothing was saved"), "{err}");
    assert_eq!(fs::read_dir(&dir).unwrap().count(), 0, "no output or temp files");

    // 404 from the server: clear failure, nothing saved.
    let missing_out = dir.join("missing.json");
    let missing_url = server.url("/missing.json");
    let o = run(&[
        "fetch",
        &missing_url,
        "--out",
        missing_out.to_str().unwrap(),
        "--sha256",
        &good,
    ]);
    assert_eq!(o.status.code(), Some(1));
    let err = stderr(&o);
    assert!(err.contains("download failed"), "{err}");
    assert!(err.contains("404"), "{err}");
    assert_eq!(fs::read_dir(&dir).unwrap().count(), 0);

    // Correct hash, no signature, exact size.
    let ok_out = dir.join("ok.json");
    let o = run(&[
        "fetch",
        &url,
        "--out",
        ok_out.to_str().unwrap(),
        "--sha256",
        &good,
        "--size",
        &raw.len().to_string(),
    ]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains(&format!("SHA-256 OK  {good}")), "{out}");
    assert!(!out.contains("Signature OK"), "{out}");
    assert_eq!(fs::read(&ok_out).unwrap(), raw);

    // --max-bytes smaller than the file: curl refuses via --max-filesize.
    let small_out = dir.join("small.json");
    let o = run(&[
        "fetch",
        &url,
        "--out",
        small_out.to_str().unwrap(),
        "--sha256",
        &good,
        "--max-bytes",
        "10",
    ]);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("download failed"), "{}", stderr(&o));
    assert!(!small_out.exists());
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn fetch_usage_errors_exit_2() {
    let o = run(&["fetch"]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("exactly one URL"), "{}", stderr(&o));
    let o = run(&["fetch", "https://example.invalid/x"]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("--out"), "{}", stderr(&o));
    let o = run(&["catalog"]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("--catalog"), "{}", stderr(&o));
}

#[test]
fn fixture_paths_exist() {
    assert!(Path::new(&fixture("catalog.json")).is_file());
    assert!(Path::new(&fixture("os-manifest.json.sig")).is_file());
}
