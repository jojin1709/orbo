//! CLI integration tests for `orbo-installer devices` and `sideload`, using
//! fake `adb`/`fastboot` `.cmd` scripts on Windows (no real device touched).

use std::fs;
use std::path::PathBuf;
use std::process::{Command, Output};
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
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap()
        .as_nanos();
    let dir = std::env::temp_dir().join(format!(
        "orbo-installer-cli-{tag}-{}-{}-{nanos}",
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
mod fake_tools {
    use super::*;

    pub const ADB_SCRIPT: &str = "@echo off\r\n\
if not \"%FAKE_ADB_LOG%\"==\"\" echo %*>>\"%FAKE_ADB_LOG%\"\r\n\
if \"%1\"==\"devices\" goto devices\r\n\
if \"%1\"==\"-s\" goto devs\r\n\
echo unexpected adb args: %* 1>&2\r\n\
exit /b 1\r\n\
:devices\r\n\
if \"%2\"==\"-l\" goto longlist\r\n\
echo List of devices attached\r\n\
if \"%FAKE_ADB_MODE%\"==\"two\" (\r\n\
  echo FAKE123\tdevice\r\n\
  echo FAKE999\tdevice\r\n\
  exit /b 0\r\n\
)\r\n\
if \"%FAKE_ADB_MODE%\"==\"none\" exit /b 0\r\n\
if \"%FAKE_ADB_MODE%\"==\"unauth\" (\r\n\
  echo OTHER456\tunauthorized\r\n\
  exit /b 0\r\n\
)\r\n\
echo FAKE123\tdevice\r\n\
echo OTHER456\tunauthorized\r\n\
exit /b 0\r\n\
:longlist\r\n\
echo List of devices attached\r\n\
echo FAKE123          device product:orbo_test model:Fake_Phone device:orbo_test transport_id:1\r\n\
echo FAKE999          device product:orbo_test model:Fake_Two device:orbo_test transport_id:2\r\n\
exit /b 0\r\n\
:devs\r\n\
if \"%3\"==\"install\" goto install\r\n\
echo unexpected adb devs args: %* 1>&2\r\n\
exit /b 1\r\n\
:install\r\n\
if \"%FAKE_ADB_MODE%\"==\"failinstall\" (\r\n\
  echo Performing Streamed Install\r\n\
  echo Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match] 1>&2\r\n\
  exit /b 1\r\n\
)\r\n\
echo Performing Streamed Install\r\n\
echo Success\r\n\
exit /b 0\r\n";

    pub const FASTBOOT_SCRIPT: &str = "@echo off\r\n\
if not \"%FAKE_FASTBOOT_LOG%\"==\"\" echo %*>>\"%FAKE_FASTBOOT_LOG%\"\r\n\
if \"%1\"==\"devices\" goto devices\r\n\
echo unexpected fastboot args: %* 1>&2\r\n\
exit /b 1\r\n\
:devices\r\n\
if \"%FAKE_FASTBOOT_MODE%\"==\"one\" (\r\n\
  echo FB777\tfastboot\r\n\
  exit /b 0\r\n\
)\r\n\
if \"%FAKE_FASTBOOT_MODE%\"==\"fail\" (\r\n\
  echo fastboot: error: something broke 1>&2\r\n\
  exit /b 1\r\n\
)\r\n\
exit /b 0\r\n";

    pub fn write_scripts(dir: &PathBuf) -> (String, String) {
        let adb = dir.join("fake-adb.cmd");
        let fastboot = dir.join("fake-fastboot.cmd");
        fs::write(&adb, ADB_SCRIPT).unwrap();
        fs::write(&fastboot, FASTBOOT_SCRIPT).unwrap();
        (
            adb.to_string_lossy().into_owned(),
            fastboot.to_string_lossy().into_owned(),
        )
    }

    pub fn cli(args: &[&str], envs: &[(&str, &str)]) -> Output {
        let mut cmd = Command::new(env!("CARGO_BIN_EXE_orbo-installer"));
        cmd.args(args);
        cmd.env_remove("ORBO_ADB");
        cmd.env_remove("ORBO_FASTBOOT");
        cmd.env_remove("ORBO_CURL");
        for (k, v) in envs {
            cmd.env(k, v);
        }
        cmd.output().expect("run orbo-installer")
    }

    pub fn log_text(path: &PathBuf) -> String {
        fs::read_to_string(path).unwrap_or_default()
    }
}

#[cfg(windows)]
#[test]
fn devices_lists_fake_adb_and_fastboot_with_hints() {
    use fake_tools::*;
    let dir = unique_dir("devices");
    let (adb, fastboot) = write_scripts(&dir);

    let o = cli(&["devices", "--adb", &adb, "--fastboot", &fastboot], &[]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains(&format!("ADB ({adb}):")), "{out}");
    assert!(out.contains("FAKE123 (Fake Phone)  [device]"), "{out}");
    assert!(out.contains("ready — can receive app installs"), "{out}");
    assert!(out.contains("OTHER456  [unauthorized]"), "{out}");
    assert!(out.contains("Allow USB debugging"), "{out}");
    assert!(out.contains(&format!("Fastboot ({fastboot}):")), "{out}");
    assert!(out.contains("No fastboot devices found."), "{out}");
    assert!(out.contains("adb reboot fastboot"), "{out}");

    // One fastboot device ready.
    let o = cli(&["devices", "--adb", &adb, "--fastboot", &fastboot], &[("FAKE_FASTBOOT_MODE", "one")]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("FB777  [fastboot]"), "{out}");
    assert!(out.contains("ready — in fastboot/fastbootd mode"), "{out}");
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn devices_handles_missing_and_failing_tools() {
    use fake_tools::*;
    let dir = unique_dir("devfail");
    let (adb, fastboot) = write_scripts(&dir);
    let missing = dir.join("does-not-exist.exe").to_string_lossy().into_owned();

    // One tool works, the other is missing: still exit 0 with a clear note.
    let o = cli(&["devices", "--adb", &adb, "--fastboot", &missing], &[]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("FAKE123 (Fake Phone)"), "{out}");
    assert!(out.contains("fastboot could not be run"), "{out}");

    // fastboot runs but fails: its error is shown.
    let o = cli(&["devices", "--adb", &adb, "--fastboot", &fastboot], &[("FAKE_FASTBOOT_MODE", "fail")]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}", stderr(&o));
    let out = stdout(&o);
    assert!(out.contains("`") && out.contains("devices` failed"), "{out}");
    assert!(out.contains("something broke"), "{out}");

    // Neither tool can be run: exit 1.
    let o = cli(&["devices", "--adb", &missing, "--fastboot", &missing], &[]);
    assert_eq!(o.status.code(), Some(1));
    let out = stdout(&o);
    assert!(out.contains("adb could not be run"), "{out}");
    assert!(out.contains("fastboot could not be run"), "{out}");
    assert!(stderr(&o).contains("neither adb nor fastboot could be run"), "{}", stderr(&o));

    let o = cli(&["devices", "extra-arg"], &[]);
    assert_eq!(o.status.code(), Some(2));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn sideload_local_apk_verifies_then_installs_via_fake_adb() {
    use fake_tools::*;
    let dir = unique_dir("sideloadok");
    let (adb, _fastboot) = write_scripts(&dir);
    let log = dir.join("adb.log");
    let catalog = fixture("catalog.json");
    let sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.der");
    let apk = dir.join("my apk.apk");
    fs::copy(fixture("org.orbo.demo-1.0.apk"), &apk).unwrap();
    let apk_hash = {
        use sha2::{Digest, Sha256};
        let mut h = Sha256::new();
        h.update(fs::read(&apk).unwrap());
        hex::encode(h.finalize())
    };
    // The catalog fixture's SHA-256 is for the original 64-byte demo APK; the
    // copied file is byte-identical, so the same hash must verify.
    assert_eq!(apk_hash, "2d91cac9246ea9f11939b47308360f0c8e8be87db686dc3c1d1dcbf91eb054cf");

    let o = cli(
        &[
            "sideload",
            "--catalog",
            &catalog,
            "--sig",
            &sig,
            "--pubkey",
            &pubkey,
            "--package",
            "org.orbo.demo",
            "--apk",
            apk.to_str().unwrap(),
            "--adb",
            &adb,
        ],
        &[("FAKE_ADB_LOG", log.to_str().unwrap())],
    );
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    let out = stdout(&o);
    assert!(out.contains("Catalog signature OK (ECDSA P-256 / SHA-256): 1 app(s)"), "{out}");
    assert!(out.contains("Sideloading Orbo Demo 1.0 (package org.orbo.demo)"), "{out}");
    assert!(
        out.contains(&format!("APK verified: SHA-256 {apk_hash} (64 bytes, local file)")),
        "{out}"
    );
    assert!(out.contains("Device: FAKE123 (Fake Phone) [FAKE123]"), "{out}");
    assert!(out.contains("  adb: Performing Streamed Install"), "{out}");
    assert!(out.contains("  adb: Success"), "{out}");
    assert!(out.contains("Installed Orbo Demo 1.0 (org.orbo.demo) on FAKE123."), "{out}");

    let logged = log_text(&log);
    assert!(logged.contains("devices"), "{logged}");
    assert!(logged.contains("install -r"), "{logged}");
    assert!(logged.contains("-s FAKE123 install -r"), "{logged}");
    assert!(logged.contains("my apk.apk"), "APK path with a space must reach adb: {logged}");
    // Only the one usable device was chosen; OTHER456 (unauthorized) was not touched.
    assert!(!logged.contains("OTHER456 install"), "{logged}");
    assert_eq!(logged.matches(" install ").count(), 1, "{logged}");
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn sideload_refuses_mismatched_apk_and_bad_catalog_before_adb_install() {
    use fake_tools::*;
    let dir = unique_dir("sideloadbad");
    let (adb, _fastboot) = write_scripts(&dir);
    let log = dir.join("adb.log");
    let catalog = fixture("catalog.json");
    let sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.der");
    let envs = [("FAKE_ADB_LOG", log.to_str().unwrap())];

    // Wrong APK bytes.
    let bad_apk = dir.join("bad.apk");
    fs::write(&bad_apk, b"this is not the demo apk").unwrap();
    let o = cli(
        &[
            "sideload", "--catalog", &catalog, "--sig", &sig, "--pubkey", &pubkey,
            "--package", "org.orbo.demo", "--apk", bad_apk.to_str().unwrap(), "--adb", &adb,
        ],
        &envs,
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("SHA-256 mismatch"), "{err}");
    assert!(err.contains("refusing to install"), "{err}");
    assert!(err.contains("2d91cac9246ea9f11939b47308360f0c8e8be87db686dc3c1d1dcbf91eb054cf"), "{err}");
    assert!(!stdout(&o).contains("Installed"), "{}", stdout(&o));
    assert!(!log_text(&log).contains(" install "), "adb install must not run: {}", log_text(&log));

    // Tampered catalog: no adb call at all (log absent or empty).
    let tampered = dir.join("catalog.json");
    let mut bytes = fs::read(&catalog).unwrap();
    bytes[12] ^= 0x01;
    fs::write(&tampered, &bytes).unwrap();
    let empty_log = dir.join("adb-tampered.log");
    let o = cli(
        &[
            "sideload", "--catalog", tampered.to_str().unwrap(), "--sig", &sig, "--pubkey", &pubkey,
            "--package", "org.orbo.demo", "--apk", &fixture("org.orbo.demo-1.0.apk"), "--adb", &adb,
        ],
        &[("FAKE_ADB_LOG", empty_log.to_str().unwrap())],
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));
    assert_eq!(log_text(&empty_log), "", "adb must not be called with an unverified catalog");
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn sideload_device_selection_with_fake_adb() {
    use fake_tools::*;
    let dir = unique_dir("sideloadsel");
    let (adb, _fastboot) = write_scripts(&dir);
    let catalog = fixture("catalog.json");
    let sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.b64");
    let apk = fixture("org.orbo.demo-1.0.apk");
    let base = [
        "sideload", "--catalog", &catalog, "--sig", &sig, "--pubkey", &pubkey,
        "--package", "org.orbo.demo", "--apk", &apk, "--adb", &adb,
    ];

    // Two usable devices: refuse and ask for --serial; nothing installed.
    let log = dir.join("two.log");
    let o = cli(&base, &[("FAKE_ADB_MODE", "two"), ("FAKE_ADB_LOG", log.to_str().unwrap())]);
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("several adb devices are ready (FAKE123, FAKE999)"), "{err}");
    assert!(err.contains("--serial"), "{err}");
    assert!(!log_text(&log).contains(" install "), "{}", log_text(&log));

    // The same situation with --serial FAKE999 installs on FAKE999 only.
    let mut with_serial = base.to_vec();
    with_serial.extend(["--serial", "FAKE999"]);
    let log = dir.join("serial.log");
    let o = cli(&with_serial, &[("FAKE_ADB_MODE", "two"), ("FAKE_ADB_LOG", log.to_str().unwrap())]);
    assert_eq!(o.status.code(), Some(0), "stderr: {}\nstdout: {}", stderr(&o), stdout(&o));
    assert!(stdout(&o).contains("Installed Orbo Demo 1.0 (org.orbo.demo) on FAKE999."), "{}", stdout(&o));
    let logged = log_text(&log);
    assert!(logged.contains("-s FAKE999 install -r"), "{logged}");
    assert_eq!(logged.matches(" install ").count(), 1, "{logged}");

    // No devices at all.
    let log = dir.join("none.log");
    let o = cli(&base, &[("FAKE_ADB_MODE", "none"), ("FAKE_ADB_LOG", log.to_str().unwrap())]);
    assert_eq!(o.status.code(), Some(1));
    assert!(stderr(&o).contains("no Android device found over adb"), "{}", stderr(&o));
    assert!(!log_text(&log).contains(" install "));

    // Only an unauthorized device.
    let log = dir.join("unauth.log");
    let o = cli(&base, &[("FAKE_ADB_MODE", "unauth"), ("FAKE_ADB_LOG", log.to_str().unwrap())]);
    assert_eq!(o.status.code(), Some(1));
    let err = stderr(&o);
    assert!(err.contains("no adb device is ready to use"), "{err}");
    assert!(err.contains("Allow USB debugging"), "{err}");
    assert!(!log_text(&log).contains(" install "));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn sideload_install_failure_is_reported_as_failure() {
    use fake_tools::*;
    let dir = unique_dir("sideloadfail");
    let (adb, _fastboot) = write_scripts(&dir);
    let log = dir.join("adb.log");
    let o = cli(
        &[
            "sideload", "--catalog", &fixture("catalog.json"), "--sig", &fixture("catalog.json.sig"),
            "--pubkey", &fixture("test-public.der"), "--package", "org.orbo.demo",
            "--apk", &fixture("org.orbo.demo-1.0.apk"), "--adb", &adb,
        ],
        &[("FAKE_ADB_MODE", "failinstall"), ("FAKE_ADB_LOG", log.to_str().unwrap())],
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    let err = stderr(&o);
    assert!(err.contains("adb install failed for org.orbo.demo"), "{err}");
    assert!(err.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"), "{err}");
    assert!(err.contains("uninstall the existing copy"), "{err}");
    assert!(!stdout(&o).contains("Installed"), "{}", stdout(&o));
    assert_eq!(log_text(&log).matches(" install ").count(), 1, "{}", log_text(&log));
    let _ = fs::remove_dir_all(&dir);
}

#[cfg(windows)]
#[test]
fn sideload_usage_errors_exit_2() {
    use fake_tools::*;
    let dir = unique_dir("sideloadusage");
    let (adb, _fastboot) = write_scripts(&dir);
    let catalog = fixture("catalog.json");
    let sig = fixture("catalog.json.sig");
    let pubkey = fixture("test-public.der");

    // Unknown package: clear error before adb or curl runs.
    let o = cli(
        &[
            "sideload", "--catalog", &catalog, "--sig", &sig, "--pubkey", &pubkey,
            "--package", "org.orbo.missing", "--adb", &adb,
        ],
        &[],
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("not in the catalog"), "{}", stderr(&o));

    let o = cli(&["sideload", "--catalog", &catalog, "--sig", &sig, "--pubkey", &pubkey, "--adb", &adb], &[]);
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("--package"), "{}", stderr(&o));

    // Without --pubkey the pinned production catalog key is used, so the
    // fixture signed by the throwaway test key must be rejected (not trusted).
    let o = cli(
        &[
            "sideload", "--catalog", &catalog, "--sig", &sig, "--package", "org.orbo.demo",
            "--apk", &fixture("org.orbo.demo-1.0.apk"), "--adb", &adb,
        ],
        &[],
    );
    assert_eq!(o.status.code(), Some(1), "stdout: {}", stdout(&o));
    assert!(stderr(&o).contains("signature does not match"), "{}", stderr(&o));

    let o = cli(
        &["sideload", "--catalog", &catalog, "--catalog-url", "https://example.invalid/c.json", "--pubkey", &pubkey, "--package", "p", "--adb", &adb],
        &[],
    );
    assert_eq!(o.status.code(), Some(2));
    assert!(stderr(&o).contains("not both"), "{}", stderr(&o));
    let _ = fs::remove_dir_all(&dir);
}
