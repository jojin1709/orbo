//! orbo-link - desktop CLI for Orbo Link (Android). Direct link to your phone
//! over USB or your own local network; no cloud, relay, server, or account.

use orbo_link::adb::{AdbForward, AdbOptions};
use orbo_link::lan;
use orbo_link::ops::{self, DEFAULT_RECEIVE_TIMEOUT};
use orbo_link::store::{date_string, find_peer, IdentityState, Store};
use std::io::{self, BufRead, Write};
use std::net::TcpStream;
use std::path::{Path, PathBuf};
use std::process::ExitCode;
use std::time::Duration;

const VERSION: &str = env!("CARGO_PKG_VERSION");

const USAGE: &str = "USAGE:
    orbo-link <pair|peers|unpair|status|push|send|receive|discover> [OPTIONS]
    orbo-link --help";

fn help_text() -> String {
    format!(
        "orbo-link {VERSION} - direct link between Orbo Link on your phone and this PC (USB or LAN)

{USAGE}

COMMANDS:
    pair                 Pair this PC with Orbo Link on the phone (compare the code, type it)
    peers                List phones paired with this PC
    unpair <id|name>     Forget a paired phone
    status               Connect to the phone and show its name and app version
    push <text...>       Send text or a link to the phone's inbox (quote text with spaces)
    send <file>          Send one file (max 200 MiB) to the phone's inbox
    receive              Receive one file from the phone (tap \"Send a file to PC\" in Orbo Link)
    discover             Find Orbo Link phones on the local network (mDNS _orbolink._tcp)

OPTIONS:
    --state-dir <dir>    Where identity and pairings are stored
                         (env ORBO_LINK_STATE; default %APPDATA%\\orbo-link)
    --adb <path>         adb executable (env ORBO_ADB; default: adb on PATH or the Android SDK)
    --serial <serial>    Device serial for adb (when several devices are connected)
    --lan                Use LAN discovery + TCP instead of USB/adb (mDNS _orbolink._tcp)
    --endpoint <h:p>     Connect to host:port directly instead of using adb or discovery
    --name <name>        PC name shown on the phone (saved with the identity)
    --out <dir>          receive: directory for the received file (default: current directory)
    --timeout <seconds>  receive: idle timeout while waiting for the file (default: 1800)
                         discover: how long to browse the local network (default: 3)
    -h, --help           Show this help
    -V, --version        Show the version

USB (default): Orbo Link must be open with PC Link on, USB debugging enabled
and the USB cable connected; the CLI connects through adb forward.
LAN (--lan / discover): the phone and PC must be on the same Wi-Fi/Ethernet
network with Orbo Link open and PC Link on. The link talks only to your phone
directly over USB or your own local network: no cloud, relay, or analytics.
"
    )
}

struct Parsed {
    command: Option<String>,
    positional: Vec<String>,
    state_dir: Option<PathBuf>,
    adb: Option<String>,
    serial: Option<String>,
    lan: bool,
    endpoint: Option<String>,
    name: Option<String>,
    out: Option<PathBuf>,
    timeout: Option<u64>,
    help: bool,
    version: bool,
}

enum CliError {
    Usage(String),
    Op(ops::OpError),
}

impl From<ops::OpError> for CliError {
    fn from(e: ops::OpError) -> Self {
        CliError::Op(e)
    }
}

impl From<orbo_link::store::StoreError> for CliError {
    fn from(e: orbo_link::store::StoreError) -> Self {
        CliError::Op(ops::OpError::Store(e))
    }
}

fn usage<T>(message: impl Into<String>) -> Result<T, CliError> {
    Err(CliError::Usage(message.into()))
}

fn next_value(flag: &str, inline: Option<String>, args: &[String], i: &mut usize) -> Result<String, String> {
    if let Some(v) = inline {
        return Ok(v);
    }
    if *i + 1 >= args.len() {
        return Err(format!("{flag} needs a value"));
    }
    *i += 1;
    Ok(args[*i].clone())
}

fn parse_args(args: &[String]) -> Result<Parsed, String> {
    let mut p = Parsed {
        command: None,
        positional: Vec::new(),
        state_dir: None,
        adb: None,
        serial: None,
        lan: false,
        endpoint: None,
        name: None,
        out: None,
        timeout: None,
        help: false,
        version: false,
    };
    let mut i = 0;
    let mut only_positional = false;
    while i < args.len() {
        let a = &args[i];
        if only_positional || !a.starts_with('-') || a == "-" {
            if p.command.is_none() {
                p.command = Some(a.clone());
            } else {
                p.positional.push(a.clone());
            }
            i += 1;
            continue;
        }
        if a == "--" {
            only_positional = true;
            i += 1;
            continue;
        }
        let (flag, inline) = match a.split_once('=') {
            Some((f, v)) => (f, Some(v.to_string())),
            None => (a.as_str(), None),
        };
        match flag {
            "-h" | "--help" => {
                if inline.is_some() {
                    return Err("--help takes no value".into());
                }
                p.help = true;
            }
            "-V" | "--version" => {
                if inline.is_some() {
                    return Err("--version takes no value".into());
                }
                p.version = true;
            }
            "--state-dir" => p.state_dir = Some(PathBuf::from(next_value(flag, inline, args, &mut i)?)),
            "--adb" => p.adb = Some(next_value(flag, inline, args, &mut i)?),
            "--serial" => p.serial = Some(next_value(flag, inline, args, &mut i)?),
            "--lan" => {
                if inline.is_some() {
                    return Err("--lan takes no value".into());
                }
                p.lan = true;
            }
            "--endpoint" => p.endpoint = Some(next_value(flag, inline, args, &mut i)?),
            "--name" => p.name = Some(next_value(flag, inline, args, &mut i)?),
            "--out" => p.out = Some(PathBuf::from(next_value(flag, inline, args, &mut i)?)),
            "--timeout" => {
                let v = next_value(flag, inline, args, &mut i)?;
                let secs: u64 = v.parse().map_err(|_| format!("invalid --timeout value: {v}"))?;
                if secs == 0 {
                    return Err("--timeout must be at least 1 second".into());
                }
                p.timeout = Some(secs);
            }
            _ => return Err(format!("unknown option: {flag}")),
        }
        i += 1;
    }
    Ok(p)
}

fn open_store(p: &Parsed) -> Result<Store, ops::OpError> {
    let dir = p
        .state_dir
        .clone()
        .or_else(|| std::env::var_os("ORBO_LINK_STATE").filter(|v| !v.is_empty()).map(PathBuf::from))
        .unwrap_or_else(Store::default_dir);
    Store::open(&dir).map_err(|e| ops::OpError::Msg(format!("cannot use state directory {}: {e}", dir.display())))
}

fn load_identity(store: &Store, name_override: Option<&str>) -> Result<IdentityState, ops::OpError> {
    let mut state = store.load_or_create_identity(name_override)?;
    if let Some(n) = name_override {
        let cleaned = orbo_link::proto::sanitize_name(n);
        if !cleaned.is_empty() && cleaned != state.name {
            state.name = cleaned;
            store.save_identity(&state.identity, &state.name)?;
        }
    }
    Ok(state)
}

/// Opens the transport: a direct TCP endpoint, LAN discovery + TCP, or adb forward over USB.
fn connect(p: &Parsed) -> Result<(TcpStream, Option<AdbForward>), ops::OpError> {
    if let Some(endpoint) = &p.endpoint {
        let stream = TcpStream::connect(endpoint.as_str())
            .map_err(|e| ops::OpError::Msg(format!("could not connect to {endpoint}: {e}")))?;
        return Ok((stream, None));
    }
    if p.lan {
        let phones = lan::browse(Duration::from_secs(3))?;
        let phone = phones.into_iter().next().ok_or_else(|| {
            ops::OpError::Msg(
                "no Orbo Link phone answered on the local network. Check that Orbo Link is open with PC Link on, that the phone and this PC are on the same Wi-Fi/Ethernet network, and that the network allows multicast/mDNS. You can also pass --endpoint host:port."
                    .into(),
            )
        })?;
        let stream = TcpStream::connect_timeout(&phone.addr, Duration::from_secs(5)).map_err(|e| {
            ops::OpError::Msg(format!(
                "found {} ({}) on the local network but could not connect to {}: {e}",
                phone.name,
                phone.id.as_deref().unwrap_or("no id"),
                phone.addr
            ))
        })?;
        return Ok((stream, None));
    }
    let guard = AdbForward::open(&AdbOptions { adb: p.adb.clone(), serial: p.serial.clone() })?;
    let stream = TcpStream::connect(("127.0.0.1", guard.port())).map_err(|e| {
        ops::OpError::Msg(format!(
            "could not connect through adb to the phone ({e}). Is Orbo Link open with PC Link on, and USB debugging authorized?"
        ))
    })?;
    Ok((stream, Some(guard)))
}

fn paired_keys(store: &Store) -> Result<Vec<[u8; 32]>, CliError> {
    let peers = store.peer_keys()?;
    if peers.is_empty() {
        return Err(CliError::Op(ops::OpError::Msg(
            "no phone is paired yet; run `orbo-link pair` with Orbo Link open on the phone".into(),
        )));
    }
    Ok(peers)
}

fn cmd_pair(p: &Parsed) -> Result<(), CliError> {
    if !p.positional.is_empty() {
        return usage("pair takes no arguments");
    }
    let store = open_store(p)?;
    let state = load_identity(&store, p.name.as_deref())?;
    let (mut stream, _guard) = connect(p)?;
    let mut asked = false;
    let phone = ops::pair(&mut stream, &store, &state.identity, &state.name, |phone, sas| {
        if !asked {
            asked = true;
            println!("Phone: {} ({})", phone.name, phone.device_id());
        }
        println!("Code on this PC: {sas}");
        println!("Compare it with the code on the phone, then type the phone's code.");
        print!("Code from phone: ");
        let _ = io::stdout().flush();
        let mut line = String::new();
        match io::stdin().lock().read_line(&mut line) {
            Ok(0) | Err(_) => Ok(String::new()),
            Ok(_) => Ok(line.trim().to_string()),
        }
    })?;
    println!("Paired with {} ({}).", phone.name, phone.device_id());
    Ok(())
}

fn cmd_peers(p: &Parsed) -> Result<(), CliError> {
    if !p.positional.is_empty() {
        return usage("peers takes no arguments");
    }
    let store = open_store(p)?;
    let peers = store.load_peers()?;
    if peers.is_empty() {
        println!("No phones paired yet. Run `orbo-link pair` with Orbo Link open on the phone.");
    } else {
        for peer in &peers {
            println!("{}  {}   paired {}", peer.device_id().unwrap_or_default(), peer.name, date_string(peer.added));
        }
    }
    Ok(())
}

fn cmd_unpair(p: &Parsed) -> Result<(), CliError> {
    if p.positional.len() != 1 {
        return usage("unpair needs one argument: the phone's id or name");
    }
    let store = open_store(p)?;
    let peers = store.load_peers()?;
    let peer = find_peer(&peers, &p.positional[0]).map_err(|m| CliError::Op(ops::OpError::Msg(m)))?;
    let key = peer.public_key()?;
    let name = peer.name.clone();
    let id = peer.device_id().unwrap_or_default();
    if store.remove_peer(&key)? {
        println!("Unpaired {name} ({id}).");
    }
    Ok(())
}

fn cmd_status(p: &Parsed) -> Result<(), CliError> {
    if !p.positional.is_empty() {
        return usage("status takes no arguments");
    }
    let store = open_store(p)?;
    let state = load_identity(&store, p.name.as_deref())?;
    let peers = paired_keys(&store)?;
    let (stream, _guard) = connect(p)?;
    let st = ops::status(stream, &state.identity, &state.name, &peers)?;
    println!("Connected to {} ({})", st.name, st.device_id);
    println!("{} {} on {}", st.app, st.version, st.platform);
    Ok(())
}

fn cmd_push(p: &Parsed) -> Result<(), CliError> {
    let text = p.positional.join(" ");
    if text.is_empty() {
        return usage("push needs the text to send");
    }
    let store = open_store(p)?;
    let state = load_identity(&store, p.name.as_deref())?;
    let peers = paired_keys(&store)?;
    let (stream, _guard) = connect(p)?;
    let bytes = ops::push_text(stream, &state.identity, &state.name, &peers, &text)?;
    println!("Sent ({bytes} bytes).");
    Ok(())
}

fn cmd_send(p: &Parsed) -> Result<(), CliError> {
    if p.positional.len() != 1 {
        return usage("send needs exactly one file path");
    }
    let store = open_store(p)?;
    let state = load_identity(&store, p.name.as_deref())?;
    let peers = paired_keys(&store)?;
    let (stream, _guard) = connect(p)?;
    let report = ops::send_file(stream, &state.identity, &state.name, &peers, Path::new(&p.positional[0]))?;
    println!("Sent {} ({} bytes)", report.name, report.size);
    println!("SHA-256 {}", report.sha256);
    Ok(())
}

fn cmd_receive(p: &Parsed) -> Result<(), CliError> {
    if !p.positional.is_empty() {
        return usage("receive takes no arguments (use --out <dir>)");
    }
    let out_dir = p.out.clone().unwrap_or_else(|| PathBuf::from("."));
    std::fs::create_dir_all(&out_dir)
        .map_err(|e| CliError::Op(ops::OpError::Msg(format!("cannot create {}: {e}", out_dir.display()))))?;
    if !out_dir.is_dir() {
        return Err(CliError::Op(ops::OpError::Msg(format!("{} is not a directory", out_dir.display()))));
    }
    let store = open_store(p)?;
    let state = load_identity(&store, p.name.as_deref())?;
    let peers = paired_keys(&store)?;
    let timeout = p.timeout.map(Duration::from_secs).unwrap_or(DEFAULT_RECEIVE_TIMEOUT);
    let (stream, _guard) = connect(p)?;
    println!("Waiting for a file from the phone. In Orbo Link, tap \"Send a file to PC\".");
    let _ = io::stdout().flush();
    let file = ops::receive_file(stream, &state.identity, &state.name, &peers, &out_dir, timeout)?;
    println!("Received {} ({} bytes)", file.name, file.size);
    println!("Saved to {}", file.path.display());
    println!("SHA-256 {}", file.sha256);
    Ok(())
}

fn cmd_discover(p: &Parsed) -> Result<(), CliError> {
    if !p.positional.is_empty() {
        return usage("discover takes no arguments (use --timeout <seconds>)");
    }
    let secs = p.timeout.unwrap_or(3);
    let phones = lan::browse(Duration::from_secs(secs))?;
    if phones.is_empty() {
        println!(
            "No Orbo Link phones found on the local network (browsed for {secs} s). Make sure Orbo Link is open with PC Link on, and that the phone and this PC are on the same Wi-Fi/Ethernet network."
        );
        return Ok(());
    }
    for phone in phones {
        println!(
            "{}  {}  {}",
            phone.id.as_deref().unwrap_or("-"),
            phone.name,
            phone.addr
        );
    }
    Ok(())
}

fn run(p: &Parsed) -> Result<(), CliError> {
    match p.command.as_deref().unwrap_or("") {
        "pair" => cmd_pair(p),
        "peers" => cmd_peers(p),
        "unpair" => cmd_unpair(p),
        "status" => cmd_status(p),
        "push" => cmd_push(p),
        "send" => cmd_send(p),
        "receive" => cmd_receive(p),
        "discover" => cmd_discover(p),
        "help" => {
            print!("{}", help_text());
            Ok(())
        }
        other => usage(format!("unknown command: {other}")),
    }
}

fn main() -> ExitCode {
    let raw: Vec<String> = std::env::args().skip(1).collect();
    let parsed = match parse_args(&raw) {
        Ok(p) => p,
        Err(e) => {
            eprintln!("error: {e}\n\n{USAGE}");
            return ExitCode::from(2);
        }
    };
    if parsed.version {
        println!("orbo-link {VERSION}");
        return ExitCode::SUCCESS;
    }
    if parsed.help {
        print!("{}", help_text());
        return ExitCode::SUCCESS;
    }
    if parsed.command.is_none() {
        print!("{}", help_text());
        return ExitCode::SUCCESS;
    }
    match run(&parsed) {
        Ok(()) => ExitCode::SUCCESS,
        Err(CliError::Usage(m)) => {
            eprintln!("error: {m}\n\n{USAGE}");
            ExitCode::from(2)
        }
        Err(CliError::Op(e)) => {
            if ops::is_timeout(&e) {
                eprintln!(
                    "error: the phone did not answer in time. Check that Orbo Link is open with PC Link on, USB debugging is authorized, and the cable is connected."
                );
            } else {
                eprintln!("error: {e}");
            }
            ExitCode::from(1)
        }
    }
}
