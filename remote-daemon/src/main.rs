//! Rust host server. Offline detection must never launch providers or open listeners.
mod activities;
mod aisw;
mod api;
mod capture;
mod catalog;
mod claude;
mod codex;
mod loopback;
mod peers;
mod provider;
mod questions;
#[cfg(unix)]
mod retire;
mod session;
mod state;
#[cfg(unix)]
mod transport;
mod wire;
#[cfg(not(unix))]
compile_error!(
    "This preview requires Unix (private UDS + process groups). Windows is not implemented."
);
use state::{Hub, VERSION};
use std::{
    env,
    io::{self, BufReader},
    path::PathBuf,
    sync::{atomic::Ordering, Arc},
    thread,
    time::Duration,
};

const USAGE:&str = "termkite-daemon --probe | --stdio | --serve [--daemonize] | --rpc | --health | --retire-old | --subscribe [--since N] [--target ID] [--instance ID] [--root ABSOLUTE_PRIVATE_DIR]";
#[derive(Default)]
struct Args {
    mode: String,
    detach: bool,
    root: Option<PathBuf>,
    since: u64,
    target: Option<String>,
    instance: Option<String>,
}
impl Args {
    fn parse(args: impl IntoIterator<Item = String>) -> Result<Self, String> {
        let mut out = Self::default();
        let mut it = args.into_iter();
        while let Some(k) = it.next() {
            match k.as_str() {
                "--probe" | "--serve" | "--stdio" | "--rpc" | "--health" | "--retire-old"
                | "--subscribe"
                    if out.mode.is_empty() =>
                {
                    out.mode = k
                }
                "--daemonize" => out.detach = true,
                "--root" => out.root = Some(it.next().ok_or("--root needs path")?.into()),
                "--since" => {
                    out.since = it
                        .next()
                        .ok_or("--since needs seq")?
                        .parse()
                        .map_err(|_| "invalid --since")?
                }
                "--target" => out.target = Some(it.next().ok_or("--target needs id")?),
                "--instance" => out.instance = Some(it.next().ok_or("--instance needs id")?),
                _ => return Err(USAGE.into()),
            }
        }
        if out.mode.is_empty()
            || out.detach && out.mode != "--serve"
            || (out.since != 0 || out.target.is_some() || out.instance.is_some())
                && out.mode != "--subscribe"
        {
            return Err(USAGE.into());
        }
        Ok(out)
    }
}
fn tick_loop(hub: &Arc<Hub>) {
    let hub = Arc::downgrade(hub);
    thread::spawn(move || loop {
        thread::sleep(Duration::from_millis(200));
        let Some(hub) = hub.upgrade() else { break };
        if hub.stop.load(Ordering::Acquire) {
            break;
        }
        hub.tick();
    });
}
fn run() -> Result<(), String> {
    let args: Vec<_> = env::args().skip(1).collect();
    if args.first().is_some_and(|v| v == "--account-worker") {
        return aisw::run_worker(&args[1..]).map_err(String::from);
    }
    if args.first().is_some_and(|v| v == "--aisw-terminal") {
        let [action @ .., flag, root] = &args[1..] else {
            return Err(USAGE.into());
        };
        if flag != "--root" || !std::path::Path::new(root).is_absolute() {
            return Err(USAGE.into());
        }
        return aisw::terminal(action);
    }
    if args.first().is_some_and(|v| v == "--forward-loopback") {
        if !(args.len() == 2
            || args.len() == 4
                && args[2] == "--root"
                && std::path::Path::new(&args[3]).is_absolute())
        {
            return Err("invalid foreground loopback invocation".into());
        }
        let port = args[1]
            .parse::<u16>()
            .map_err(|_| "invalid loopback port")?;
        return loopback::serve(port).map_err(|e| e.to_string());
    }

    let args = Args::parse(env::args().skip(1))?;
    if args.mode == "--probe" {
        let (installed, acp_providers, invalid) = catalog::probe();
        let info = serde_json::json!({
            "implementation": "termkite-rust-preview", "version": VERSION,
            "installed": installed, "acp_providers": acp_providers, "acp_config_error": invalid
        });
        return wire::put(&mut io::stdout().lock(), &info).map_err(|e| e.to_string());
    }
    if args.mode == "--stdio" {
        let hub = Hub::new()?;
        tick_loop(&hub);
        let mut input = BufReader::new(io::stdin().lock());
        let mut out = io::stdout().lock();
        let result = (|| {
            while !hub.stop.load(Ordering::Acquire) {
                let Some(line) =
                    wire::frame(&mut input, wire::MAX_REQUEST).map_err(|e| e.to_string())?
                else {
                    break;
                };
                let reply = wire::dispatch(&hub, &line);
                let write_res = wire::put(&mut out, &reply);
                wire::after_reply(&hub, &reply);
                write_res.map_err(|e| e.to_string())?;
            }
            Ok(())
        })();
        hub.shutdown();
        return result;
    }
    #[cfg(unix)]
    {
        transport::run(args).map_err(|e| e.to_string())
    }
    #[cfg(not(unix))]
    {
        Err("persistent transport is Unix-only in this preview".into())
    }
}
fn main() {
    if let Err(e) = run() {
        eprintln!("termkite-daemon: {e}");
        std::process::exit(1);
    }
}
