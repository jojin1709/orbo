//! Flashing an Orbo OS image with fastboot, behind hard safety checks.
//!
//! Order of operations (every step is a hard stop on failure):
//! 1. Verify the image's SHA-256 and size against a signed `orbo-os-image/v1`
//!    manifest or an explicit `--sha256` — before any device command runs.
//! 2. Require exactly one fastboot device (or `--serial`).
//! 3. Read `getvar product`; must match the manifest's allowlist (when it has
//!    one) or `--product`.
//! 4. Read `getvar unlocked`; must be `yes`. The installer never unlocks a
//!    bootloader and never attempts to bypass a locked one.
//! 5. Show exactly what will happen (image, hash, device, commands) and
//!    require the user to type `FLASH` (the CLI may skip this only when
//!    `--yes` was passed explicitly).
//! 6. Run `fastboot -s <serial> flash system <image>`; success requires both
//!    exit code 0 and a `Writing ... OKAY` line for system. Optional
//!    `fastboot -s <serial> reboot` runs only after a successful flash.
//!
//! Nothing else is ever run: no erase, wipe, format, unlock, lock, or slot
//! changes.

use crate::devices::{fastboot_devices, select_fastboot_device};
use crate::manifest::{verify_image_against_manifest, OsManifest};
use crate::runner::{RunSpec, Runner};
use crate::verify::{check_against_expected, hash_file, FileHash};
use crate::{fail, Result};
use std::path::{Path, PathBuf};

/// Inputs for verifying and planning a flash. `manifest` and
/// `expected_sha256` are mutually exclusive; at least one is required.
pub struct FlashRequest<'a> {
    pub image: &'a Path,
    pub manifest: Option<&'a OsManifest>,
    pub expected_sha256: Option<&'a str>,
    pub expected_size: Option<u64>,
    pub expected_product: Option<&'a str>,
    pub serial: Option<&'a str>,
    pub fastboot: &'a str,
}

/// Verified facts about the device and image, ready for confirmation.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FlashPlan {
    pub serial: String,
    pub product: String,
    /// `getvar current-slot`, when the device reports one (A/B devices).
    pub slot: Option<String>,
    /// `getvar is-userspace`: `Some("yes")` = fastbootd, `Some("no")` =
    /// bootloader, `None` = not reported.
    pub is_userspace: Option<String>,
    pub image: PathBuf,
    pub image_size: u64,
    pub image_sha256: String,
    /// `Some` when the image was verified through a signed manifest.
    pub release: Option<String>,
    /// Allowed products (manifest allowlist or `--product`); empty means any.
    pub products: Vec<String>,
}

impl FlashPlan {
    pub fn is_userspace_yes(&self) -> bool {
        matches!(self.is_userspace.as_deref(), Some(v) if v.eq_ignore_ascii_case("yes"))
    }

    pub fn is_userspace_no(&self) -> bool {
        matches!(self.is_userspace.as_deref(), Some(v) if v.eq_ignore_ascii_case("no"))
    }

    pub fn products_text(&self) -> String {
        if self.products.is_empty() {
            "any product (no restriction)".to_string()
        } else {
            self.products.join(", ")
        }
    }

    pub fn mode_text(&self) -> String {
        if self.is_userspace_yes() {
            "fastbootd (userspace fastboot)".to_string()
        } else if self.is_userspace_no() {
            "bootloader (not fastbootd)".to_string()
        } else {
            "fastboot (mode not reported)".to_string()
        }
    }
}

/// Verifies the image before any device is touched. With a manifest this
/// checks both size and SHA-256 against the signed manifest; otherwise it
/// checks `expected_sha256` (and `expected_size` when given).
pub fn verify_image_for_flash(req: &FlashRequest) -> Result<FileHash> {
    match (req.manifest, req.expected_sha256) {
        (Some(manifest), None) => {
            manifest.validate()?;
            verify_image_against_manifest(req.image, manifest)
        }
        (None, Some(sha256)) => {
            let actual = hash_file(req.image)?;
            let label = format!("image `{}`", req.image.display());
            check_against_expected(&actual, sha256, req.expected_size, &label)?;
            Ok(actual)
        }
        (Some(_), Some(_)) => fail("use either a signed manifest or --sha256, not both"),
        (None, None) => fail("flashing needs a signed manifest or --sha256 to verify the image"),
    }
}

/// Case-insensitive lookup of a `name: value` line in fastboot output
/// (fastboot prints getvar results to stderr).
pub fn find_var(text: &str, name: &str) -> Option<String> {
    for raw in text.lines() {
        let line = raw.trim();
        if line.len() > name.len() {
            let (key, rest) = line.split_at(name.len());
            if key.eq_ignore_ascii_case(name) && rest.starts_with(':') {
                return Some(rest[1..].trim().to_string());
            }
        }
    }
    None
}

