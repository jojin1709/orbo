//! Sideload a Store package over `adb`: verify the catalog entry and the
//! APK's SHA-256 first, pick exactly one usable adb device, then run
//! `adb -s <serial> install -r <apk>`. A downloaded APK lives in a temp file
//! that is removed as soon as the install finishes (or fails).

use crate::catalog::{Catalog, MAX_APK_BYTES};
use crate::devices::{adb_devices, select_adb_device};
use crate::fetch::download_verified_to_temp;
use crate::runner::{RunSpec, Runner};
use crate::verify::{check_against_expected, hash_file};
use crate::{fail, Result};
use std::path::{Path, PathBuf};

pub struct SideloadOptions<'a> {
    /// Already signature-verified catalog.
    pub catalog: &'a Catalog,
    pub package: &'a str,
    /// Local APK file; when absent the catalog's `apkUrl` is downloaded and
    /// checked against the catalog SHA-256.
    pub apk: Option<&'a Path>,
    pub serial: Option<&'a str>,
    pub adb: &'a str,
    pub curl: &'a str,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SideloadReport {
    pub package: String,
    pub name: String,
    pub version_name: String,
    pub serial: String,
    pub device_label: String,
    pub apk_sha256: String,
    pub apk_size: u64,
    pub downloaded: bool,
    pub adb_output: String,
}

