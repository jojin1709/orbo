//! `adb` / `fastboot` tool resolution, device listing, and device selection.
//!
//! Serial numbers are authoritative from `adb devices` (tab-separated, so a
//! wireless debugging serial that contains spaces is still parsed correctly);
//! model/product names are added best-effort from `adb devices -l`.

use crate::runner::{RunSpec, Runner};
use crate::{fail, Error, Result};
use std::path::PathBuf;

pub const ADB_READY: &str = "device";
pub const FASTBOOT_READY: &str = "fastboot";

/// Picks the adb executable: `--adb`, `ORBO_ADB`, `ANDROID_HOME` /
/// `ANDROID_SDK_ROOT` `platform-tools/adb(.exe)`, then `adb` on PATH.
pub fn resolve_adb(explicit: Option<&str>) -> String {
    resolve_tool(explicit, "ORBO_ADB", "adb.exe", "adb")
}

/// Picks the fastboot executable: `--fastboot`, `ORBO_FASTBOOT`,
/// `ANDROID_HOME` / `ANDROID_SDK_ROOT` `platform-tools/fastboot(.exe)`, then
/// `fastboot` on PATH.
pub fn resolve_fastboot(explicit: Option<&str>) -> String {
    resolve_tool(explicit, "ORBO_FASTBOOT", "fastboot.exe", "fastboot")
}

fn resolve_tool(explicit: Option<&str>, env_var: &str, windows_exe: &str, bare: &str) -> String {
    if let Some(e) = explicit {
        if !e.trim().is_empty() {
            return e.to_string();
        }
    }
    if let Ok(value) = std::env::var(env_var) {
        if !value.trim().is_empty() {
            return value;
        }
    }
    for var in ["ANDROID_HOME", "ANDROID_SDK_ROOT"] {
        if let Ok(home) = std::env::var(var) {
            if home.trim().is_empty() {
                continue;
            }
            let dir = PathBuf::from(&home).join("platform-tools");
            for name in [windows_exe, bare] {
                let candidate = dir.join(name);
                if candidate.is_file() {
                    return candidate.to_string_lossy().into_owned();
                }
            }
        }
    }
    bare.to_string()
}

