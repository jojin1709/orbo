//! orbo-installer - verify, sideload and flash Orbo releases. No telemetry,
//! no automatic downloads, no device changes without explicit confirmation.

use orbo_installer::catalog;
use orbo_installer::fetch::{self, FetchOptions};
use orbo_installer::manifest::{self, MAX_MANIFEST_BYTES};
use orbo_installer::runner::ProcessRunner;
use orbo_installer::verify;
use orbo_installer::{read_file_limited, Error};
use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;
use std::process::ExitCode;

const VERSION: &str = env!("CARGO_PKG_VERSION");

const USAGE: &str = "USAGE:
    orbo-installer <verify|fetch|catalog> [OPTIONS]
    orbo-installer --help";

fn help_text() -> String {
    format!(
        "orbo-installer {VERSION} - verify, sideload and flash Orbo releases (no telemetry)

{USAGE}

COMMANDS:
    verify               Check a file's SHA-256/signature or a signed OS manifest
    fetch <url>          Download a file the user names and verify it before saving
    catalog              Verify and list a signed Store catalog (local files or URL)

OPTIONS for verify:
    --file <path>        File to check
    --sha256 <hex>       Expected SHA-256 (64 lowercase hex characters)
    --size <bytes>       Expected exact byte size (with --sha256 or --manifest --image)
    --sig <path>         Detached ECDSA P-256 signature file (base64 DER)
    --pubkey <key>       Public key: a file (DER, PEM, base64, SEC1) or a base64 string
    --manifest <path>    Signed OS-image manifest (orbo-os-image/v1)
    --image <path>       With --manifest: also check this image's size and SHA-256

OPTIONS for fetch:
    --out <file>         Where to save the download (never overwrites an existing file)
    --sha256 <hex>       Expected SHA-256 (64 lowercase hex characters)
    --size <bytes>       Expected exact byte size
    --sig <file>         Local detached ECDSA P-256 signature file
    --sig-url <url>      URL of the detached signature (downloaded separately)
    --pubkey <key>       Public key (needed with --sig or --sig-url)
    --max-bytes <n>      Download cap in bytes (default 8 GiB)
    --curl <path>        curl executable (env ORBO_CURL; default curl on PATH)

OPTIONS for catalog:
    --catalog <path>     Local catalog.json (with --sig)
    --url <url>          Download catalog.json (https; loopback http allowed)
    --sig <file>         Local catalog.json.sig (needed with --catalog)
    --sig-url <url>      Signature URL for --url (default: <url>.sig)
    --pubkey <key>       Public key (required)
    --package <pkg>      Show one app in detail (default: list all apps)
    --curl <path>        curl executable (env ORBO_CURL; default curl on PATH)

GENERAL:
    -h, --help           Show this help
    -V, --version        Show the version

Network access happens only when you pass a URL to fetch or catalog. Plain
http:// is allowed only for loopback hosts (127.0.0.1, localhost, [::1]);
everything else must use https://. No telemetry, no automatic downloads.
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

fn cmd_fetch(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(
        args,
        &["out", "sha256", "size", "sig", "sig-url", "pubkey", "max-bytes", "curl"],
        &[],
    )
    .map_err(CliError::Usage)?;
    if opts.positional.len() != 1 {
        return usage("fetch needs exactly one URL: orbo-installer fetch <url> --out <file> ...");
    }
    let url = opts.positional[0].as_str();
    let out = match opts.get("out") {
        Some(o) => o,
        None => return usage("fetch needs --out <file>"),
    };
    let size = match opts.get("size") {
        Some(s) => Some(parse_size(s).map_err(CliError::Usage)?),
        None => None,
    };
    let max_bytes = match opts.get("max-bytes") {
        Some(m) => Some(parse_size(m).map_err(CliError::Usage)?),
        None => None,
    };
    let curl = fetch::resolve_curl(opts.get("curl"));
    let runner = ProcessRunner;
    let report = fetch::fetch_verified(
        &runner,
        &FetchOptions {
            url,
            out: Path::new(out),
            sha256: opts.get("sha256"),
            size,
            sig: opts.get("sig").map(Path::new),
            sig_url: opts.get("sig-url"),
            pubkey: opts.get("pubkey"),
            max_bytes,
            curl: &curl,
        },
    )?;
    println!("Downloaded and verified {url}");
    println!("Saved to {out}");
    println!("Size: {} bytes", report.size);
    if report.hash_checked {
        println!("SHA-256 OK  {}", report.sha256);
    } else {
        println!("SHA-256  {}", report.sha256);
    }
    if report.signature_checked {
        println!("Signature OK (ECDSA P-256 / SHA-256)");
    }
    Ok(())
}

fn cmd_catalog(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(
        args,
        &["catalog", "sig", "url", "sig-url", "pubkey", "package", "curl"],
        &[],
    )
    .map_err(CliError::Usage)?;
    if let Some(extra) = opts.positional.first() {
        return usage(format!("unexpected argument `{extra}` for catalog"));
    }
    let pubkey = match opts.get("pubkey") {
        Some(k) => k,
        None => return usage("catalog needs --pubkey <key>"),
    };
    let parsed = match (opts.get("catalog"), opts.get("url")) {
        (Some(_), Some(_)) => return usage("use either --catalog <file> or --url <url>, not both"),
        (None, None) => return usage("catalog needs --catalog <catalog.json> --sig <file> or --url <url>"),
        (Some(catalog_path), None) => {
            if opts.get("sig-url").is_some() {
                return usage("--sig-url is only used with --url; use --sig <file> with --catalog");
            }
            let sig = match opts.get("sig") {
                Some(s) => s,
                None => return usage("--catalog needs --sig <catalog.json.sig>"),
            };
            catalog::load_signed_catalog(Path::new(catalog_path), Path::new(sig), pubkey)?
        }
        (None, Some(url)) => {
            if opts.get("sig").is_some() {
                return usage("--sig is a local file; use --sig-url <url> with --url");
            }
            let curl = fetch::resolve_curl(opts.get("curl"));
            let runner = ProcessRunner;
            let sig_url = match opts.get("sig-url") {
                Some(s) => s.to_string(),
                None => format!("{url}.sig"),
            };
            let raw = fetch::download_bytes(
                &runner,
                &curl,
                url,
                catalog::MAX_CATALOG_BYTES,
                "catalog",
            )?;
            let sig_bytes =
                fetch::download_bytes(&runner, &curl, &sig_url, fetch::MAX_SIGNATURE_DOWNLOAD_BYTES, "signature")?;
            let sig_text = String::from_utf8(sig_bytes)
                .map_err(|_| Error::Msg("downloaded signature is not UTF-8 text".into()))?;
            catalog::verify_catalog(&raw, &sig_text, pubkey)?
        }
    };

    let updated = if parsed.updated.trim().is_empty() {
        String::new()
    } else {
        format!(", updated {}", parsed.updated)
    };
    println!(
        "Catalog signature OK (ECDSA P-256 / SHA-256): {} app(s){updated}",
        parsed.apps.len()
    );
    if let Some(package) = opts.get("package") {
        let app = parsed.find(package)?;
        print!("{}", app.details());
    } else if parsed.apps.is_empty() {
        println!("The catalog has no apps.");
    } else {
        let blocks: Vec<String> = parsed.apps.iter().map(|a| a.list_block()).collect();
        print!("{}", blocks.join("\n"));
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
        "fetch" => cmd_fetch(rest),
        "catalog" => cmd_catalog(rest),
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