/// Runs the full sideload flow: catalog lookup → device selection → APK hash
/// verification (local or downloaded) → `adb install -r`. Returns an error
/// (and never reports success) on any failed check or a failed install.
pub fn sideload(runner: &dyn Runner, opts: &SideloadOptions) -> Result<SideloadReport> {
    let app = opts.catalog.find(opts.package)?;

    let devices = adb_devices(runner, opts.adb)?;
    let device = select_adb_device(&devices, opts.serial)?;

    // Keep any downloaded APK alive until the install finishes; dropped (and
    // deleted) on every return path.
    let mut downloaded_guard = None;
    let (apk_path, hash): (PathBuf, crate::verify::FileHash) = if let Some(path) = opts.apk {
        let h = hash_file(path)?;
        if let Err(e) = check_against_expected(&h, &app.sha256, None, &format!("APK `{}`", path.display())) {
            return fail(format!(
                "{e}. This APK does not match the catalog entry for {} {}; refusing to install it.",
                app.package, app.display_name()
            ));
        }
        (path.to_path_buf(), h)
    } else {
        let dir = std::env::temp_dir();
        let (temp, h) = download_verified_to_temp(
            runner,
            opts.curl,
            &app.apk_url,
            &dir,
            MAX_APK_BYTES,
            &app.sha256,
            "APK",
        )?;
        let path = temp.path().to_path_buf();
        downloaded_guard = Some(temp);
        (path, h)
    };

    let apk_arg = apk_path.to_string_lossy().into_owned();
    let output = runner.run(&RunSpec {
        program: opts.adb.to_string(),
        args: vec![
            "-s".to_string(),
            device.serial.clone(),
            "install".to_string(),
            "-r".to_string(),
            apk_arg,
        ],
    })?;
    let combined = output.combined();
    let printed_success = output.stdout.lines().any(|l| l.trim() == "Success");
    if !output.success() || !printed_success {
        let detail = if combined.is_empty() {
            output.status_text()
        } else {
            format!("{}: {combined}", output.status_text())
        };
        let hint = if combined.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")
            || combined.contains("INSTALL_FAILED_VERSION_DOWNGRADE")
        {
            " (the app is already installed with a different signing key or a newer version; uninstall the existing copy on the device first, then try again)"
        } else if combined.contains("INSTALL_FAILED_USER_RESTRICTED") {
            " (allow \"Install via USB\" in Developer options on the device and confirm the install prompt)"
        } else {
            ""
        };
        return fail(format!(
            "adb install failed for {} ({detail}){hint}",
            app.package
        ));
    }

    // Delete a downloaded APK now; the install has finished.
    drop(downloaded_guard);

    Ok(SideloadReport {
        package: app.package.clone(),
        name: app.display_name().to_string(),
        version_name: app.version_name.clone(),
        serial: device.serial.clone(),
        device_label: device.label(),
        apk_sha256: hash.sha256,
        apk_size: hash.size,
        downloaded: opts.apk.is_none(),
        adb_output: combined,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalog::verify_catalog;
    use crate::runner::test_support::{out, MockRunner};
    use crate::runner::RunOutput;
    use std::cell::RefCell;
    use std::fs;
    use std::rc::Rc;
    use std::sync::atomic::{AtomicU32, Ordering};
    use std::sync::Arc;

    const FIX: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/fixtures");
    const CATALOG_SIG: &[u8] = include_bytes!("../tests/fixtures/catalog.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");
    const APK_BYTES: &[u8] = include_bytes!("../tests/fixtures/org.orbo.demo-1.0.apk");

    static DIR_SEQ: AtomicU32 = AtomicU32::new(0);

    fn scratch_dir(tag: &str) -> PathBuf {
        let n = DIR_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "orbo-installer-sideload-unit-{}-{n}-{tag}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn fixture_catalog() -> Catalog {
        let raw = fs::read(Path::new(FIX).join("catalog.json")).unwrap();
        verify_catalog(&raw, std::str::from_utf8(CATALOG_SIG).unwrap(), PUB_B64).unwrap()
    }

    fn fixture_apk() -> PathBuf {
        Path::new(FIX).join("org.orbo.demo-1.0.apk")
    }

    fn apk_sha() -> String {
        crate::verify::sha256_hex_bytes(APK_BYTES)
    }

    /// One usable device named FAKE123.
    fn device_stdout() -> &'static str {
        "List of devices attached\nFAKE123\tdevice\n"
    }

    fn fake_adb_runner<F>(adb: F) -> MockRunner
    where
        F: Fn(&RunSpec) -> Result<RunOutput> + 'static,
    {
        MockRunner::new(move |spec: &RunSpec| {
            if spec.args == ["devices"] {
                Ok(out(0, device_stdout(), ""))
            } else if spec.args == ["devices", "-l"] {
                Ok(out(0, "List of devices attached\nFAKE123 device product:orbo_test model:Fake_Phone device:orbo_test transport_id:1\n", ""))
            } else {
                adb(spec)
            }
        })
    }

    #[test]
    fn sideload_local_apk_verifies_then_installs() {
        let apk = fixture_apk();
        let expected_args = format!("-s|FAKE123|install|-r|{}", apk.to_string_lossy());
        let catalog = fixture_catalog();
        let runner = fake_adb_runner(move |spec| {
            assert_eq!(spec.program, "adb");
            assert_eq!(spec.args.join("|"), expected_args);
            Ok(out(0, "Performing Streamed Install\nSuccess\n", ""))
        });
        let report = sideload(
            &runner,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: Some(&apk),
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap();
        assert_eq!(report.package, "org.orbo.demo");
        assert_eq!(report.name, "Orbo Demo");
        assert_eq!(report.serial, "FAKE123");
        assert_eq!(report.device_label, "FAKE123 (Fake Phone)");
        assert_eq!(report.apk_sha256, apk_sha());
        assert_eq!(report.apk_size, APK_BYTES.len() as u64);
        assert!(!report.downloaded);
        assert!(report.adb_output.contains("Success"));
        let install_calls: Vec<_> = runner.calls().into_iter().filter(|c| c.args.contains(&"install".to_string())).collect();
        assert_eq!(install_calls.len(), 1);
    }

    #[test]
    fn sideload_wrong_local_apk_is_refused_before_install() {
        let dir = scratch_dir("wrongapk");
        let bad = dir.join("bad.apk");
        fs::write(&bad, b"not the catalog apk").unwrap();
        let catalog = fixture_catalog();
        let runner = fake_adb_runner(|_| panic!("adb install must not run for a mismatched APK"));
        let e = sideload(
            &runner,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: Some(&bad),
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap_err()
        .to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");
        assert!(e.contains("refusing to install"), "{e}");
        assert!(runner.calls().iter().all(|c| !c.args.contains(&"install".to_string())));
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn sideload_downloads_apk_when_no_local_file_and_removes_temp_after_install() {
        let catalog = fixture_catalog();
        let seen_apk_path: Rc<RefCell<Option<PathBuf>>> = Rc::new(RefCell::new(None));
        let seen_clone = Rc::clone(&seen_apk_path);
        let temp_existed_during_install = Arc::new(RefCell::new(false));
        let during = Arc::clone(&temp_existed_during_install);
        let runner = MockRunner::new(move |spec: &RunSpec| {
            if spec.program == "curl" {
                assert_eq!(spec.args.last().unwrap(), "https://example.invalid/apks/org.orbo.demo-1.0.apk");
                assert!(spec.args.join(" ").contains("--max-filesize 100000000"));
                let idx = spec.args.iter().position(|a| a == "--output").unwrap();
                fs::write(&spec.args[idx + 1], APK_BYTES).unwrap();
                return Ok(out(0, "", ""));
            }
            if spec.args == ["devices"] {
                return Ok(out(0, device_stdout(), ""));
            }
            if spec.args == ["devices", "-l"] {
                return Ok(out(0, "List of devices attached\nFAKE123 device model:Fake_Phone\n", ""));
            }
            if spec.args.contains(&"install".to_string()) {
                assert_eq!(spec.args[..4], ["-s", "FAKE123", "install", "-r"]);
                let path = PathBuf::from(&spec.args[4]);
                assert_eq!(path.extension().and_then(|e| e.to_str()), Some("apk"), "adb requires an .apk file name");
                *during.borrow_mut() = path.is_file();
                *seen_clone.borrow_mut() = Some(path);
                return Ok(out(0, "Success\n", ""));
            }
            panic!("unexpected call {spec:?}");
        });
        let report = sideload(
            &runner,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: None,
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap();
        assert!(report.downloaded);
        assert_eq!(report.apk_sha256, apk_sha());
        assert!(*temp_existed_during_install.borrow(), "temp APK must exist while adb install runs");
        let path = seen_apk_path.borrow().clone().unwrap();
        assert!(!path.exists(), "downloaded APK temp file must be removed after install: {}", path.display());
    }

    #[test]
    fn sideload_download_with_wrong_hash_is_discarded_and_not_installed() {
        let catalog = fixture_catalog();
        let runner = MockRunner::new(|spec: &RunSpec| {
            if spec.program == "curl" {
                let idx = spec.args.iter().position(|a| a == "--output").unwrap();
                fs::write(&spec.args[idx + 1], b"tampered apk bytes").unwrap();
                return Ok(out(0, "", ""));
            }
            if spec.args == ["devices"] {
                return Ok(out(0, device_stdout(), ""));
            }
            if spec.args == ["devices", "-l"] {
                return Ok(out(0, "", ""));
            }
            panic!("adb install must not run: {spec:?}");
        });
        let e = sideload(
            &runner,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: None,
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap_err()
        .to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");
        assert!(e.contains("discarded"), "{e}");
        let calls = runner.calls();
        assert!(calls.iter().filter(|c| c.program == "curl").all(|c| {
            let idx = c.args.iter().position(|a| a == "--output").unwrap();
            !Path::new(&c.args[idx + 1]).exists()
        }));
        assert!(calls.iter().all(|c| !c.args.contains(&"install".to_string())));
    }

    #[test]
    fn sideload_without_device_or_with_ambiguous_devices_changes_nothing() {
        let catalog = fixture_catalog();
        let apk = fixture_apk();

        let none = MockRunner::new(|spec: &RunSpec| {
            assert!(!spec.args.contains(&"install".to_string()));
            Ok(out(0, "List of devices attached\n\n", ""))
        });
        let e = sideload(
            &none,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: Some(&apk),
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap_err()
        .to_string();
        assert!(e.contains("no Android device found"), "{e}");

        let many = MockRunner::new(|spec: &RunSpec| {
            assert!(!spec.args.contains(&"install".to_string()));
            Ok(out(0, "List of devices attached\nAAA\tdevice\nBBB\tdevice\n", ""))
        });
        let e = sideload(
            &many,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: Some(&apk),
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap_err()
        .to_string();
        assert!(e.contains("several adb devices are ready") && e.contains("AAA, BBB"), "{e}");

        // With --serial the right device is picked.
        let chosen = MockRunner::new(|spec: &RunSpec| {
            if spec.args.contains(&"install".to_string()) {
                assert_eq!(spec.args[1], "BBB");
                return Ok(out(0, "Success\n", ""));
            }
            Ok(out(0, "List of devices attached\nAAA\tdevice\nBBB\tdevice\n", ""))
        });
        let report = sideload(
            &chosen,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.demo",
                apk: Some(&apk),
                serial: Some("BBB"),
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap();
        assert_eq!(report.serial, "BBB");
    }

    #[test]
    fn sideload_unknown_package_fails_before_adb() {
        let catalog = fixture_catalog();
        let apk = fixture_apk();
        let runner = MockRunner::new(|_| panic!("adb must not run for an unknown package"));
        let e = sideload(
            &runner,
            &SideloadOptions {
                catalog: &catalog,
                package: "org.orbo.nope",
                apk: Some(&apk),
                serial: None,
                adb: "adb",
                curl: "curl",
            },
        )
        .unwrap_err()
        .to_string();
        assert!(e.contains("not in the catalog"), "{e}");
        assert!(runner.calls().is_empty());
    }

    #[test]
    fn sideload_install_failures_are_reported_with_hints() {
        let catalog = fixture_catalog();
        let apk = fixture_apk();
        for (stdout, stderr, code, expected) in [
            ("", "adb: failed to install: Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Package org.orbo.demo signatures do not match previously installed version]", 1, "uninstall the existing copy"),
            ("Performing Streamed Install\nFailure [INSTALL_FAILED_USER_RESTRICTED]\n", "", 0, "Install via USB"),
            ("something odd\n", "", 0, "adb install failed"),
            ("", "error: closed", 1, "error: closed"),
        ] {
            let runner = fake_adb_runner(move |_| Ok(out(code, stdout, stderr)));
            let e = sideload(
                &runner,
                &SideloadOptions {
                    catalog: &catalog,
                    package: "org.orbo.demo",
                    apk: Some(&apk),
                    serial: None,
                    adb: "adb",
                    curl: "curl",
                },
            )
            .unwrap_err()
            .to_string();
            assert!(e.contains("adb install failed"), "{e}");
            assert!(e.contains(expected), "{e}");
        }
    }
}