fn tool_error(tool: &str, flag: &str, err: Error) -> String {
    format!(
        "{err}. Install Android platform-tools or pass {flag} <path> to {tool} (or set ANDROID_HOME)."
    )
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AdbDevice {
    pub serial: String,
    pub state: String,
    pub model: Option<String>,
    pub product: Option<String>,
}

impl AdbDevice {
    pub fn is_usable(&self) -> bool {
        self.state == ADB_READY
    }

    /// Short human label: `serial (Model)` when a model is known.
    pub fn label(&self) -> String {
        match &self.model {
            Some(m) if !m.is_empty() => format!("{} ({m})", self.serial),
            _ => self.serial.clone(),
        }
    }

    /// Plain-language explanation of the state and what to do about it.
    pub fn state_hint(&self) -> String {
        match self.state.as_str() {
            ADB_READY => "ready — can receive app installs".to_string(),
            "unauthorized" => "not authorized yet — unlock the device and tap \"Allow\" on the \"Allow USB debugging?\" prompt (tick \"Always allow from this computer\"), then try again".to_string(),
            "offline" => "offline — reconnect the USB cable (or toggle wireless debugging) and try again".to_string(),
            "no permissions" => "no permission to use this device — check USB/udev permissions on this computer and reconnect".to_string(),
            "recovery" => "in recovery mode — restart the device into Android (system) to install apps".to_string(),
            "sideload" => "in adb sideload mode — restart the device into Android (system) to install apps".to_string(),
            "bootloader" => "in bootloader/fastboot mode — restart the device into Android (system) to install apps".to_string(),
            other => format!("state `{other}` cannot be used to install apps — restart the device into Android (system) and try again"),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FastbootDevice {
    pub serial: String,
    pub state: String,
}

impl FastbootDevice {
    pub fn is_usable(&self) -> bool {
        self.state == FASTBOOT_READY
    }

    pub fn state_hint(&self) -> String {
        if self.is_usable() {
            "ready — in fastboot/fastbootd mode".to_string()
        } else {
            format!(
                "state `{}` is not fastboot — restart the device into fastboot/bootloader mode and reconnect the USB cable",
                self.state
            )
        }
    }
}

/// Parses the output of `adb devices` (tab-separated `serial<TAB>state`).
pub fn parse_adb_devices(text: &str) -> Vec<AdbDevice> {
    let mut devices = Vec::new();
    for raw in text.lines() {
        let line = raw.trim_end_matches('\r');
        let trimmed = line.trim();
        if trimmed.is_empty()
            || trimmed.starts_with('*')
            || trimmed.starts_with("List of devices")
        {
            continue;
        }
        let Some((serial, rest)) = line.split_once('\t') else {
            continue;
        };
        let serial = serial.trim();
        let rest = rest.trim();
        if serial.is_empty() || rest.is_empty() {
            continue;
        }
        let state = if rest.starts_with("no permissions") {
            "no permissions".to_string()
        } else {
            rest.split_whitespace().next().unwrap_or("unknown").to_string()
        };
        devices.push(AdbDevice {
            serial: serial.to_string(),
            state,
            model: None,
            product: None,
        });
    }
    devices
}

fn enrich_from_long_listing(text: &str, device: &mut AdbDevice) {
    for raw in text.lines() {
        let line = raw.trim_end_matches('\r');
        if !line.starts_with(&device.serial) {
            continue;
        }
        let rest = &line[device.serial.len()..];
        if !(rest.starts_with(' ') || rest.starts_with('\t')) {
            continue; // a different serial that merely shares this prefix
        }
        let mut tokens = rest.split_whitespace();
        let _state = tokens.next();
        for token in tokens {
            if let Some(model) = token.strip_prefix("model:") {
                if !model.is_empty() {
                    device.model = Some(model.replace('_', " "));
                }
            } else if let Some(product) = token.strip_prefix("product:") {
                if !product.is_empty() {
                    device.product = Some(product.to_string());
                }
            }
        }
        break;
    }
}

/// Lists adb devices. Uses `adb devices` for serial/state and `adb devices -l`
/// (best effort) for model/product names.
pub fn adb_devices(runner: &dyn Runner, adb: &str) -> Result<Vec<AdbDevice>> {
    let output = runner
        .run(&RunSpec::new(adb, &["devices"]))
        .map_err(|e| Error::Msg(tool_error("adb", "--adb", e)))?;
    if !output.success() {
        let detail = output.combined();
        return fail(format!(
            "`{adb} devices` failed ({}): {}",
            output.status_text(),
            if detail.is_empty() { "no output".to_string() } else { detail }
        ));
    }
    let mut devices = parse_adb_devices(&output.stdout);
    if !devices.is_empty() {
        if let Ok(long) = runner.run(&RunSpec::new(adb, &["devices", "-l"])) {
            if long.success() {
                for device in &mut devices {
                    enrich_from_long_listing(&long.stdout, device);
                }
            }
        }
    }
    Ok(devices)
}

/// Parses the output of `fastboot devices` (`serial<TAB>fastboot` lines).
pub fn parse_fastboot_devices(text: &str) -> Vec<FastbootDevice> {
    let mut devices = Vec::new();
    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() || line.starts_with('<') || line.to_ascii_lowercase().starts_with("fastboot:") {
            continue;
        }
        // Exactly `serial state`; any other text (headers, banners, errors) is not a device.
        let parts: Vec<&str> = line.split_whitespace().collect();
        if parts.len() == 2 {
            devices.push(FastbootDevice {
                serial: parts[0].to_string(),
                state: parts[1].to_string(),
            });
        }
    }
    devices
}

/// Lists fastboot devices.
pub fn fastboot_devices(runner: &dyn Runner, fastboot: &str) -> Result<Vec<FastbootDevice>> {
    let output = runner
        .run(&RunSpec::new(fastboot, &["devices"]))
        .map_err(|e| Error::Msg(tool_error("fastboot", "--fastboot", e)))?;
    if !output.success() {
        let detail = output.combined();
        return fail(format!(
            "`{fastboot} devices` failed ({}): {}",
            output.status_text(),
            if detail.is_empty() { "no output".to_string() } else { detail }
        ));
    }
    Ok(parse_fastboot_devices(&output.stdout))
}

fn describe_adb_list(devices: &[AdbDevice]) -> String {
    if devices.is_empty() {
        "no adb devices are listed".to_string()
    } else {
        let items: Vec<String> = devices
            .iter()
            .map(|d| format!("{} [{}]", d.serial, d.state))
            .collect();
        format!("connected: {}", items.join(", "))
    }
}

/// Chooses exactly one adb device in state `device`, or explains why not.
pub fn select_adb_device<'a>(devices: &'a [AdbDevice], serial: Option<&str>) -> Result<&'a AdbDevice> {
    if let Some(want) = serial {
        let Some(device) = devices.iter().find(|d| d.serial == want) else {
            return fail(format!(
                "no adb device has serial `{want}` ({}). Run `orbo-installer devices` to see what is connected.",
                describe_adb_list(devices)
            ));
        };
        if !device.is_usable() {
            return fail(format!(
                "adb device `{}` is not ready (state: {}). {} Nothing was changed on the device.",
                device.serial,
                device.state,
                device.state_hint()
            ));
        }
        return Ok(device);
    }
    let usable: Vec<&AdbDevice> = devices.iter().filter(|d| d.is_usable()).collect();
    match usable.len() {
        1 => Ok(usable[0]),
        0 => {
            if devices.is_empty() {
                fail(
                    "no Android device found over adb. Connect the device with a USB cable (or use wireless debugging), turn on Developer options → USB debugging, and accept the debugging prompt on the device. Run `orbo-installer devices` to check.",
                )
            } else {
                let details: Vec<String> = devices
                    .iter()
                    .map(|d| format!("{}: {}", d.serial, d.state_hint()))
                    .collect();
                fail(format!(
                    "no adb device is ready to use. {}",
                    details.join("; ")
                ))
            }
        }
        _ => {
            let serials: Vec<&str> = usable.iter().map(|d| d.serial.as_str()).collect();
            fail(format!(
                "several adb devices are ready ({}). Pick one with --serial <serial>. Nothing was changed on any device.",
                serials.join(", ")
            ))
        }
    }
}

fn describe_fastboot_list(devices: &[FastbootDevice]) -> String {
    if devices.is_empty() {
        "no fastboot devices are listed".to_string()
    } else {
        let items: Vec<String> = devices
            .iter()
            .map(|d| format!("{} [{}]", d.serial, d.state))
            .collect();
        format!("connected: {}", items.join(", "))
    }
}

/// Chooses exactly one fastboot device, or explains why not.
pub fn select_fastboot_device<'a>(
    devices: &'a [FastbootDevice],
    serial: Option<&str>,
) -> Result<&'a FastbootDevice> {
    if let Some(want) = serial {
        let Some(device) = devices.iter().find(|d| d.serial == want) else {
            return fail(format!(
                "no fastboot device has serial `{want}` ({}). Run `orbo-installer devices` to see what is connected.",
                describe_fastboot_list(devices)
            ));
        };
        if !device.is_usable() {
            return fail(format!(
                "fastboot device `{}` is not ready (state: {}). {} Nothing was changed on the device.",
                device.serial,
                device.state,
                device.state_hint()
            ));
        }
        return Ok(device);
    }
    let usable: Vec<&FastbootDevice> = devices.iter().filter(|d| d.is_usable()).collect();
    match usable.len() {
        1 => Ok(usable[0]),
        0 => {
            if devices.is_empty() {
                fail(
                    "no fastboot device found. Connect the device with a USB cable, then put it into fastboot mode (`adb reboot bootloader`, or `adb reboot fastboot` for fastbootd on dynamic-partition devices). Run `orbo-installer devices` to check.",
                )
            } else {
                let details: Vec<String> = devices
                    .iter()
                    .map(|d| format!("{}: {}", d.serial, d.state_hint()))
                    .collect();
                fail(format!(
                    "no fastboot device is ready to use. {}",
                    details.join("; ")
                ))
            }
        }
        _ => {
            let serials: Vec<&str> = usable.iter().map(|d| d.serial.as_str()).collect();
            fail(format!(
                "several fastboot devices are ready ({}). Pick one with --serial <serial>. Nothing was changed on any device.",
                serials.join(", ")
            ))
        }
    }
}

