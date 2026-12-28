//! The library sets process-wide output modes and writes to stdout. Keep it off the RPC stream.
use super::{valid_label, valid_name, Profile, Tool, INVALID};
use crate::catalog::account_path;
use aisw_core::{
    cli::{AddArgs, AddCredentialBackend, StatusArgs, UseArgs},
    commands,
    config::{AuthMethod, Config, ConfigStore},
    output,
    runtime::{self, OutputMode},
    types::Tool as Client,
};
use std::{env, io, path::Path};

const CLIENTS: [Client; 4] = [
    Client::Antigravity,
    Client::Codex,
    Client::Claude,
    Client::Gemini,
];

pub(super) fn client(id: &str) -> Result<Client, &'static str> {
    CLIENTS
        .into_iter()
        .find(|tool| tool.binary_name() == id)
        .ok_or(INVALID)
}

fn home() -> Result<std::path::PathBuf, &'static str> {
    let path = ConfigStore::aisw_home().map_err(|_| INVALID)?;
    if !path.is_absolute() || !runtime::user_home().is_some_and(|h| h.is_absolute()) {
        return Err(INVALID);
    }
    Ok(path)
}

fn list(home: &Path) -> Result<(), &'static str> {
    // ConfigStore::load initializes an empty store. Browsing must leave a new host untouched.
    let config = if home.join("config.json").try_exists().map_err(|_| INVALID)? {
        ConfigStore::new(home).load().map_err(|_| INVALID)?
    } else {
        Config::default()
    };
    let mut tools = Vec::new();
    for tool in CLIENTS {
        let id = tool.binary_name();
        let available = account_path(id).is_some();
        let saved = config.profiles_for(tool);
        if saved.len() > 128 {
            return Err(INVALID);
        }
        let active = config.active_for(tool);
        if active.is_some_and(|name| !saved.contains_key(name)) {
            return Err(INVALID);
        }
        if !available && saved.is_empty() {
            continue;
        }
        let mut profiles = Vec::new();
        for (name, meta) in saved {
            let label = meta.label.as_deref().unwrap_or_default();
            if !valid_name(name) || !valid_label(label) {
                return Err(INVALID);
            }
            profiles.push(Profile {
                name: name.clone(),
                label: label.into(),
                oauth: meta.auth_method == AuthMethod::OAuth,
            });
        }
        profiles.sort_unstable_by(|a, b| a.name.cmp(&b.name));
        tools.push(Tool {
            tool: id.into(),
            available,
            active: active.unwrap_or_default().into(),
            applied: false,
            profiles,
        });
    }
    serde_json::to_writer(io::stdout().lock(), &tools).map_err(|_| INVALID)
}

pub(crate) fn run_worker(args: &[String]) -> Result<(), &'static str> {
    let home = home()?;
    runtime::configure(true, false, OutputMode::Json);
    output::configure(true, false);
    match args {
        [op] if op == "list" => list(&home),
        [op] if op == "status" => {
            runtime::set_command("status");
            commands::status::run(
                StatusArgs {
                    tool: None,
                    search: None,
                    sort: None,
                    active_only: false,
                    context: false,
                    json: true,
                },
                &home,
            )
            .map_err(|_| INVALID)
        }
        [op, tool, name] if op == "use" && valid_name(name) => {
            runtime::set_command("use");
            commands::use_::run(
                UseArgs {
                    tool: Some(client(tool)?),
                    profile_name: Some(name.clone()),
                    state_mode: None,
                    emit_env: false,
                    all: false,
                    all_profile: None,
                    json: true,
                },
                &home,
            )
            .map_err(|_| INVALID)
        }
        [op, tool, name, label] if op == "import" => add(&home, tool, name, label, false),
        _ => Err(INVALID),
    }
}

fn add(home: &Path, id: &str, name: &str, label: &str, login: bool) -> Result<(), &'static str> {
    let tool = client(id)?;
    if tool == Client::Gemini || !valid_name(name) || !valid_label(label) || label.starts_with('-')
    {
        return Err(INVALID);
    }
    runtime::set_command("add");
    commands::add::run(
        AddArgs {
            tool,
            profile_name: name.into(),
            label: (!label.is_empty()).then(|| label.into()),
            api_key: None,
            api_key_stdin: false,
            from_env: false,
            credential_backend: Some(AddCredentialBackend::SystemKeyring),
            set_active: false,
            from_live: !login,
            yes: false,
            json: !login,
            progress_json: false,
        },
        home,
    )
    .map_err(|_| {
        "Could not save login. Check the host keyring and refresh AI accounts before retrying."
    })
}

pub(crate) fn terminal(args: &[String]) -> Result<(), String> {
    let [op, tool, name, label] = args else {
        return Err(INVALID.into());
    };
    if op != "login" {
        return Err(INVALID.into());
    }
    let path = account_path(client(tool)?.binary_name()).ok_or("No trusted login CLI found.")?;
    // Only the single-threaded PTY entry point changes its own environment.
    env::set_var("PATH", path);
    runtime::configure(false, true, OutputMode::Human);
    output::configure(true, true);
    add(&home()?, tool, name, label, true)?;
    println!("Return to AI accounts and refresh.");
    Ok(())
}
