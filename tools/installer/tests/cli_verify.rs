//! CLI integration tests for `orbo-installer verify` (no device, no network).

use std::path::PathBuf;
use std::process::{Command, Output};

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

fn run(args: &[&str]) -> Output {
    let mut cmd = bin();
    cmd.args(args);
    cmd.output().expect("run orbo-installer")
}

fn stdout(o: &Output) -> String {
    String::from_utf8_lossy(&o.stdout).into_owned()
}

fn stderr(o: &Output) -> String {
    String::from_utf8_lossy(&o.stderr).into_owned()
}

#[test]
fn verify_signed_manifest_and_image() {
    let manifest = fixture("os-manifest.json");
    let sig = fixture("os-manifest.json.sig");
    let pubkey = fixture("test-public.der");
    let image = fixture("dummy-system.img");
    let o = run(&[
        "verify", "--manifest", &manifest, "--sig", &sig, "--pubkey", &pubkey, "--image", &image,
    ]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("Manifest signature OK (ECDSA P-256 / SHA-256)"), "{out}");
    assert!(out.contains("Name: Orbo OS test image"), "{out}");
    assert!(out.contains("Products: orbo_test"), "{out}");
    assert!(out.contains("Image OK:"), "{out}");

    // The base64 public key string and PEM text work from the command line too.
    for key in [
        include_str!("fixtures/test-public.b64").trim().to_string(),
        include_str!("fixtures/test-public.pem").to_string(),
    ] {
        let o = run(&["verify", "--manifest", &manifest, "--sig", &sig, "--pubkey", &key]);
        assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    }
}

#[test]
fn verify_file_with_hash_and_signature() {
    let manifest = fixture("os-manifest.json");
    let sig = fixture("os-manifest.json.sig");
    let pubkey = fixture("test-public.b64");
    let raw = std::fs::read(&manifest).unwrap();
    let hash = {
        // Small local SHA-256 so the test does not depend on the library internals.
        use sha2::{Digest, Sha256};
        let mut h = Sha256::new();
        h.update(&raw);
        hex::encode(h.finalize())
    };
    let o = run(&[
        "verify", "--file", &manifest, "--sha256", &hash, "--size", &raw.len().to_string(),
        "--sig", &sig, "--pubkey", &pubkey,
    ]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains(&format!("SHA-256 OK  {hash}  ({} bytes)", raw.len())), "{out}");
    assert!(out.contains("Signature OK (ECDSA P-256 / SHA-256)"), "{out}");
}

#[test]
fn verify_rejects_hash_mismatch_and_wrong_signature() {
    let manifest = fixture("os-manifest.json");
    let o = run(&["verify", "--file", &manifest, "--sha256", &"0".repeat(64)]);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("SHA-256 mismatch"), "{}", stderr(&o));

    // A signature made over a different file must fail for the manifest.
    let other_sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.der");
    let o = run(&["verify", "--manifest", &manifest, "--sig", &other_sig, "--pubkey", &pubkey]);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));
}

#[test]
fn verify_usage_errors_exit_2() {
    let o = run(&["verify"]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("verify needs"), "{}", stderr(&o));

    let o = run(&["nonsense"]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("unknown command"), "{}", stderr(&o));

    let manifest = fixture("os-manifest.json");
    let o = run(&["verify", "--manifest", &manifest]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("--manifest needs --sig"), "{}", stderr(&o));
}

#[test]
fn help_and_version_exit_0() {
    let o = run(&["--help"]);
    assert_eq!(o.status.code(), Some(0));
    assert!(stdout(&o).contains("orbo-installer"));
    assert!(stdout(&o).contains("verify"));
    let o = run(&["--version"]);
    assert_eq!(o.status.code(), Some(0));
    assert!(stdout(&o).starts_with("orbo-installer "));
}
