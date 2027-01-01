//! orbo-installer - verify, sideload and flash Orbo releases. No telemetry,
//! no automatic downloads, no device changes without explicit confirmation.

use orbo_installer::catalog;
use orbo_installer::devices;
use orbo_installer::fetch::{self, FetchOptions};
use orbo_installer::flash::{self, FlashRequest};
use orbo_installer::manifest::{self, MAX_MANIFEST_BYTES};
use orbo_installer::runner::ProcessRunner;
use orbo_installer::sideload::{self, SideloadOptions};
use orbo_installer::trust;
use orbo_installer::verify;
use orbo_installer::{read_file_limited, Error};
use std::collections::{BTreeMap, BTreeSet};
use std::io::{BufRead, Write};
use std::path::Path;
use std::process::ExitCode;

const VERSION: &str = env!("CARGO_PKG_VERSION");

const USAGE: &str = "USAGE:
    orbo-installer <verify|fetch|catalog|devices|sideload|flash> [OPTIONS]
    orbo-installer --help";

fn help_text() -> String {
    format!(
        "orbo-installer {VERSION} - verify, sideload and flash Orbo releases (no telemetry)

{USAGE}

COMMANDS:
    verify               Check a file's SHA-256/signature or a signed OS manifest
    fetch <url>          Download a file the user names and verify it before saving
    catalog              Verify and list a signed Store catalog v2 (local files or URL)
    devices              List adb and fastboot devices with plain-language hints
    sideload             Install a Store package on a device over adb after verifying it
    flash                Verify and flash an Orbo OS system image with fastboot

OPTIONS for verify:
    --file <path>        File to check
    --sha256 <hex>       Expected SHA-256 (64 lowercase hex characters)
    --size <bytes>       Expected exact byte size (with --sha256 or --manifest --image)
    --sig <path>         Detached ECDSA P-256 signature file (base64 DER)
    --pubkey <key>       Public key: a file (DER, PEM, base64, SEC1) or a base64
                         string (default: built-in pinned release key)
    --manifest <path>    Signed OS-image manifest (orbo-os-image/v1)
    --image <path>       With --manifest: also check this image's size and SHA-256

OPTIONS for fetch:
    --out <file>         Where to save the download (never overwrites an existing file)
    --sha256 <hex>       Expected SHA-256 (64 lowercase hex characters)
    --size <bytes>       Expected exact byte size
    --sig <file>         Local detached ECDSA P-256 signature file
    --sig-url <url>      URL of the detached signature (downloaded separately)
    --pubkey <key>       Public key (default with --sig/--sig-url: built-in pinned
                         release key)
    --max-bytes <n>      Download cap in bytes (default 8 GiB)
    --curl <path>        curl executable (env ORBO_CURL; default curl on PATH)

OPTIONS for catalog:
    --catalog <path>     Local catalog.json (with --sig)
    --url <url>          Download catalog.json (https; loopback http allowed)
    --sig <file>         Local catalog.json.sig (needed with --catalog)
    --sig-url <url>      Signature URL for --url (default: <url>.sig)
    --pubkey <key>       Public key (default: built-in pinned Store catalog key)
    --package <pkg>      Show one app in detail (default: list all apps)
    --curl <path>        curl executable (env ORBO_CURL; default curl on PATH)

OPTIONS for devices:
    --adb <path>         adb executable (env ORBO_ADB; ANDROID_HOME platform-tools; default adb)
    --fastboot <path>    fastboot executable (env ORBO_FASTBOOT; ANDROID_HOME; default fastboot)

OPTIONS for sideload:
    --catalog <path>     Local catalog.json (needs --sig)
    --sig <file>         Local catalog.json.sig (with --catalog)
    --catalog-url <url>  Download the catalog (https; loopback http allowed)
    --sig-url <url>      Signature URL for --catalog-url (default: <catalog-url>.sig)
    --pubkey <key>       Public key (default: built-in pinned Store catalog key)
    --package <pkg>      Package to install (required)
    --apk <file>         Local APK to install (must match the catalog SHA-256); when omitted
                         the APK is downloaded from the catalog's apkUrl and verified
    --serial <serial>    Device serial (required when several devices are connected)
    --adb <path>         adb executable (env ORBO_ADB; ANDROID_HOME; default adb on PATH)
    --curl <path>        curl executable (env ORBO_CURL; default curl on PATH)

OPTIONS for flash (always fully offline; requires an unlocked bootloader):
    --image <path>       Raw system image to flash with `fastboot flash system`
    --manifest <path>    Signed OS-image manifest (orbo-os-image/v1)
    --sig <file>         Detached manifest signature (base64 DER)
    --pubkey <key>       Public key (default: built-in pinned release key)
    --sha256 <hex>       Instead of a manifest: expected SHA-256 of the image
    --size <bytes>       With --sha256: expected exact image size
    --product <name>     Require this fastboot product name. REQUIRED with a
                         generic manifest (products: []); allowed with any manifest
    --serial <serial>    Device serial (required when several fastboot devices are connected)
    --fastboot <path>    fastboot executable (env ORBO_FASTBOOT; ANDROID_HOME; default fastboot)
    --yes                Skip the typed FLASH confirmation (only when you mean it)
    --reboot             Run `fastboot reboot` after a successful flash (default: leave in fastboot)

GENERAL:
    -h, --help           Show this help
    -V, --version        Show the version

Network access happens only when you pass a URL to fetch, catalog or sideload.
Plain http:// is allowed only for loopback hosts (127.0.0.1, localhost, [::1]);
everything else must use https://. No telemetry, no automatic downloads.

flash never unlocks a bootloader, never wipes or erases anything, never writes
vbmeta and never flashes without verifying the image (signed manifest or
--sha256), a matching product check (generic manifests require --product), an
unlocked bootloader (`getvar unlocked` = yes), and typed confirmation unless
--yes is given.

Before flashing any Orbo OS image (only flash a device you can restore):
  - Back up your data and download the device's stock firmware/recovery first.
    Unlocking the bootloader usually wipes userdata already.
  - The first boot into a different OS normally needs a data wipe
    (`fastboot -w` or Format data in the stock recovery). This tool never
    wipes data for you.
  - Devices with verified boot (AVB/vbmeta) may refuse to boot a modified
    system image until vbmeta verification is disabled with the vendor's
    fastboot instructions. This tool does not flash vbmeta.
  - Devices with dynamic partitions (super) usually need fastbootd:
    `adb reboot fastboot`, then retry.
  - These v1-alpha images are developer/testing builds signed with local
    development keys; no physical device has been validated yet. Do not flash
    a daily-use phone.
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
        let pubkey = opts.get("pubkey").unwrap_or(trust::RELEASE_PUBLIC_KEY_BASE64);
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
    if expected_sha.is_none() && sig_path.is_none() {
        return usage("verify --file needs at least --sha256 <hex> or --sig <file.sig>");
    }
    if expected_size.is_some() && expected_sha.is_none() {
        return usage("--size is only meaningful together with --sha256 or --manifest --image");
    }
    if opts.get("pubkey").is_some() && sig_path.is_none() {
        return usage("--pubkey is only used with --sig or --manifest");
    }
    let pubkey = opts.get("pubkey").unwrap_or(trust::RELEASE_PUBLIC_KEY_BASE64);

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
        verify::verify_file_signature(path, Path::new(sig), pubkey)?;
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
    let sig_requested = opts.get("sig").is_some() || opts.get("sig-url").is_some();
    // Default to the pinned release key only when a signature is requested;
    // without one --pubkey stays an error, as before.
    let pubkey = if sig_requested {
        Some(opts.get("pubkey").unwrap_or(trust::RELEASE_PUBLIC_KEY_BASE64))
    } else {
        opts.get("pubkey")
    };
    let report = fetch::fetch_verified(
        &runner,
        &FetchOptions {
            url,
            out: Path::new(out),
            sha256: opts.get("sha256"),
            size,
            sig: opts.get("sig").map(Path::new),
            sig_url: opts.get("sig-url"),
            pubkey,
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

struct CatalogSource<'a> {
    catalog: Option<&'a str>,
    sig: Option<&'a str>,
    url: Option<&'a str>,
    sig_url: Option<&'a str>,
    pubkey: &'a str,
    curl: Option<&'a str>,
}

/// Loads and signature-verifies a Store catalog from local files or a URL.
fn load_catalog(source: CatalogSource) -> Result<catalog::Catalog, CliError> {
    match (source.catalog, source.url) {
        (Some(_), Some(_)) => usage("use either --catalog <file> (with --sig) or --url <url>, not both"),
        (None, None) => usage("needs a catalog: --catalog <catalog.json> --sig <file> or --url <url>"),
        (Some(catalog_path), None) => {
            if source.sig_url.is_some() {
                return usage("--sig-url is only used with --url; use --sig <file> with --catalog");
            }
            let sig = match source.sig {
                Some(s) => s,
                None => return usage("--catalog needs --sig <catalog.json.sig>"),
            };
            Ok(catalog::load_signed_catalog(
                Path::new(catalog_path),
                Path::new(sig),
                source.pubkey,
            )?)
        }
        (None, Some(url)) => {
            if source.sig.is_some() {
                return usage("--sig is a local file; use --sig-url <url> with --url");
            }
            let curl = fetch::resolve_curl(source.curl);
            let runner = ProcessRunner;
            let sig_url = match source.sig_url {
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
            let sig_bytes = fetch::download_bytes(
                &runner,
                &curl,
                &sig_url,
                fetch::MAX_SIGNATURE_DOWNLOAD_BYTES,
                "signature",
            )?;
            let sig_text = String::from_utf8(sig_bytes)
                .map_err(|_| Error::Msg("downloaded signature is not UTF-8 text".into()))?;
            let parsed = catalog::verify_catalog(&raw, &sig_text, source.pubkey)?;
            // Reject a replayed older catalog from the same URL and remember
            // this sequence for the next run.
            catalog::accept_url_sequence(url, parsed.sequence)?;
            Ok(parsed)
        }
    }
}

fn cmd_devices(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(args, &["adb", "fastboot"], &[]).map_err(CliError::Usage)?;
    if let Some(extra) = opts.positional.first() {
        return usage(format!("unexpected argument `{extra}` for devices"));
    }
    let adb = devices::resolve_adb(opts.get("adb"));
    let fastboot = devices::resolve_fastboot(opts.get("fastboot"));
    let report = devices::list_devices(&ProcessRunner, &adb, &fastboot);
    print!("{}", devices::format_devices_report(&report));
    if !report.adb_ok && !report.fastboot_ok {
        return Err(CliError::Op(Error::Msg(
            "neither adb nor fastboot could be run — install Android platform-tools or pass --adb/--fastboot <path>"
                .to_string(),
        )));
    }
    Ok(())
}

fn app_title(name: &str, version_name: &str) -> String {
    if version_name.trim().is_empty() {
        name.to_string()
    } else {
        format!("{name} {version_name}")
    }
}

fn cmd_sideload(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(
        args,
        &[
            "catalog",
            "sig",
            "catalog-url",
            "sig-url",
            "pubkey",
            "package",
            "apk",
            "serial",
            "adb",
            "curl",
        ],
        &[],
    )
    .map_err(CliError::Usage)?;
    if let Some(extra) = opts.positional.first() {
        return usage(format!("unexpected argument `{extra}` for sideload"));
    }
    let pubkey = opts.get("pubkey").unwrap_or(trust::CATALOG_PUBLIC_KEY_BASE64);
    let package = match opts.get("package") {
        Some(p) => p,
        None => return usage("sideload needs --package <package-name>"),
    };
    if opts.get("catalog").is_some() && opts.get("catalog-url").is_some() {
        return usage("use either --catalog <file> with --sig <file>, or --catalog-url <url>, not both");
    }
    if opts.get("catalog-url").is_some() && opts.get("sig").is_some() {
        return usage("--sig is a local file; use --sig-url <url> (or omit it) with --catalog-url");
    }
    let parsed = load_catalog(CatalogSource {
        catalog: opts.get("catalog"),
        sig: opts.get("sig"),
        url: opts.get("catalog-url"),
        sig_url: opts.get("sig-url"),
        pubkey,
        curl: opts.get("curl"),
    })?;
    let app = parsed.find(package)?;
    println!(
        "Catalog signature OK (ECDSA P-256 / SHA-256): {} app(s)",
        parsed.apps.len()
    );
    println!(
        "Sideloading {} (package {})",
        app_title(app.display_name(), &app.version_name),
        app.package
    );
    if opts.get("apk").is_none() {
        println!(
            "No --apk given: downloading the APK from the catalog URL and checking it against SHA-256 {}",
            app.sha256
        );
    }
    let adb = devices::resolve_adb(opts.get("adb"));
    let curl = fetch::resolve_curl(opts.get("curl"));
    let report = sideload::sideload(
        &ProcessRunner,
        &SideloadOptions {
            catalog: &parsed,
            package,
            apk: opts.get("apk").map(Path::new),
            serial: opts.get("serial"),
            adb: &adb,
            curl: &curl,
        },
    )?;
    println!(
        "APK verified: SHA-256 {} ({} bytes, {})",
        report.apk_sha256,
        report.apk_size,
        if report.downloaded {
            "downloaded from the catalog URL"
        } else {
            "local file"
        }
    );
    println!("Device: {} [{}]", report.device_label, report.serial);
    for line in report.adb_output.lines() {
        println!("  adb: {line}");
    }
    println!(
        "Installed {} ({}) on {}.",
        app_title(&report.name, &report.version_name),
        report.package,
        report.serial
    );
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
    let pubkey = opts.get("pubkey").unwrap_or(trust::CATALOG_PUBLIC_KEY_BASE64);
    if opts.get("catalog").is_none() && opts.get("url").is_none() {
        return usage("catalog needs --catalog <catalog.json> --sig <file> or --url <url>");
    }
    let parsed = load_catalog(CatalogSource {
        catalog: opts.get("catalog"),
        sig: opts.get("sig"),
        url: opts.get("url"),
        sig_url: opts.get("sig-url"),
        pubkey,
        curl: opts.get("curl"),
    })?;

    let updated = if parsed.updated.trim().is_empty() {
        String::new()
    } else {
        format!(", updated {}", parsed.updated)
    };
    println!(
        "Catalog signature OK (ECDSA P-256 / SHA-256): {} app(s){updated}, sequence {}, expires {}",
        parsed.apps.len(),
        parsed.sequence,
        parsed.expires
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

fn cmd_flash(args: &[String]) -> Result<(), CliError> {
    let opts = parse_opts(
        args,
        &[
            "image", "manifest", "sig", "pubkey", "sha256", "size", "product", "serial", "fastboot",
        ],
        &["yes", "reboot"],
    )
    .map_err(CliError::Usage)?;
    if let Some(extra) = opts.positional.first() {
        return usage(format!("unexpected argument `{extra}` for flash"));
    }
    let image = match opts.get("image") {
        Some(i) => i,
        None => return usage("flash needs --image <path>"),
    };
    let fastboot = devices::resolve_fastboot(opts.get("fastboot"));
    let reboot = opts.has("reboot");
    let yes = opts.has("yes");

    // Either a signed manifest or an explicit --sha256; never both.
    let manifest = if let Some(manifest_path) = opts.get("manifest") {
        for (flag, present) in [
            ("--sha256", opts.get("sha256").is_some()),
            ("--size", opts.get("size").is_some()),
        ] {
            if present {
                return usage(format!(
                    "{flag} cannot be combined with --manifest (the signed manifest already carries the image hash, size and product list)"
                ));
            }
        }
        let sig = match opts.get("sig") {
            Some(s) => s,
            None => return usage("--manifest needs --sig <manifest.sig>"),
        };
        let pubkey = opts.get("pubkey").unwrap_or(trust::RELEASE_PUBLIC_KEY_BASE64);
        let m = manifest::load_signed_manifest(Path::new(manifest_path), Path::new(sig), pubkey)?;
        println!("Manifest signature OK (ECDSA P-256 / SHA-256)");
        print!("{}", m.summary());
        if m.image_name != Path::new(image).file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default() {
            println!(
                "Note: the file name `{}` differs from the manifest imageName `{}`; the image is matched by size and SHA-256, not by name.",
                Path::new(image).file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default(),
                m.image_name
            );
        }
        Some(m)
    } else {
        if opts.get("sig").is_some() || opts.get("pubkey").is_some() {
            return usage("--sig and --pubkey are only used together with --manifest <orbo-os.json>");
        }
        if opts.get("sha256").is_none() {
            return usage(
                "flash needs --manifest <orbo-os.json> --sig <file> --pubkey <key>, or --sha256 <hex>",
            );
        }
        None
    };
    let expected_size = match opts.get("size") {
        Some(s) => Some(parse_size(s).map_err(CliError::Usage)?),
        None => None,
    };
    if expected_size.is_some() && manifest.is_some() {
        return usage("--size cannot be combined with --manifest");
    }

    let request = FlashRequest {
        image: Path::new(image),
        manifest: manifest.as_ref(),
        expected_sha256: opts.get("sha256"),
        expected_size,
        expected_product: opts.get("product"),
        serial: opts.get("serial"),
        fastboot: &fastboot,
    };

    // Read-only phase: verify the image, then inspect the device. Nothing is
    // written until the user has seen the plan and confirmed.
    let hash = flash::verify_image_for_flash(&request)?;
    println!(
        "Image OK: {image} ({} bytes, SHA-256 {}) {}",
        hash.size,
        hash.sha256,
        if manifest.is_some() {
            "— matches the signed manifest"
        } else {
            "— matches --sha256"
        }
    );
    let plan = flash::prepare_flash(&ProcessRunner, &request)?;
    print!("\n{}", flash::flash_plan_text(&fastboot, &plan, reboot));

    if yes {
        println!("\nConfirmation skipped because --yes was given.");
    } else {
        print!("\nType FLASH (in capitals) and press Enter to continue; anything else cancels: ");
        let _ = std::io::stdout().flush();
        let mut line = String::new();
        let read = std::io::stdin().lock().read_line(&mut line).unwrap_or(0);
        if read == 0 || line.trim() != "FLASH" {
            return Err(CliError::Op(Error::Msg(
                "Cancelled — nothing was flashed. The device was not changed.".to_string(),
            )));
        }
    }

    let outcome = flash::execute_flash(&ProcessRunner, &fastboot, &plan, reboot)?;
    println!("\nfastboot output:");
    for line in outcome.flash_output.lines() {
        println!("  {line}");
    }
    println!(
        "Flashing finished successfully: the system image was written to {} (product {}).",
        plan.serial, plan.product
    );
    if let Some(reboot_output) = &outcome.reboot_output {
        for line in reboot_output.lines() {
            println!("  {line}");
        }
        println!("Device rebooted.");
    } else {
        println!(
            "The device was not rebooted (no --reboot given). Reboot it yourself when ready, for example: `{fastboot} -s {} reboot`.",
            plan.serial
        );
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
        "devices" => cmd_devices(rest),
        "sideload" => cmd_sideload(rest),
        "flash" => cmd_flash(rest),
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