/// Outcome of running both `adb devices` and `fastboot devices`.
#[derive(Debug)]
pub struct DevicesReport {
    pub adb_tool: String,
    pub fastboot_tool: String,
    pub adb_ok: bool,
    pub fastboot_ok: bool,
    pub adb_error: Option<String>,
    pub fastboot_error: Option<String>,
    pub adb_devices: Vec<AdbDevice>,
    pub fastboot_devices: Vec<FastbootDevice>,
}

/// Runs both device listings; a missing tool is reported, not fatal by itself.
pub fn list_devices(runner: &dyn Runner, adb: &str, fastboot: &str) -> DevicesReport {
    let mut report = DevicesReport {
        adb_tool: adb.to_string(),
        fastboot_tool: fastboot.to_string(),
        adb_ok: false,
        fastboot_ok: false,
        adb_error: None,
        fastboot_error: None,
        adb_devices: Vec::new(),
        fastboot_devices: Vec::new(),
    };
    match adb_devices(runner, adb) {
        Ok(devices) => {
            report.adb_ok = true;
            report.adb_devices = devices;
        }
        Err(e) => report.adb_error = Some(e.to_string()),
    }
    match fastboot_devices(runner, fastboot) {
        Ok(devices) => {
            report.fastboot_ok = true;
            report.fastboot_devices = devices;
        }
        Err(e) => report.fastboot_error = Some(e.to_string()),
    }
    report
}

