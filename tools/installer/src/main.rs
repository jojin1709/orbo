//! orbo-installer - verify, sideload and flash Orbo releases. No telemetry,
//! no automatic downloads, no device changes without explicit confirmation.

use orbo_installer::manifest::{self, MAX_MANIFEST_BYTES};
use orbo_installer::verify;
use orbo_installer::{read_file_limited, Error};
use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;
use std::process::ExitCode;

const VERSION: &str = env!("CARGO_PKG_VERSION");

const USAGE: &str = "USAGE:
    orbo-installer <verify> [OPTIONS]
    orbo-installer --help";

fn help_text() -> String {
    format!(
        "orbo-installer {VERSION} - verify, sideload and flash Orbo releases (no telemetry)

{USAGE}

COMMANDS:
    verify               Check a file's SHA-256/signature or a signed OS manifest

OPTIONS for verify:
    --file <path>        File to check
    --sha256 <hex>       Expected SHA-256 (64 lowercase hex characters)
    --size <bytes>       Expected exact byte size (with --sha256 or --manifest --image)
    --sig <path>         Detached ECDSA P-256 signature file (base64 DER)
    --pubkey <key>       Public key: a file (DER, PEM, base64, SEC1) or a base64 string
    --manifest <path>    Signed OS-image manifest (orbo-os-image/v1)
    --image <path>       With --manifest: also check this image's size and SHA-256
    -h, --help           Show this help
    -V, --version        Show the version

verify checks a SHA-256 and/or a signature; without --file it checks a signed
manifest. It never downloads anything or touches a device.
"
    )
}

enum CliError {
    Usage(String),
    Op(Error),
}

impl From<Error> for CliError {
    fn from(e: Error) -> Self {
        CliError::Op(e)
    }
}

fn usage<T>(message: impl Into<String>) -> Result<T, CliError> {
    Err(CliError::Usage(message.into()))
}

#[derive(Default)]
struct Opts {
    values: BTreeMap<String, String>,
    switches: BTreeSet<String>,
    positional: Vec<String>,
}

impl Opts {
    fn get(&self, name: &str) -> Option<&str> {
        self.values.get(name).map(|s| s.as_str())
    }
    #[allow(dead_code)] // used by the device/download commands added in later steps
    fn has(&self, name: &str) -> bool {
        self.switches.contains(name)
    }
}

fn parse_opts(args: &[String], value_flags: &[&str], switch_flags: &[&str]) -> Result<Opts, String> {
    let mut opts = Opts::default();
    let mut i = 0;
    while i < args.len() {
        let arg = &args[i];
        if let Some(rest) = arg.strip_prefix("--") {
            let (name, inline) = match rest.split_once('=') {
                Some((n, v)) => (n, Some(v.to_string())),
                None => (rest, None),
            };
            if value_flags.contains(&name) {
                let value = match inline {
                    Some(v) => v,
                    None => {
                        i += 1;
                        if i >= args.len() {
                            return Err(format!("--{name} needs a value"));
                        }
                        args[i].clone()
                    }
                };
                if opts.values.insert(name.to_string(), value).is_some() {
                    return Err(format!("--{name} was given more than once"));
                }
            } else if switch_flags.contains(&name) {
                if inline.is_some() {
                    return Err(format!("--{name} does not take a value"));
                }
                opts.switches.insert(name.to_string());
            } else {
                return Err(format!("unknown option --{name}"));
            }
        } else if arg.starts_with('-') && arg.len() > 1 {
            return Err(format!("unknown option {arg}"));
        } else {
            opts.positional.push(arg.clone());
        }
        i += 1;
    }
    Ok(opts)
}

fn parse_size(raw: &str) -> Result<u64, String> {
    raw.parse::<u64>()
        .map_err(|_| format!("--size must be a whole number of bytes, got `{raw}`"))
}