fn getvar(runner: &dyn Runner, fastboot: &str, serial: &str, name: &str) -> Result<(Option<String>, String)> {
    let output = runner.run(&RunSpec {
        program: fastboot.to_string(),
        args: vec![
            "-s".to_string(),
            serial.to_string(),
            "getvar".to_string(),
            name.to_string(),
        ],
    })?;
    let detail = output.combined();
    if !output.success() {
        return Ok((None, detail));
    }
    Ok((find_var(&detail, name), detail))
}

fn show_or_none(text: &str) -> String {
    if text.trim().is_empty() {
        "no output".to_string()
    } else {
        text.trim().to_string()
    }
}

/// Verifies the image, picks the fastboot device, and runs the read-only
/// checks (`getvar product`, `getvar unlocked`, plus best-effort
/// `is-userspace` and `current-slot`). Never writes to the device.
pub fn prepare_flash(runner: &dyn Runner, req: &FlashRequest) -> Result<FlashPlan> {
    // 1. Image verification happens before any device tool runs.
    let hash = verify_image_for_flash(req)?;

    // 2. Exactly one fastboot device (or the requested serial).
    let devices = fastboot_devices(runner, req.fastboot)?;
    let device = select_fastboot_device(&devices, req.serial)?;
    let serial = device.serial.clone();

    // 3. Product must be readable and allowed by the manifest / --product.
    let (product, product_detail) = getvar(runner, req.fastboot, &serial, "product")?;
    let product = match product.map(|p| p.trim().to_string()).filter(|p| !p.is_empty()) {
        Some(p) => p,
        None => {
            return fail(format!(
                "could not read the device product (`fastboot -s {serial} getvar product` gave: {}). Refusing to flash because the device model cannot be confirmed. Nothing was changed on the device.",
                show_or_none(&product_detail)
            ));
        }
    };

    let mut release = None;
    let mut products = Vec::new();
    if let Some(manifest) = req.manifest {
        manifest.validate()?;
        if manifest.products.is_empty() {
            // A generic manifest names no device model. Require the user to
            // state it explicitly with --product so a wrong device is a
            // deliberate choice, never an accident.
            let expected = match req.expected_product.map(|p| p.trim()).filter(|p| !p.is_empty()) {
                Some(p) => p,
                None => {
                    return fail(format!(
                        "this manifest is generic (products: []) and does not name a device model — the connected device reports product `{product}`. Pass --product {product} to confirm you mean this device. Refusing to flash. Nothing was changed on the device."
                    ));
                }
            };
            if !product.eq_ignore_ascii_case(expected) {
                return fail(format!(
                    "this flash was restricted to product `{expected}` (--product) — the connected device reports product `{product}`. Refusing to flash. Nothing was changed on the device."
                ));
            }
            products = vec![expected.to_string()];
        } else {
            if !manifest.allows_product(&product) {
                return fail(format!(
                    "this image is only for product(s) {} — the connected device reports product `{product}`. Refusing to flash. Nothing was changed on the device.",
                    manifest.products.join(", ")
                ));
            }
            if let Some(expected) = req.expected_product.map(|p| p.trim()).filter(|p| !p.is_empty()) {
                if !product.eq_ignore_ascii_case(expected) {
                    return fail(format!(
                        "this flash was restricted to product `{expected}` (--product) — the connected device reports product `{product}`. Refusing to flash. Nothing was changed on the device."
                    ));
                }
            }
            products = manifest.products.clone();
        }
        release = Some(format!("{} {}", manifest.name, manifest.version));
    } else if let Some(expected) = req.expected_product {
        if !product.eq_ignore_ascii_case(expected.trim()) {
            return fail(format!(
                "this flash was restricted to product `{}` (--product) — the connected device reports product `{product}`. Refusing to flash. Nothing was changed on the device.",
                expected.trim()
            ));
        }
        products = vec![expected.trim().to_string()];
    }

    // 4. Bootloader must already be unlocked. Never unlock, never bypass.
    let (unlocked, unlocked_detail) = getvar(runner, req.fastboot, &serial, "unlocked")?;
    let unlocked_value = unlocked.as_deref().map(|v| v.trim().to_ascii_lowercase());
    if unlocked_value.as_deref() != Some("yes") {
        let shown = match unlocked.as_deref().map(|v| v.trim()).filter(|v| !v.is_empty()) {
            Some(v) => format!("unlocked: {v}"),
            None => format!(
                "could not read the lock state ({})",
                show_or_none(&unlocked_detail)
            ),
        };
        return fail(format!(
            "the device bootloader is not unlocked ({shown}). Refusing to flash. This installer never unlocks, wipes, or bypasses a locked bootloader. If you want to flash, unlock the device yourself first (enable Developer options → OEM unlocking, then use the device maker's unlock procedure), put it back into fastboot mode, and try again. Nothing was changed on the device."
        ));
    }

    // 5. Best-effort informational getvars; never fatal.
    let (is_userspace, _) = getvar(runner, req.fastboot, &serial, "is-userspace")?;
    let (slot, _) = getvar(runner, req.fastboot, &serial, "current-slot")?;

    Ok(FlashPlan {
        serial,
        product,
        slot: slot.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()),
        is_userspace: is_userspace
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty()),
        image: req.image.to_path_buf(),
        image_size: hash.size,
        image_sha256: hash.sha256,
        release,
        products,
    })
}