/// Plain-language rendering of a [`DevicesReport`] for the `devices` command.
pub fn format_devices_report(report: &DevicesReport) -> String {
    let mut out = String::new();
    out.push_str(&format!("ADB ({}):\n", report.adb_tool));
    if report.adb_ok {
        if report.adb_devices.is_empty() {
            out.push_str("  No adb devices found.\n");
            out.push_str("  Connect a device with USB, turn on Developer options -> USB debugging, and accept the prompt on the device.\n");
        } else {
            for d in &report.adb_devices {
                out.push_str(&format!("  {}  [{}]\n      {}\n", d.label(), d.state, d.state_hint()));
            }
        }
    } else if let Some(err) = &report.adb_error {
        out.push_str(&format!("  adb could not be run: {err}\n"));
    }
    out.push_str(&format!("\nFastboot ({}):\n", report.fastboot_tool));
    if report.fastboot_ok {
        if report.fastboot_devices.is_empty() {
            out.push_str("  No fastboot devices found.\n");
            out.push_str("  Put a device into fastboot mode (USB cable; `adb reboot bootloader`, or `adb reboot fastboot` for fastbootd) to flash an OS image.\n");
        } else {
            for d in &report.fastboot_devices {
                out.push_str(&format!("  {}  [{}]\n      {}\n", d.serial, d.state, d.state_hint()));
            }
        }
    } else if let Some(err) = &report.fastboot_error {
        out.push_str(&format!("  fastboot could not be run: {err}\n"));
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::runner::test_support::{out, MockRunner};

    const REAL_ADB: &str = "List of devices attached\nadb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp\tdevice\nemulator-5554\tdevice\n\n";
    const REAL_ADB_L: &str = "List of devices attached\nadb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp device product:a3corexx model:SM_A032F device:a3core transport_id:2\nemulator-5554          device product:sdk_phone64_x86_64 model:Android_SDK_built_for_x86_64 device:emu64x transport_id:1\n\n";

    #[test]
    fn parses_real_adb_output_including_spaces_in_serial() {
        let devices = parse_adb_devices(REAL_ADB);
        assert_eq!(devices.len(), 2);
        assert_eq!(devices[0].serial, "adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp");
        assert_eq!(devices[0].state, "device");
        assert_eq!(devices[1].serial, "emulator-5554");
        assert!(devices.iter().all(|d| d.is_usable()));

        let mut devices = devices;
        for d in &mut devices {
            enrich_from_long_listing(REAL_ADB_L, d);
        }
        assert_eq!(devices[0].model.as_deref(), Some("SM A032F"));
        assert_eq!(devices[0].product.as_deref(), Some("a3corexx"));
        assert_eq!(devices[1].model.as_deref(), Some("Android SDK built for x86 64"));
        assert_eq!(devices[0].label(), "adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp (SM A032F)");
    }

    #[test]
    fn parses_states_and_ignores_daemon_banners() {
        let text = "* daemon not running; starting now at tcp:5037\n* daemon started successfully\nList of devices attached\nAAA\tunauthorized\nBBB\toffline\nCCC\tno permissions (user in plugdev group)\nDDD\trecovery\nEEE\tsideload\n\n";
        let devices = parse_adb_devices(text);
        let states: Vec<(&str, &str)> = devices.iter().map(|d| (d.serial.as_str(), d.state.as_str())).collect();
        assert_eq!(
            states,
            vec![
                ("AAA", "unauthorized"),
                ("BBB", "offline"),
                ("CCC", "no permissions"),
                ("DDD", "recovery"),
                ("EEE", "sideload"),
            ]
        );
        assert!(devices.iter().all(|d| !d.is_usable()));
        assert!(devices[0].state_hint().contains("Allow USB debugging"));
        assert!(devices[1].state_hint().contains("reconnect"));
        assert!(devices[2].state_hint().contains("permission"));
        assert!(parse_adb_devices("List of devices attached\n\n").is_empty());
    }

    #[test]
    fn enrich_does_not_confuse_prefix_serials() {
        let mut d = AdbDevice { serial: "emulator-5554".into(), state: "device".into(), model: None, product: None };
        enrich_from_long_listing("emulator-55540 device model:WRONG product:wrong\nemulator-5554 device model:RIGHT product:right\n", &mut d);
        assert_eq!(d.model.as_deref(), Some("RIGHT"));
        assert_eq!(d.product.as_deref(), Some("right"));
    }

    #[test]
    fn adb_devices_runs_two_listings_and_enriches() {
        let runner = MockRunner::new(|spec: &RunSpec| {
            if spec.args == ["devices"] {
                Ok(out(0, REAL_ADB, ""))
            } else if spec.args == ["devices", "-l"] {
                Ok(out(0, REAL_ADB_L, ""))
            } else {
                panic!("unexpected call {:?}", spec.args)
            }
        });
        let devices = adb_devices(&runner, "adb").unwrap();
        assert_eq!(devices.len(), 2);
        assert_eq!(devices[1].model.as_deref(), Some("Android SDK built for x86 64"));
        assert_eq!(runner.calls().len(), 2);
    }

    #[test]
    fn adb_devices_skips_long_listing_when_no_devices_and_reports_failures() {
        let runner = MockRunner::new(|_| Ok(out(0, "List of devices attached\n\n", "")));
        assert!(adb_devices(&runner, "adb").unwrap().is_empty());
        assert_eq!(runner.calls().len(), 1, "no -l call needed for an empty list");

        let runner = MockRunner::new(|_| Ok(out(1, "", "adb server version (41) doesn't match this client (40)")));
        let e = adb_devices(&runner, "adb").unwrap_err().to_string();
        assert!(e.contains("`adb devices` failed") && e.contains("doesn't match"), "{e}");
    }

    #[test]
    fn parses_fastboot_devices_and_skips_waiting_banner() {
        let devices = parse_fastboot_devices("FAST1\tfastboot\nFAST2\tfastboot\n\n");
        assert_eq!(devices.len(), 2);
        assert!(devices.iter().all(|d| d.is_usable()));
        assert!(parse_fastboot_devices("< waiting for any device >\n").is_empty());
        assert!(parse_fastboot_devices("").is_empty());
        assert!(parse_fastboot_devices("fastboot: error: no permissions\n").is_empty());
    }

    #[test]
    fn selects_single_usable_adb_device() {
        let one = parse_adb_devices("List of devices attached\nONLY1\tdevice\n");
        assert_eq!(select_adb_device(&one, None).unwrap().serial, "ONLY1");
        assert_eq!(select_adb_device(&one, Some("ONLY1")).unwrap().serial, "ONLY1");

        let wrong = select_adb_device(&one, Some("OTHER")).unwrap_err().to_string();
        assert!(wrong.contains("no adb device has serial `OTHER`") && wrong.contains("ONLY1"), "{wrong}");
    }

    #[test]
    fn multiple_usable_devices_error_lists_serials() {
        let devices = parse_adb_devices(REAL_ADB);
        let e = select_adb_device(&devices, None).unwrap_err().to_string();
        assert!(e.contains("several adb devices are ready"), "{e}");
        assert!(e.contains("adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp, emulator-5554"), "{e}");
        assert!(e.contains("--serial"), "{e}");
        // Choosing explicitly works even with a space in the serial.
        let picked = select_adb_device(&devices, Some("adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp")).unwrap();
        assert_eq!(picked.serial, "adb-R9ZT601N1ST-Fn8cmg (2)._adb-tls-connect._tcp");
    }

    #[test]
    fn unauthorized_and_empty_device_lists_explain_what_to_do() {
        let unauthorized = parse_adb_devices("List of devices attached\nAAA\tunauthorized\n");
        let e = select_adb_device(&unauthorized, None).unwrap_err().to_string();
        assert!(e.contains("no adb device is ready to use"), "{e}");
        assert!(e.contains("Allow USB debugging"), "{e}");
        let e = select_adb_device(&unauthorized, Some("AAA")).unwrap_err().to_string();
        assert!(e.contains("not ready") && e.contains("unauthorized"), "{e}");

        let none: Vec<AdbDevice> = Vec::new();
        let e = select_adb_device(&none, None).unwrap_err().to_string();
        assert!(e.contains("no Android device found over adb"), "{e}");
        assert!(e.contains("USB debugging"), "{e}");

        // An unauthorized device next to one usable device does not block the usable one.
        let mixed = parse_adb_devices("List of devices attached\nGOOD\tdevice\nBAD\tunauthorized\n");
        assert_eq!(select_adb_device(&mixed, None).unwrap().serial, "GOOD");
    }

    #[test]
    fn fastboot_selection_mirrors_adb_rules() {
        let none: Vec<FastbootDevice> = Vec::new();
        let e = select_fastboot_device(&none, None).unwrap_err().to_string();
        assert!(e.contains("no fastboot device found") && e.contains("adb reboot bootloader"), "{e}");

        let one = parse_fastboot_devices("FB1\tfastboot\n");
        assert_eq!(select_fastboot_device(&one, None).unwrap().serial, "FB1");
        assert!(select_fastboot_device(&one, Some("NOPE")).unwrap_err().to_string().contains("no fastboot device has serial `NOPE`"));

        let many = parse_fastboot_devices("FB1\tfastboot\nFB2\tfastboot\n");
        let e = select_fastboot_device(&many, None).unwrap_err().to_string();
        assert!(e.contains("several fastboot devices are ready") && e.contains("FB1, FB2"), "{e}");
        assert_eq!(select_fastboot_device(&many, Some("FB2")).unwrap().serial, "FB2");

        let odd = parse_fastboot_devices("FB3\tsomething\n");
        let e = select_fastboot_device(&odd, Some("FB3")).unwrap_err().to_string();
        assert!(e.contains("not ready"), "{e}");
    }

    #[test]
    fn devices_report_handles_one_missing_tool() {
        let runner = MockRunner::new(|spec: &RunSpec| {
            if spec.program == "adb" {
                Ok(out(0, REAL_ADB, ""))
            } else {
                Ok(out(0, "FB1\tfastboot\n", ""))
            }
        });
        let report = list_devices(&runner, "adb", "fastboot");
        assert!(report.adb_ok && report.fastboot_ok);
        assert_eq!(report.adb_devices.len(), 2);
        assert_eq!(report.fastboot_devices.len(), 1);
        let text = format_devices_report(&report);
        assert!(text.contains("ADB (adb):"), "{text}");
        assert!(text.contains("FB1  [fastboot]"), "{text}");
        assert!(text.contains("ready — in fastboot/fastbootd mode"), "{text}");

        let empty = MockRunner::new(|_| Ok(out(0, "List of devices attached\n\n", "")));
        let report = list_devices(&empty, "adb", "fastboot");
        let text = format_devices_report(&report);
        assert!(text.contains("No adb devices found."), "{text}");
        assert!(text.contains("No fastboot devices found."), "{text}");
        assert!(text.contains("adb reboot fastboot"), "{text}");

        // Failing tools are reported, not hidden.
        let broken = MockRunner::new(|_| Ok(out(1, "", "not recognized")));
        let report = list_devices(&broken, "adb", "fastboot");
        assert!(!report.adb_ok && !report.fastboot_ok);
        let text = format_devices_report(&report);
        assert!(text.contains("adb could not be run"), "{text}");
        assert!(text.contains("fastboot could not be run"), "{text}");
    }
}
