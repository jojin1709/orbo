//! USB transport: `adb forward tcp:127.0.0.1:<port> localabstract:orbo_link_v2`.
//!
//! The phone's listener lives in Android's abstract local socket namespace;
//! adb bridges a loopback port on this PC to it over USB. The forward is
//! removed when the guard is dropped.

use crate::ops::OpError;
use std::net::TcpListener;
use std::path::PathBuf;
use std::process::{Command, Stdio};

/// Abstract socket name the Orbo Link app listens on while its screen is open.
pub const PHONE_SOCKET: &str = "orbo_link_v2";
pub const FORWARD_TARGET: &str = "localabstract:orbo_link_v2";

#[derive(Clone, Debug, Default)]
pub struct AdbOptions {
    pub adb: Option<String>,
    pub serial: Option<String>,
}

/// Picks the adb executable: `--adb`, then `ORBO_ADB`, then the usual SDK
/// locations, then plain `adb` from PATH.
pub fn resolve_adb(explicit: Option<&str>) -> String {
    if let Some(e) = explicit {
        if !e.trim().is_empty() {
            return e.to_string();
        }
    }
    if let Ok(env) = std::env::var("ORBO_ADB") {
        if !env.trim().is_empty() {
            return env;
        }
    }
    let exe = if cfg!(windows) { "adb.exe" } else { "adb" };
    let mut candidates: Vec<PathBuf> = Vec::new();
    for var in ["ANDROID_HOME", "ANDROID_SDK_ROOT"] {
        if let Ok(root) = std::env::var(var) {
            if !root.is_empty() {
                candidates.push(PathBuf::from(root).join("platform-tools").join(exe));
            }
        }
    }
    if let Ok(local) = std::env::var("LOCALAPPDATA") {
        candidates.push(PathBuf::from(local).join("Android").join("Sdk").join("platform-tools").join(exe));
    }
    for c in candidates {
        if c.is_file() {
            return c.to_string_lossy().into_owned();
        }
    }
    "adb".to_string()
}

fn pick_free_port() -> Result<u16, OpError> {
    let listener = TcpListener::bind(("127.0.0.1", 0))
        .map_err(|e| OpError::Msg(format!("could not find a free local port: {e}")))?;
    let port = listener
        .local_addr()
        .map_err(|e| OpError::Msg(format!("could not read the local port: {e}")))?
        .port();
    drop(listener);
    Ok(port)
}

/// An active `adb forward` for one connection; removed on drop.
pub struct AdbForward {
    adb: String,
    serial: Option<String>,
    port: u16,
}

impl AdbForward {
    pub fn open(opts: &AdbOptions) -> Result<AdbForward, OpError> {
        let adb = resolve_adb(opts.adb.as_deref());
        let port = pick_free_port()?;
        let serial = opts.serial.clone().filter(|s| !s.trim().is_empty());
        let mut cmd = Command::new(&adb);
        if let Some(s) = &serial {
            cmd.arg("-s").arg(s);
        }
        cmd.arg("forward").arg(format!("tcp:{port}")).arg(FORWARD_TARGET).stdin(Stdio::null());
        let out = cmd.output().map_err(|e| {
            OpError::Msg(format!(
                "could not run adb (`{adb}`): {e}. Install Android platform-tools or pass --adb <path>."
            ))
        })?;
        if !out.status.success() {
            let err = String::from_utf8_lossy(&out.stderr).trim().to_string();
            let detail = if err.is_empty() { format!("exit status {}", out.status) } else { err };
            return Err(OpError::Msg(format!(
                "adb could not open the USB link: {detail}. Check `adb devices`, the USB cable, and that Orbo Link is open with PC Link on."
            )));
        }
        Ok(AdbForward { adb, serial, port })
    }

    pub fn port(&self) -> u16 {
        self.port
    }
}

impl Drop for AdbForward {
    fn drop(&mut self) {
        let mut cmd = Command::new(&self.adb);
        if let Some(s) = &self.serial {
            cmd.arg("-s").arg(s);
        }
        let _ = cmd
            .arg("forward")
            .arg("--remove")
            .arg(format!("tcp:{}", self.port))
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status();
    }
}
