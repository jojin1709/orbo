//! CLI integration tests for `orbo-installer flash` using a fake `fastboot`
//! `.cmd` script on Windows. No real device is put into fastboot mode and no
//! real flashing is performed here; these tests pin down the safety gates and
//! the exact commands the installer would run.

use std::fs;
use std::path::PathBuf;
use std::process::{Command, Output, Stdio};
use std::io::Write;
use std::sync::atomic::{AtomicU32, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

fn fixture(name: &str) -> String {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("tests")
        .join("fixtures")
        .join(name)
        .to_string_lossy()
        .into_owned()
}

fn unique_dir(tag: &str) -> PathBuf {
    static SEQ: AtomicU32 = AtomicU32::new(0);
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
    let dir = std::env::temp_dir().join(format!(
        "orbo-installer-cli-flash-{tag}-{}-{}-{nanos}",
        std::process::id(),
        SEQ.fetch_add(1, Ordering::Relaxed)
    ));
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn stdout(o: &Output) -> String {
    String::from_utf8_lossy(&o.stdout).into_owned()
}

fn stderr(o: &Output) -> String {
    String::from_utf8_lossy(&o.stderr).into_owned()
}

#[cfg(windows)]
mod fake {
    use super::*;

    pub const FASTBOOT_SCRIPT: &str = "@echo off\r\n\
if not \"%FAKE_FB_LOG%\"==\"\" echo %*>>\"%FAKE_FB_LOG%\"\r\n\
if \"%1\"==\"devices\" goto devices\r\n\
if \"%1\"==\"-s\" goto withserial\r\n\
echo unexpected fastboot args: %* 1>&2\r\n\
exit /b 1\r\n\
:devices\r\n\
if \"%FAKE_FB_DEVICES%\"==\"none\" exit /b 0\r\n\
if \"%FAKE_FB_DEVICES%\"==\"two\" (\r\n\
  echo FB1\tfastboot\r\n\
  echo FB2\tfastboot\r\n\
  exit /b 0\r\n\
)\r\n\
echo FB1\tfastboot\r\n\
exit /b 0\r\n\
:withserial\r\n\
if \"%3\"==\"getvar\" goto getvar\r\n\
if \"%3\"==\"flash\" goto flash\r\n\
if \"%3\"==\"reboot\" goto reboot\r\n\
echo unexpected fastboot args: %* 1>&2\r\n\
exit /b 1\r\n\
:getvar\r\n\
if \"%4\"==\"product\" (\r\n\
  echo product: %FAKE_FB_PRODUCT% 1>&2\r\n\
  exit /b 0\r\n\
)\r\n\
if \"%4\"==\"unlocked\" (\r\n\
  echo unlocked: %FAKE_FB_UNLOCKED% 1>&2\r\n\
  exit /b 0\r\n\
)\r\n\
if \"%4\"==\"is-userspace\" (\r\n\
  if \"%FAKE_FB_USERSPACE%\"==\"missing\" exit /b 1\r\n\
  echo is-userspace: %FAKE_FB_USERSPACE% 1>&2\r\n\
  exit /b 0\r\n\
)\r\n\
if \"%4\"==\"current-slot\" (\r\n\
  echo current-slot: a 1>&2\r\n\
  exit /b 0\r\n\
)\r\n\
exit /b 1\r\n\
:flash\r\n\
if \"%FAKE_FB_FLASH%\"==\"fail\" goto flashfail\r\n\
if \"%FAKE_FB_FLASH%\"==\"no_okay\" goto flashnookay\r\n\
echo Sending 'system' (4096 KB) OKAY [ 0.001s]\r\n\
echo Writing 'system' OKAY [ 0.002s]\r\n\
echo Finished. Total time: 0.003s\r\n\
exit /b 0\r\n\
:flashfail\r\n\
echo fastboot: error: Failed to write 'system': Locked device 1>&2\r\n\
exit /b 1\r\n\
:flashnookay\r\n\
echo Sending 'system' (4096 KB) OKAY [ 0.001s]\r\n\
exit /b 0\r\n\
:reboot\r\n\
if \"%FAKE_FB_REBOOT%\"==\"fail\" (\r\n\
  echo fastboot: error: reboot failed 1>&2\r\n\
  exit /b 1\r\n\
)\r\n\
echo Rebooting OKAY [ 0.001s]\r\n\
exit /b 0\r\n";

    pub fn write_fastboot(dir: &PathBuf) -> String {
        let path = dir.join("fake-fastboot.cmd");
        fs::write(&path, FASTBOOT_SCRIPT).unwrap();
        path.to_string_lossy().into_owned()
    }

    pub fn cli(args: &[String], envs: &[(&str, &str)], stdin: Option<&str>) -> Output {
        let mut cmd = Command::new(env!("CARGO_BIN_EXE_orbo-installer"));
        cmd.args(args);
        for key in ["ORBO_FASTBOOT", "ORBO_ADB", "ORBO_CURL", "ANDROID_HOME", "ANDROID_SDK_ROOT"] {
            cmd.env_remove(key);
        }
        cmd.env("FAKE_FB_DEVICES", "");
        for (k, v) in envs {
            cmd.env(k, v);
        }
        cmd.stdin(if stdin.is_some() { Stdio::piped() } else { Stdio::null() });
        cmd.stdout(Stdio::piped()).stderr(Stdio::piped());
        let mut child = cmd.spawn().expect("spawn orbo-installer");
        if let Some(text) = stdin {
            child.stdin.take().unwrap().write_all(text.as_bytes()).unwrap();
        }
        child.wait_with_output().expect("wait for orbo-installer")
    }

    pub fn log_lines(path: &PathBuf) -> Vec<String> {
        fs::read_to_string(path)
            .unwrap_or_default()
            .lines()
            .map(|l| l.trim().to_string())
            .filter(|l| !l.is_empty())
            .collect()
    }
}

#[cfg(windows)]
fn manifest_args(fastboot: &str, image: &str) -> Vec<String> {
    vec![
        "flash".into(),
        "--image".into(),
        image.into(),
        "--manifest".into(),
        fixture("os-manifest.json"),
        "--sig".into(),
        fixture("os-manifest.json.sig"),
        "--pubkey".into(),
        fixture("test-public.der"),
        "--fastboot".into(),
        fastboot.into(),
    ]
}

#[cfg(windows)]
#[test]
fn flash_manifest_full_flow_with_typed_confirmation() {
    use fake::*;
    let dir = unique_dir("typed");
    let fastboot = write_fastboot(&dir);
    let log = dir.join("fastboot.log");
    let image = fixture("dummy-system.img");
    let args = manifest_args(&fastboot, &image);
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, Some("FLASH\n"));
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let out = stdout(&o);
    assert!(out.contains("Manifest signature OK (ECDSA P-256 / SHA-256)"), "{out}");
    assert!(out.contains("Name: Orbo OS test image"), "{out}");
    assert!(out.contains("Image OK:") && out.contains("matches the signed manifest"), "{out}");
    assert!(out.contains("WARNING: flashing REPLACES the system partition"), "{out}");
    assert!(out.contains("Release:  Orbo OS test image 0.1"), "{out}");
    assert!(out.contains(&format!("1. {fastboot} -s FB1 flash system {image}")), "{out}");
    assert!(out.contains("Type FLASH (in capitals) and press Enter"), "{out}");
    assert!(out.contains("  Writing 'system' OKAY"), "{out}");
    assert!(out.contains("Flashing finished successfully: the system image was written to FB1 (product orbo_test)."), "{out}");
    assert!(out.contains("The device was not rebooted (no --reboot given)."), "{out}");
    assert!(!out.contains("Device rebooted."), "{out}");

    // Exact fastboot call sequence: read-only checks, one flash, no reboot.
    let lines = log_lines(&log);
    assert_eq!(
        lines,
        vec![
            "devices".to_string(),
            "-s FB1 getvar product".to_string(),
            "-s FB1 getvar unlocked".to_string(),
            "-s FB1 getvar is-userspace".to_string(),
            "-s FB1 getvar current-slot".to_string(),
            format!("-s FB1 flash system {image}"),
        ]
    );
    // Nothing destructive beyond the single `flash system`, and no unlock/wipe.
    assert_eq!(lines.iter().filter(|l| l.contains("flash system")).count(), 1);
    assert!(lines.iter().all(|l| !l.contains("erase") && !l.contains("wipe") && !l.contains("flashing") && !l.contains("oem") && !l.contains("set_active")));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_cancelled_without_exact_flash_word_never_writes() {
    use fake::*;
    let dir = unique_dir("cancel");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");
    let envs = [
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    for input in [Some("no\n"), Some("flash\n"), Some("FLASH please\n"), Some(""), None] {
        let log = dir.join("fastboot.log");
        let mut envs = envs.to_vec();
        envs.push(("FAKE_FB_LOG", log.to_str().unwrap()));
        let args = manifest_args(&fastboot, &image);
        let o = cli(&args, &envs, input);
        assert_eq!(o.status.code(), Some(1), "input {input:?}: stdout {}", stdout(&o));
        assert!(stderr(&o).contains("Cancelled — nothing was flashed"), "input {input:?}: {}", stderr(&o));
        assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));
        for line in log_lines(&log) {
            assert!(!line.contains("flash system"), "no flash may run after cancel ({input:?}): {line}");
            assert!(!line.contains("reboot"), "no reboot may run after cancel ({input:?}): {line}");
        }
        let _ = fs::remove_file(&log);
    }
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_yes_skips_confirmation_and_reboot_runs_after_success() {
    use fake::*;
    let dir = unique_dir("yes");
    let fastboot = write_fastboot(&dir);
    let log = dir.join("fastboot.log");
    let image = fixture("dummy-system.img");
    let mut args = manifest_args(&fastboot, &image);
    args.extend(["--yes".to_string(), "--reboot".to_string()]);
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None); // no stdin: --yes must not wait for input
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let out = stdout(&o);
    assert!(out.contains("Confirmation skipped because --yes was given."), "{out}");
    assert!(out.contains(&format!("2. {fastboot} -s FB1 reboot")), "{out}");
    assert!(out.contains("Flashing finished successfully"), "{out}");
    assert!(out.contains("Device rebooted."), "{out}");
    let lines = log_lines(&log);
    assert_eq!(
        lines,
        vec![
            "devices".to_string(),
            "-s FB1 getvar product".to_string(),
            "-s FB1 getvar unlocked".to_string(),
            "-s FB1 getvar is-userspace".to_string(),
            "-s FB1 getvar current-slot".to_string(),
            format!("-s FB1 flash system {image}"),
            "-s FB1 reboot".to_string(),
        ]
    );
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_refuses_locked_bootloader_even_with_yes() {
    use fake::*;
    let dir = unique_dir("locked");
    let fastboot = write_fastboot(&dir);
    let log = dir.join("fastboot.log");
    let mut args = manifest_args(&fastboot, &fixture("dummy-system.img"));
    args.push("--yes".to_string());
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "no"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("bootloader is not unlocked (unlocked: no)"), "{err}");
    assert!(err.contains("Refusing to flash"), "{err}");
    assert!(err.contains("never unlocks"), "{err}");
    assert!(err.contains("unlocked: no") || err.contains("unlocked: no"), "{err}");
    assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));
    let lines = log_lines(&log);
    assert_eq!(lines, vec!["devices".to_string(), "-s FB1 getvar product".to_string(), "-s FB1 getvar unlocked".to_string()]);
    assert!(lines.iter().all(|l| !l.contains("flash") && !l.contains("oem") && !l.contains("flashing") && !l.contains("reboot")));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_refuses_product_mismatch_and_generic_manifest_warns_but_proceeds() {
    use fake::*;
    let dir = unique_dir("product");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");

    // Manifest lists ["orbo_test"], device reports "pixel_like" -> refused.
    let log = dir.join("refused.log");
    let mut args = manifest_args(&fastboot, &image);
    args.push("--yes".to_string());
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "pixel_like"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("only for product(s) orbo_test"), "{err}");
    assert!(err.contains("`pixel_like`"), "{err}");
    assert!(err.contains("Refusing to flash"), "{err}");
    let lines = log_lines(&log);
    assert_eq!(lines, vec!["devices".to_string(), "-s FB1 getvar product".to_string()]);
    let _ = fs::remove_file(&log);

    // Generic manifest (products: []) without --product -> refused.
    let generic_args = |extra: &[&str]| -> Vec<String> {
        let mut a: Vec<String> = [
            "flash",
            "--image",
            &image,
            "--manifest",
            &fixture("os-manifest-generic.json"),
            "--sig",
            &fixture("os-manifest-generic.json.sig"),
            "--pubkey",
            &fixture("test-public.der"),
            "--fastboot",
            &fastboot,
            "--yes",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect();
        a.extend(extra.iter().map(|s| s.to_string()));
        a
    };
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "pixel_like"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "no"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&generic_args(&[]), &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("generic (products: [])"), "{err}");
    assert!(err.contains("--product pixel_like"), "{err}");
    assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));

    // --product for a different device -> refused before flashing.
    let o = cli(&generic_args(&["--product", "other_model"]), &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("restricted to product `other_model`"), "{}", stderr(&o));

    // --product matching the connected device -> proceeds, scoped to it.
    let o = cli(&generic_args(&["--product", "pixel_like"]), &envs, None);
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let out = stdout(&o);
    assert!(out.contains("Products: pixel_like"), "{out}");
    assert!(out.contains("is-userspace: no"), "{out}");
    assert!(out.contains("adb reboot fastboot"), "{out}");
    assert!(out.contains("fastboot -w"), "{out}");
    assert!(out.contains("vbmeta"), "{out}");
    assert!(out.contains("stock firmware"), "{out}");
    assert!(out.contains("developer/testing builds"), "{out}");
    assert!(out.contains("Flashing finished successfully"), "{out}");
    assert!(log_lines(&log).iter().any(|l| l.contains(&format!("-s FB1 flash system {image}"))));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_explicit_sha256_mode_with_product_restriction() {
    use fake::*;
    let dir = unique_dir("sha");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");
    let bytes = fs::read(&image).unwrap();
    let sha = {
        use sha2::{Digest, Sha256};
        let mut h = Sha256::new();
        h.update(&bytes);
        hex::encode(h.finalize())
    };
    let log = dir.join("ok.log");
    let mut args: Vec<String> = [
        "flash", "--image", &image, "--sha256", &sha, "--size", "4096", "--product", "orbo_test",
        "--fastboot", &fastboot, "--yes",
    ]
    .iter()
    .map(|s| s.to_string())
    .collect();
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let out = stdout(&o);
    assert!(out.contains("Image OK:") && out.contains("matches --sha256"), "{out}");
    assert!(out.contains("Release:  no signed manifest (image verified by SHA-256 only)"), "{out}");
    assert!(out.contains("NOTICE: no signed manifest was checked."), "{out}");
    assert!(out.contains("Products: orbo_test"), "{out}");
    assert!(out.contains("Flashing finished successfully"), "{out}");
    let _ = fs::remove_file(&log);

    // --product mismatch refuses before flashing.
    assert_eq!(args[7], "--product");
    assert_eq!(args[8], "orbo_test");
    args[8] = "some_other_product".to_string();
    let envs2 = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs2, None);
    assert_eq!(o.status.code(), Some(1));
    let err = stderr(&o);
    assert!(err.contains("restricted to product `some_other_product`"), "{err}");
    assert!(err.contains("reports product `orbo_test`"), "{err}");
    assert!(log_lines(&log).iter().all(|l| !l.contains("flash system")));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_tampered_image_or_wrong_size_is_refused_before_device_access() {
    use fake::*;
    let dir = unique_dir("tamper");
    let fastboot = write_fastboot(&dir);
    let log = dir.join("fastboot.log");
    let tampered = dir.join("dummy-system.img");
    let mut bytes = fs::read(fixture("dummy-system.img")).unwrap();
    bytes[100] ^= 0x01;
    fs::write(&tampered, &bytes).unwrap();

    // Wrong content with the signed manifest: hash mismatch, fastboot never runs.
    let opts = manifest_args(&fastboot, tampered.to_str().unwrap());
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&opts, &envs, Some("FLASH\n"));
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("SHA-256 mismatch"), "{}", stderr(&o));
    assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));
    assert!(log_lines(&log).is_empty(), "no fastboot call may happen for a tampered image: {:?}", log_lines(&log));

    // Right content but wrong size: rejected before touching the device.
    let o = cli(
        &[
            "flash".into(), "--image".into(), fixture("dummy-system.img"),
            "--sha256".into(), "b7334dd1ec16d37dea26d574d23f09da6a898c9786b79d13fcf67a8133f76d2a".into(),
            "--size".into(), "4095".into(), "--fastboot".into(), fastboot.clone(), "--yes".into(),
        ],
        &envs,
        None,
    );
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("size mismatch"), "{}", stderr(&o));
    assert!(log_lines(&log).is_empty());

    // Wrong --sha256 with right size: rejected.
    let o = cli(
        &[
            "flash".into(), "--image".into(), fixture("dummy-system.img"),
            "--sha256".into(), "0".repeat(64), "--fastboot".into(), fastboot.clone(), "--yes".into(),
        ],
        &envs,
        None,
    );
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("SHA-256 mismatch"), "{}", stderr(&o));
    assert!(log_lines(&log).is_empty());
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_fastboot_failures_are_never_reported_as_success() {
    use fake::*;
    let dir = unique_dir("fail");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");

    // fastboot flash fails -> error, no success line, no reboot attempt even with --reboot.
    let log = dir.join("fail.log");
    let mut args = manifest_args(&fastboot, &image);
    args.extend(["--yes".to_string(), "--reboot".to_string()]);
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "fail"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("fastboot flash system failed"), "{err}");
    assert!(err.contains("Locked device"), "{err}");
    assert!(err.contains("did NOT complete"), "{err}");
    assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));
    assert!(!stdout(&o).contains("Device rebooted."), "{}", stdout(&o));
    let lines = log_lines(&log);
    assert!(lines.iter().any(|l| l.contains("flash system")), "{lines:?}");
    assert!(lines.iter().all(|l| !l.contains("reboot")), "reboot must not run after failed flash: {lines:?}");
    let _ = fs::remove_file(&log);

    // Exit 0 without a Writing...OKAY line is not accepted as success.
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "no_okay"),
    ];
    let mut args = manifest_args(&fastboot, &image);
    args.push("--yes".to_string());
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("fastboot flash system failed"), "{err}");
    assert!(err.contains("did not confirm writing system"), "{err}");
    assert!(!stdout(&o).contains("Flashing finished successfully"), "{}", stdout(&o));
    let _ = fs::remove_file(&log);

    // Flash succeeds but reboot fails: honest message, non-zero exit.
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
        ("FAKE_FB_REBOOT", "fail"),
    ];
    let mut args = manifest_args(&fastboot, &image);
    args.extend(["--yes".to_string(), "--reboot".to_string()]);
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("system image was written"), "{err}");
    assert!(err.contains("reboot") && err.contains("failed"), "{err}");
    assert!(!stdout(&o).contains("Device rebooted."), "{}", stdout(&o));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_device_selection_and_missing_userspace_var() {
    use fake::*;
    let dir = unique_dir("select");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");

    // Two fastboot devices: refuse, list serials, no getvar/flash at all.
    let log = dir.join("two.log");
    let mut args = manifest_args(&fastboot, &image);
    args.push("--yes".to_string());
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_DEVICES", "two"),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1));
    let err = stderr(&o);
    assert!(err.contains("several fastboot devices are ready (FB1, FB2)"), "{err}");
    assert!(err.contains("--serial"), "{err}");
    assert_eq!(log_lines(&log), vec!["devices".to_string()]);
    let _ = fs::remove_file(&log);

    // Same with --serial FB2: picks FB2.
    args.extend(["--serial".to_string(), "FB2".to_string()]);
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let lines = log_lines(&log);
    assert!(lines.iter().all(|l| l == "devices" || l.starts_with("-s FB2 ")), "{lines:?}");
    assert!(lines.contains(&format!("-s FB2 flash system {image}")), "{lines:?}");
    assert!(!stdout(&o).contains("NOTICE"), "no userspace notice when is-userspace: yes: {}", stdout(&o));
    let _ = fs::remove_file(&log);

    // No devices: clear hint about adb reboot bootloader.
    let mut args = manifest_args(&fastboot, &image);
    args.push("--yes".to_string());
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_DEVICES", "none"),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "yes"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("no fastboot device found"), "{}", stderr(&o));
    assert!(stderr(&o).contains("adb reboot bootloader"), "{}", stderr(&o));
    let _ = fs::remove_file(&log);

    // is-userspace not reported: fine, mode is shown as unknown.
    let envs = [
        ("FAKE_FB_LOG", log.to_str().unwrap()),
        ("FAKE_FB_PRODUCT", "orbo_test"),
        ("FAKE_FB_UNLOCKED", "yes"),
        ("FAKE_FB_USERSPACE", "missing"),
        ("FAKE_FB_FLASH", "ok"),
    ];
    let o = cli(&args, &envs, None);
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    assert!(stdout(&o).contains("mode: fastboot (mode not reported)"), "{}", stdout(&o));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn flash_usage_errors_exit_2() {
    use fake::*;
    let dir = unique_dir("usage");
    let fastboot = write_fastboot(&dir);
    let image = fixture("dummy-system.img");
    let manifest = fixture("os-manifest.json");
    let sig = fixture("os-manifest.json.sig");
    let pubkey = fixture("test-public.der");
    let s = |v: &[&str]| v.iter().map(|x| x.to_string()).collect::<Vec<String>>();

    for (label, args, expected) in [
        ("missing image", s(&["flash", "--fastboot", &fastboot]), "needs --image"),
        ("no verification source", s(&["flash", "--image", &image, "--fastboot", &fastboot]), "needs --manifest"),
        ("manifest without sig", s(&["flash", "--image", &image, "--manifest", &manifest, "--pubkey", &pubkey, "--fastboot", &fastboot]), "--sig"),
        ("manifest plus sha256", s(&["flash", "--image", &image, "--manifest", &manifest, "--sig", &sig, "--pubkey", &pubkey, "--sha256", &"0".repeat(64), "--fastboot", &fastboot]), "cannot be combined with --manifest"),
        ("sig without manifest", s(&["flash", "--image", &image, "--sha256", &"0".repeat(64), "--sig", &sig, "--fastboot", &fastboot]), "only used together with --manifest"),
        ("pubkey without manifest", s(&["flash", "--image", &image, "--sha256", &"0".repeat(64), "--pubkey", &pubkey, "--fastboot", &fastboot]), "only used together with --manifest"),
        ("bad --size", s(&["flash", "--image", &image, "--sha256", &"0".repeat(64), "--size", "lots", "--fastboot", &fastboot]), "--size must be a whole number"),
        ("extra positional", s(&["flash", "--image", &image, "--sha256", &"0".repeat(64), "--fastboot", &fastboot, "oops"]), "unexpected argument"),
    ] {
        let o = cli(&args, &[], None);
        assert_eq!(o.status.code(), Some(2), "{label}: stdout {} stderr {}", stdout(&o), stderr(&o));
        assert!(stderr(&o).contains(expected), "{label}: {}", stderr(&o));
        assert!(stderr(&o).contains("--help"), "{label}: {}", stderr(&o));
    }

    // Without --pubkey the pinned release key is used: the fixture signed by
    // the throwaway test key is rejected, never trusted.
    let o = cli(
        &s(&["flash", "--image", &image, "--manifest", &manifest, "--sig", &sig, "--fastboot", &fastboot]),
        &[],
        None,
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));
    let _ = fs::remove_dir_all(&dir);
}