fn cmd_verify(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(
        args,
        &["file", "sha256", "size", "sig", "pubkey", "manifest", "image"],
        &[],
    )
    .map_err(CliError::Usage)?;
    if let Some(extra) = opts.positional.first() {
        return usage(format!("unexpected argument `{extra}` for verify"));
    }

    if let Some(manifest_path) = opts.get("manifest") {
        if opts.get("file").is_some() || opts.get("sha256").is_some() || opts.get("size").is_some() {
            return usage("use either --manifest or --file/--sha256/--size, not both");
        }
        let sig_path = match opts.get("sig") {
            Some(s) => s,
            None => return usage("--manifest needs --sig <file.sig>"),
        };
        let pubkey = match opts.get("pubkey") {
            Some(k) => k,
            None => return usage("--manifest needs --pubkey <key>"),
        };
        let raw = read_file_limited(Path::new(manifest_path), MAX_MANIFEST_BYTES, "manifest")?;
        let signature_text = verify::read_signature_file(Path::new(sig_path))?;
        let m = manifest::verify_os_manifest(&raw, &signature_text, pubkey)?;
        println!("Manifest signature OK (ECDSA P-256 / SHA-256)");
        print!("{}", m.summary());
        if let Some(image_path) = opts.get("image") {
            let hash = manifest::verify_image_against_manifest(Path::new(image_path), &m)?;
            println!(
                "Image OK: {image_path} matches the manifest ({} bytes, SHA-256 {})",
                hash.size, hash.sha256
            );
        }
        return Ok(());
    }

    if opts.get("image").is_some() {
        return usage("--image is only valid together with --manifest");
    }
    let file_path = match opts.get("file") {
        Some(f) => f,
        None => return usage("verify needs --file <path> or --manifest <path>"),
    };
    let expected_sha = opts.get("sha256");
    let expected_size = match opts.get("size") {
        Some(s) => Some(parse_size(s).map_err(CliError::Usage)?),
        None => None,
    };
    let sig_path = opts.get("sig");
    let pubkey = opts.get("pubkey");
    if expected_sha.is_none() && sig_path.is_none() {
        return usage("verify --file needs at least --sha256 <hex> or --sig <file.sig> --pubkey <key>");
    }
    if expected_size.is_some() && expected_sha.is_none() {
        return usage("--size is only meaningful together with --sha256 or --manifest --image");
    }
    if sig_path.is_some() && pubkey.is_none() {
        return usage("--sig needs --pubkey <key>");
    }
    if pubkey.is_some() && sig_path.is_none() {
        return usage("--pubkey is only used with --sig or --manifest");
    }

    let path = Path::new(file_path);
    let hash = if expected_sha.is_some() || sig_path.is_some() {
        Some(verify::hash_file(path)?)
    } else {
        None
    };
    if let Some(expected) = expected_sha {
        let h = hash.as_ref().unwrap();
        verify::check_against_expected(
            h,
            expected,
            expected_size,
            &format!("`{}`", path.display()),
        )?;
        println!("SHA-256 OK  {}  ({} bytes)  {}", h.sha256, h.size, path.display());
    }
    if let Some(sig) = sig_path {
        verify::verify_file_signature(path, Path::new(sig), pubkey.unwrap())?;
        println!("Signature OK (ECDSA P-256 / SHA-256)");
    }
    if expected_sha.is_none() {
        // Signature-only mode still reports what was hashed for transparency.
        let h = hash.as_ref().unwrap();
        println!("File: {} ({} bytes, SHA-256 {})", path.display(), h.size, h.sha256);
    }
    Ok(())
}

fn run() -> Result<(), CliError> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.is_empty() || args.iter().any(|a| a == "-h" || a == "--help") {
        print!("{}", help_text());
        return Ok(());
    }
    if args.iter().any(|a| a == "-V" || a == "--version") {
        println!("orbo-installer {VERSION}");
        return Ok(());
    }
    let command = args[0].as_str();
    let rest = &args[1..];
    match command {
        "verify" => cmd_verify(rest),
        other => usage(format!("unknown command `{other}`")),
    }
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(CliError::Usage(message)) => {
            eprintln!("error: {message}");
            eprintln!("Run `orbo-installer --help` for usage.");
            ExitCode::from(2)
        }
        Err(CliError::Op(err)) => {
            eprintln!("error: {err}");
            ExitCode::from(1)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn option_parser_handles_inline_equals_and_duplicates() {
        let args: Vec<String> = ["--file", "x", "--sha256=abc", "--size", "12"]
            .iter()
            .map(|s| s.to_string())
            .collect();
        let o = parse_opts(&args, &["file", "sha256", "size"], &[]).unwrap();
        assert_eq!(o.get("file"), Some("x"));
        assert_eq!(o.get("sha256"), Some("abc"));
        assert_eq!(o.get("size"), Some("12"));
        let dup: Vec<String> = ["--file", "x", "--file", "y"].iter().map(|s| s.to_string()).collect();
        assert!(parse_opts(&dup, &["file"], &[]).is_err());
        let unknown: Vec<String> = ["--wat"].iter().map(|s| s.to_string()).collect();
        assert!(parse_opts(&unknown, &["file"], &[]).is_err());
    }
}