/// Arguments for `fastboot -s <serial> flash system <image>`.
pub fn flash_args(serial: &str, image: &Path) -> Vec<String> {
    vec![
        "-s".to_string(),
        serial.to_string(),
        "flash".to_string(),
        "system".to_string(),
        image.to_string_lossy().into_owned(),
    ]
}

/// Arguments for `fastboot -s <serial> reboot`.
pub fn reboot_args(serial: &str) -> Vec<String> {
    vec!["-s".to_string(), serial.to_string(), "reboot".to_string()]
}

/// `true` only when fastboot's output contains a `Writing ... system ... OKAY`
/// line, i.e. the system partition write was actually confirmed.
pub fn flash_wrote_system(text: &str) -> bool {
    text.lines().any(|line| {
        let trimmed = line.trim_start();
        let lower = trimmed.to_ascii_lowercase();
        lower.starts_with("writing") && lower.contains("system") && trimmed.contains("OKAY")
    })
}

/// The plain-language warning and exact command list shown before flashing.
pub fn flash_plan_text(fastboot: &str, plan: &FlashPlan, reboot: bool) -> String {
    let mut out = String::new();
    out.push_str("WARNING: flashing REPLACES the system partition (the Android OS) on this device.\n");
    out.push_str(&format!(
        "  Release:  {}\n",
        match &plan.release {
            Some(r) => r.as_str(),
            None => "no signed manifest (image verified by SHA-256 only)",
        }
    ));
    out.push_str(&format!(
        "  Image:    {} ({} bytes)\n",
        plan.image.display(),
        plan.image_size
    ));
    out.push_str(&format!(
        "  SHA-256:  {}  ({})\n",
        plan.image_sha256,
        if plan.release.is_some() {
            "verified against the signed manifest"
        } else {
            "verified against --sha256"
        }
    ));
    out.push_str(&format!("  Products: {}\n", plan.products_text()));
    out.push_str(&format!(
        "  Device:   {}   product: {}   mode: {}\n",
        plan.serial,
        plan.product,
        plan.mode_text()
    ));
    if let Some(slot) = &plan.slot {
        out.push_str(&format!(
            "  Slot:     {slot} (fastboot flashes the active slot; the installer never changes slots)\n"
        ));
    }
    out.push_str("What will happen:\n");
    out.push_str(&format!(
        "  1. {} {}\n",
        fastboot,
        flash_args(&plan.serial, &plan.image).join(" ")
    ));
    if reboot {
        out.push_str(&format!(
            "  2. {} {}\n",
            fastboot,
            reboot_args(&plan.serial).join(" ")
        ));
    }
    out.push_str(
        "No backup is made and this tool only writes the system partition. Replacing the OS image can make the device unbootable or require a reinstall afterwards; make sure the image came from a source you trust.\n",
    );
    out.push_str(
        "Before you continue:\n  - Back up your data and have the device's stock firmware and recovery restore steps ready. Unlocking the bootloader usually wipes userdata.\n  - The first boot into a different OS usually needs a data wipe (`fastboot -w` or Format data in the stock recovery). This tool never wipes data.\n  - Devices with verified boot (AVB/vbmeta) may refuse to boot a changed system image until vbmeta verification is disabled using the vendor's fastboot instructions. This tool never flashes vbmeta.\n  - These images are developer/testing builds; no physical device has been validated. Never use a daily-use phone.\n",
    );
    if plan.is_userspace_no() {
        out.push_str("NOTICE: the device is in the bootloader (is-userspace: no), not fastbootd. Devices with dynamic partitions (super partition) may refuse to flash system from here: if the flash fails, run `adb reboot fastboot` to enter fastbootd and try again.\n");
    } else if plan.is_userspace_yes() {
        out.push_str("The device is in fastbootd (userspace fastboot): suitable for dynamic-partition devices.\n");
    }
    if plan.products.is_empty() {
        out.push_str("NOTICE: this flash has no product restriction (--product was not given and no manifest allowlist applies). Make sure the image is meant for this device model.\n");
    }
    if plan.release.is_none() {
        out.push_str("NOTICE: no signed manifest was checked. Only the SHA-256 you supplied on the command line is verified.\n");
    }
    out
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FlashOutcome {
    pub flash_output: String,
    /// Present only when `reboot` was requested and the reboot command ran.
    pub reboot_output: Option<String>,
}

/// Executes the flash: `fastboot -s <serial> flash system <image>`, then
/// `fastboot -s <serial> reboot` only when requested and only after success.
pub fn execute_flash(
    runner: &dyn Runner,
    fastboot: &str,
    plan: &FlashPlan,
    reboot: bool,
) -> Result<FlashOutcome> {
    let output = runner.run(&RunSpec {
        program: fastboot.to_string(),
        args: flash_args(&plan.serial, &plan.image),
    })?;
    let combined = output.combined();
    if !output.success() || combined.contains("FAILED") || !flash_wrote_system(&combined) {
        let detail = if combined.is_empty() {
            output.status_text()
        } else {
            format!("{}: {combined}", output.status_text())
        };
        let lower = combined.to_ascii_lowercase();
        let hint = if lower.contains("not allowed") || lower.contains("lock") {
            " (the bootloader may be locked or flashing is disabled by the device maker; this installer never unlocks a bootloader)"
        } else if lower.contains("partition") || lower.contains("not found") {
            " (the device may need to be in fastbootd: run `adb reboot fastboot` and try again)"
        } else if !flash_wrote_system(&combined) && output.success() {
            " (fastboot did not confirm writing system, so the installer does not treat this as success)"
        } else {
            ""
        };
        return fail(format!(
            "fastboot flash system failed ({detail}){hint}. The flash did NOT complete; check the device screen and try again."
        ));
    }

    let mut reboot_output = None;
    if reboot {
        let out = runner.run(&RunSpec {
            program: fastboot.to_string(),
            args: reboot_args(&plan.serial),
        })?;
        if !out.success() {
            let d = out.combined();
            return fail(format!(
                "The system image was written, but `fastboot -s {} reboot` failed ({}: {}). Reboot the device manually.",
                plan.serial,
                out.status_text(),
                show_or_none(&d)
            ));
        }
        reboot_output = Some(out.combined());
    }
    Ok(FlashOutcome {
        flash_output: combined,
        reboot_output,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::runner::test_support::{out, MockRunner};
    use crate::runner::RunOutput;
    use std::fs;
    use std::sync::atomic::{AtomicU32, Ordering};

    const FIX: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/fixtures");
    const MANIFEST_SIG: &str = include_str!("../tests/fixtures/os-manifest.json.sig");
    const GENERIC_SIG: &str = include_str!("../tests/fixtures/os-manifest-generic.json.sig");
    const PUB_B64: &str = include_str!("../tests/fixtures/test-public.b64");

    static DIR_SEQ: AtomicU32 = AtomicU32::new(0);

    fn fixture(name: &str) -> PathBuf {
        Path::new(FIX).join(name)
    }

    fn fixture_image() -> PathBuf {
        fixture("dummy-system.img")
    }

    fn manifest() -> OsManifest {
        let raw = fs::read(fixture("os-manifest.json")).unwrap();
        crate::manifest::verify_os_manifest(&raw, MANIFEST_SIG, PUB_B64).unwrap()
    }

    fn generic_manifest() -> OsManifest {
        let raw = fs::read(fixture("os-manifest-generic.json")).unwrap();
        crate::manifest::verify_os_manifest(&raw, GENERIC_SIG, PUB_B64).unwrap()
    }

    fn scratch_dir(tag: &str) -> PathBuf {
        let n = DIR_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "orbo-installer-flash-unit-{}-{n}-{tag}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    const FLASH_OK: &str = "Sending 'system' (4096 KB)                          OKAY [  0.010s]\nWriting 'system'                                    OKAY [  0.020s]\nFinished. Total time: 0.030s";
    const WRITE_OKAY: &str = "Sending 'system' (4096 KB) OKAY [ 0.010s]\nWriting 'system' OKAY [ 0.020s]\nFinished. Total time: 0.030s";

    /// Mock fastboot: prints getvar results to stderr like the real tool.
    fn mock_fastboot(
        devices: &'static str,
        product: Option<&'static str>,
        unlocked: Option<&'static str>,
        userspace: Option<&'static str>,
        slot: Option<&'static str>,
        flash: fn() -> RunOutput,
    ) -> impl Fn(&RunSpec) -> Result<RunOutput> {
        move |spec: &RunSpec| {
            assert_eq!(spec.program, "fastboot");
            if spec.args == ["devices"] {
                return Ok(out(0, devices, ""));
            }
            assert_eq!(spec.args[0], "-s");
            match (spec.args[2].as_str(), spec.args.get(3).map(|s| s.as_str())) {
                ("getvar", Some("product")) => Ok(match product {
                    Some(v) => out(0, "", &format!("product: {v}\nFinished. Total time: 0.001s")),
                    None => out(1, "", "getvar:product FAILED (remote: 'GetVar Variable Not found')"),
                }),
                ("getvar", Some("unlocked")) => Ok(match unlocked {
                    Some(v) => out(0, "", &format!("unlocked: {v}\nFinished. Total time: 0.001s")),
                    None => out(0, "", "unlocked: no\nFinished. Total time: 0.001s"),
                }),
                ("getvar", Some("is-userspace")) => Ok(match userspace {
                    Some(v) => out(0, "", &format!("is-userspace: {v}\nFinished. Total time: 0.001s")),
                    None => out(1, "", "getvar:is-userspace FAILED (remote: 'GetVar Variable Not found')"),
                }),
                ("getvar", Some("current-slot")) => Ok(match slot {
                    Some(v) => out(0, "", &format!("current-slot: {v}\nFinished. Total time: 0.001s")),
                    None => out(1, "", "getvar:current-slot FAILED (remote: 'GetVar Variable Not found')"),
                }),
                ("flash", Some("system")) => Ok(flash()),
                ("reboot", None) => Ok(out(0, "Rebooting                                          OKAY [  0.001s]", "")),
                other => panic!("unexpected fastboot call: {:?} ({other:?})", spec.args),
            }
        }
    }

    fn request<'a>(manifest: Option<&'a OsManifest>, image: &'a Path) -> FlashRequest<'a> {
        FlashRequest {
            image,
            manifest,
            expected_sha256: None,
            expected_size: None,
            expected_product: None,
            serial: None,
            fastboot: "fastboot",
        }
    }

    #[test]
    fn prepare_verifies_and_builds_plan_without_writing() {
        let m = manifest();
        let image = fixture_image();
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("orbo_test"),
            Some("yes"),
            Some("yes"),
            Some("a"),
            || out(0, FLASH_OK, ""),
        ));
        let plan = prepare_flash(&runner, &request(Some(&m), &image)).unwrap();
        assert_eq!(plan.serial, "SER123");
        assert_eq!(plan.product, "orbo_test");
        assert_eq!(plan.is_userspace.as_deref(), Some("yes"));
        assert_eq!(plan.slot.as_deref(), Some("a"));
        assert_eq!(plan.image, image);
        assert_eq!(plan.image_size, 4096);
        assert_eq!(plan.image_sha256, m.sha256);
        assert_eq!(plan.release.as_deref(), Some("Orbo OS test image 0.1"));
        assert_eq!(plan.products, vec!["orbo_test"]);
        let calls = runner.calls();
        let args: Vec<String> = calls.iter().map(|c| c.args.join(" ")).collect();
        assert_eq!(
            args,
            vec![
                "devices",
                "-s SER123 getvar product",
                "-s SER123 getvar unlocked",
                "-s SER123 getvar is-userspace",
                "-s SER123 getvar current-slot",
            ]
        );
        // Preparation never flashes, reboots, erases, unlocks or wipes; the
        // only lock-related call is the read-only `getvar unlocked`.
        assert!(args.iter().all(|a| !a.contains("flash")
            && !a.contains("reboot")
            && !a.contains("erase")
            && !a.contains("wipe")
            && !a.contains("flashing")));
        let lock_calls: Vec<&String> = args.iter().filter(|a| a.contains("unlock")).collect();
        assert_eq!(lock_calls, vec!["-s SER123 getvar unlocked"]);
    }

    #[test]
    fn locked_bootloader_is_a_hard_stop() {
        let m = manifest();
        let image = fixture_image();
        for unlocked in [Some("no"), Some("unknown")] {
            let runner = MockRunner::new(mock_fastboot(
                "SER123\tfastboot\n",
                Some("orbo_test"),
                unlocked,
                Some("yes"),
                None,
                || panic!("flash must never run on a locked device") as RunOutput,
            ));
            let e = prepare_flash(&runner, &request(Some(&m), &image)).unwrap_err().to_string();
            assert!(e.contains("not unlocked"), "{e}");
            assert!(e.contains("Refusing to flash"), "{e}");
            assert!(e.contains("never unlocks"), "{e}");
            let calls = runner.calls();
            assert!(calls.iter().all(|c| !c.args.iter().any(|a| a == "flash" || a == "flashing" || a == "erase" || a == "wipe")));
            // Stops right after reading unlocked: no is-userspace/slot queries.
            assert_eq!(calls.last().unwrap().args.join(" "), "-s SER123 getvar unlocked");
        }
    }

    #[test]
    fn product_mismatch_is_a_hard_stop_and_mentions_both_products() {
        let m = manifest();
        let image = fixture_image();
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("other_device"),
            Some("yes"),
            Some("yes"),
            None,
            || panic!("flash must not run for a mismatched product") as RunOutput,
        ));
        let e = prepare_flash(&runner, &request(Some(&m), &image)).unwrap_err().to_string();
        assert!(e.contains("only for product(s) orbo_test"), "{e}");
        assert!(e.contains("`other_device`"), "{e}");
        assert!(e.contains("Refusing to flash"), "{e}");
        assert!(runner.calls().iter().all(|c| !c.args.iter().any(|a| a == "flash")));
    }

    #[test]
    fn unreadable_product_is_a_hard_stop() {
        let m = manifest();
        let image = fixture_image();
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            None,
            Some("yes"),
            Some("yes"),
            None,
            || panic!("flash must not run when product is unknown") as RunOutput,
        ));
        let e = prepare_flash(&runner, &request(Some(&m), &image)).unwrap_err().to_string();
        assert!(e.contains("could not read the device product"), "{e}");
        assert!(e.contains("GetVar Variable Not found"), "{e}");
        assert!(e.contains("Refusing to flash"), "{e}");
    }

    #[test]
    fn generic_manifest_requires_explicit_product_and_warns() {
        let m = generic_manifest();
        let image = fixture_image();
        // Without --product a generic manifest (products: []) is refused.
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("whatever_model"),
            Some("yes"),
            Some("no"),
            None,
            || panic!("flash must not run without --product on a generic manifest") as RunOutput,
        ));
        let e = prepare_flash(&runner, &request(Some(&m), &image)).unwrap_err().to_string();
        assert!(e.contains("generic (products: [])"), "{e}");
        assert!(e.contains("--product whatever_model"), "{e}");
        assert!(e.contains("Refusing to flash"), "{e}");

        // A mismatching --product is refused too.
        let mut req = request(Some(&m), &image);
        req.expected_product = Some("other_model");
        let e = prepare_flash(&runner, &req).unwrap_err().to_string();
        assert!(e.contains("restricted to product `other_model`"), "{e}");

        // With the matching --product the generic image is allowed and the plan
        // is restricted to that product.
        req.expected_product = Some("whatever_model");
        let plan = prepare_flash(&runner, &req).unwrap();
        assert_eq!(plan.products, vec!["whatever_model"]);
        assert_eq!(plan.products_text(), "whatever_model");
        assert!(plan.is_userspace_no());
        assert_eq!(plan.is_userspace.as_deref(), Some("no"));
        let text = flash_plan_text("fastboot", &plan, false);
        assert!(text.contains("Products: whatever_model"), "{text}");
        assert!(text.contains("is-userspace: no"), "{text}");
        assert!(text.contains("adb reboot fastboot"), "{text}");
        assert!(text.contains("fastbootd"), "{text}");
        assert!(text.contains("vbmeta"), "{text}");
        assert!(text.contains("fastboot -w"), "{text}");
        assert!(text.contains("stock firmware"), "{text}");
        assert!(text.contains("developer/testing builds"), "{text}");
        assert!(!text.contains("--reboot"), "{text}");
    }

    #[test]
    fn explicit_sha_mode_and_product_restriction() {
        let image = fixture_image();
        let sha = crate::verify::sha256_hex_bytes(&fs::read(&image).unwrap());
        let mut req = FlashRequest {
            image: &image,
            manifest: None,
            expected_sha256: Some(&sha),
            expected_size: Some(4096),
            expected_product: Some("orbo_test"),
            serial: Some("SER123"),
            fastboot: "fastboot",
        };
        let runner = MockRunner::new(mock_fastboot(
            "OTHER\tfastboot\nSER123\tfastboot\n",
            Some("ORBO_TEST"),
            Some("YES"),
            None,
            None,
            || out(0, FLASH_OK, ""),
        ));
        let plan = prepare_flash(&runner, &req).unwrap();
        assert_eq!(plan.serial, "SER123");
        assert_eq!(plan.products, vec!["orbo_test"]);
        assert!(plan.release.is_none());
        assert!(plan.is_userspace.is_none());
        let text = flash_plan_text("fastboot", &plan, true);
        assert!(text.contains("no signed manifest (image verified by SHA-256 only)"), "{text}");
        assert!(text.contains("verified against --sha256"), "{text}");
        assert!(text.contains("2. fastboot -s SER123 reboot"), "{text}");

        // --product mismatch.
        req.expected_product = Some("different");
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("orbo_test"),
            Some("yes"),
            None,
            None,
            || panic!("no flash") as RunOutput,
        ));
        let e = prepare_flash(&runner, &req).unwrap_err().to_string();
        assert!(e.contains("restricted to product `different`"), "{e}");

        // No --product: allowed but the plan warns.
        req.expected_product = None;
        let plan = prepare_flash(&runner, &req).unwrap();
        assert!(plan.products.is_empty());
        assert!(flash_plan_text("fastboot", &plan, false).contains("no product restriction"));
    }

    #[test]
    fn image_is_checked_before_any_device_command() {
        let m = manifest();
        let dir = scratch_dir("badimage");
        let bad = dir.join("bad.img");
        let mut bytes = fs::read(fixture_image()).unwrap();
        bytes[0] ^= 0x01;
        fs::write(&bad, bytes).unwrap();
        let runner = MockRunner::new(|_| panic!("fastboot must not run for a bad image"));
        let e = prepare_flash(&runner, &request(Some(&m), &bad)).unwrap_err().to_string();
        assert!(e.contains("SHA-256 mismatch"), "{e}");
        assert!(runner.calls().is_empty());

        // Missing image file.
        let missing = dir.join("missing.img");
        let e = prepare_flash(&runner, &request(Some(&m), &missing)).unwrap_err().to_string();
        assert!(e.contains("could not open"), "{e}");
        assert!(runner.calls().is_empty());
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn verify_image_requires_exactly_one_source() {
        let m = manifest();
        let image = fixture_image();
        let zeros = "0".repeat(64);
        let mut req = FlashRequest {
            image: &image,
            manifest: Some(&m),
            expected_sha256: Some(&zeros),
            expected_size: None,
            expected_product: None,
            serial: None,
            fastboot: "fastboot",
        };
        assert!(verify_image_for_flash(&req).unwrap_err().to_string().contains("not both"));
        req.manifest = None;
        req.expected_sha256 = None;
        assert!(verify_image_for_flash(&req)
            .unwrap_err()
            .to_string()
            .contains("needs a signed manifest or --sha256"));
        // Explicit hash + size: wrong hash and wrong size fail; right ones pass.
        req.expected_sha256 = Some(&zeros);
        assert!(verify_image_for_flash(&req).unwrap_err().to_string().contains("SHA-256 mismatch"));
        let good = crate::verify::sha256_hex_bytes(&fs::read(&image).unwrap());
        req.expected_sha256 = Some(&good);
        req.expected_size = Some(4095);
        assert!(verify_image_for_flash(&req).unwrap_err().to_string().contains("size mismatch"));
        req.expected_size = Some(4096);
        let h = verify_image_for_flash(&req).unwrap();
        assert_eq!(h.sha256, good);
        assert_eq!(h.size, 4096);
    }

    #[test]
    fn execute_flash_runs_only_flash_system_and_optional_reboot() {
        let m = manifest();
        let image = fixture_image();
        let plan_runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("orbo_test"),
            Some("yes"),
            Some("yes"),
            None,
            || out(0, FLASH_OK, ""),
        ));
        let plan = prepare_flash(&plan_runner, &request(Some(&m), &image)).unwrap();

        // Without reboot.
        let expected = format!("-s SER123 flash system {}", image.display());
        let runner = MockRunner::new(move |spec: &RunSpec| {
            assert_eq!(spec.args.join(" "), expected);
            Ok(out(0, FLASH_OK, ""))
        });
        let outcome = execute_flash(&runner, "fastboot", &plan, false).unwrap();
        assert!(outcome.flash_output.contains("Writing 'system'"));
        assert!(outcome.reboot_output.is_none());
        assert_eq!(runner.calls().len(), 1);

        // With reboot: flash first, then reboot.
        let calls = std::rc::Rc::new(std::cell::RefCell::new(Vec::new()));
        let recorder = std::rc::Rc::clone(&calls);
        let runner = MockRunner::new(move |spec: &RunSpec| {
            recorder.borrow_mut().push(spec.args.join(" "));
            if spec.args.contains(&"reboot".to_string()) {
                Ok(out(0, "Rebooting OKAY [ 0.001s]", ""))
            } else {
                Ok(out(0, FLASH_OK, ""))
            }
        });
        let outcome = execute_flash(&runner, "fastboot", &plan, true).unwrap();
        assert_eq!(
            *calls.borrow(),
            vec![
                format!("-s SER123 flash system {}", image.display()),
                "-s SER123 reboot".to_string()
            ]
        );
        assert!(outcome.reboot_output.unwrap().contains("Rebooting"));
    }

    #[test]
    fn execute_flash_failures_are_never_success() {
        let plan = FlashPlan {
            serial: "SER123".into(),
            product: "orbo_test".into(),
            slot: None,
            is_userspace: None,
            image: fixture_image(),
            image_size: 4096,
            image_sha256: "0".repeat(64),
            release: None,
            products: vec![],
        };
        // Non-zero exit, no reboot attempted even when reboot=true.
        let runner = MockRunner::new(|spec: &RunSpec| {
            assert!(!spec.args.contains(&"reboot".to_string()), "reboot must not run after a failed flash");
            Ok(out(1, "", "FAILED (remote: 'Flashing is not allowed in Lock State')"))
        });
        let e = execute_flash(&runner, "fastboot", &plan, true).unwrap_err().to_string();
        assert!(e.contains("fastboot flash system failed"), "{e}");
        assert!(e.contains("Lock State"), "{e}");
        assert!(e.contains("never unlocks a bootloader"), "{e}");
        assert!(e.contains("did NOT complete"), "{e}");

        // Exit 0 but no OKAY write confirmation.
        let runner = MockRunner::new(|_| Ok(out(0, "Sending 'system' OKAY\n", "")));
        let e = execute_flash(&runner, "fastboot", &plan, false).unwrap_err().to_string();
        assert!(e.contains("did not confirm writing system"), "{e}");

        // Exit 0 but FAILED in output: still a failure.
        let runner = MockRunner::new(|_| Ok(out(0, "Writing 'system' OKAY\nFAILED (remote: 'write error')", "")));
        let e = execute_flash(&runner, "fastboot", &plan, false).unwrap_err().to_string();
        assert!(e.contains("fastboot flash system failed"), "{e}");
    }

    #[test]
    fn reboot_failure_after_successful_flash_is_reported_honestly() {
        let plan = FlashPlan {
            serial: "SER123".into(),
            product: "orbo_test".into(),
            slot: None,
            is_userspace: None,
            image: fixture_image(),
            image_size: 4096,
            image_sha256: "0".repeat(64),
            release: None,
            products: vec![],
        };
        let runner = MockRunner::new(|spec: &RunSpec| {
            if spec.args.contains(&"reboot".to_string()) {
                Ok(out(1, "", "fastboot: error: reboot failed"))
            } else {
                Ok(out(0, FLASH_OK, ""))
            }
        });
        let e = execute_flash(&runner, "fastboot", &plan, true).unwrap_err().to_string();
        assert!(e.contains("system image was written"), "{e}");
        assert!(e.contains("Reboot the device manually"), "{e}");
    }

    #[test]
    fn plan_text_contains_everything_needed_for_informed_confirmation() {
        let m = manifest();
        let image = fixture_image();
        let runner = MockRunner::new(mock_fastboot(
            "SER123\tfastboot\n",
            Some("orbo_test"),
            Some("yes"),
            Some("yes"),
            Some("b"),
            || out(0, FLASH_OK, ""),
        ));
        let plan = prepare_flash(&runner, &request(Some(&m), &image)).unwrap();
        let text = flash_plan_text("C:/platform-tools/fastboot.exe", &plan, false);
        assert!(text.contains("WARNING: flashing REPLACES the system partition"), "{text}");
        assert!(text.contains("Release:  Orbo OS test image 0.1"), "{text}");
        assert!(text.contains(&format!("Image:    {} (4096 bytes)", image.display())), "{text}");
        assert!(text.contains("verified against the signed manifest"), "{text}");
        assert!(text.contains("Products: orbo_test"), "{text}");
        assert!(text.contains("Device:   SER123   product: orbo_test   mode: fastbootd (userspace fastboot)"), "{text}");
        assert!(text.contains("Slot:     b"), "{text}");
        assert!(text.contains(&format!("1. C:/platform-tools/fastboot.exe -s SER123 flash system {}", image.display())), "{text}");
        assert!(text.contains("No backup is made"), "{text}");
        assert!(!text.contains("NOTICE"), "nothing to warn about in this happy path: {text}");
        assert!(!text.contains("2. "), "no reboot step unless requested: {text}");

        // Only one command may ever be planned without --reboot.
        let flash_commands = text.matches(" flash ").count();
        assert_eq!(flash_commands, 1, "{text}");
    }

    #[test]
    fn flash_wrote_system_requires_okay_on_system() {
        assert!(flash_wrote_system(WRITE_OKAY));
        assert!(flash_wrote_system("  Writing 'system_a'  OKAY [ 0.5s]"));
        assert!(flash_wrote_system(FLASH_OK));
        assert!(!flash_wrote_system("Writing 'boot' OKAY"));
        assert!(!flash_wrote_system("writing 'system' okay"));
        assert!(!flash_wrote_system("FAILED Writing 'system' OKAY"));
        assert!(!flash_wrote_system("Writing 'system' FAILED"));
        assert!(!flash_wrote_system("Sending 'system' OKAY"));
    }

    #[test]
    fn finds_getvar_values_case_insensitively() {
        assert_eq!(find_var("product: orbo_test\nFinished. Total time: 0.001s", "product").as_deref(), Some("orbo_test"));
        assert_eq!(find_var("Unlocked: YES", "unlocked").as_deref(), Some("YES"));
        assert_eq!(find_var("getvar:product FAILED (remote: 'not found')", "product"), None);
        assert_eq!(find_var("", "product"), None);
        assert_eq!(find_var("product:", "product").as_deref(), Some(""));
    }
}
