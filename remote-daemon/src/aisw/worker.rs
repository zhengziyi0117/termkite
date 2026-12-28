//! The library sets process-wide output modes and writes to stdout. Keep it off the RPC stream.
use super::{valid_label, valid_name, vault, Profile, Tool, INVALID};
use crate::catalog::account_path;
use aisw_core::{
    auth::{antigravity, claude, codex},
    cli::{AddArgs, AddCredentialBackend, StatusArgs, UseArgs},
    commands,
    config::{AuthMethod, Config, ConfigStore},
    error::AiswError,
    output,
    profile::ProfileStore,
    runtime::{self, OutputMode},
    types::Tool as Client,
};
use serde_json::{json, Value};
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

// Only fixed failure codes can leave the worker. Library diagnostics can include account data.
fn failure(code: &'static str) -> Result<(), &'static str> {
    serde_json::to_writer(io::stdout().lock(), &json!({"failure":code})).map_err(|_| INVALID)
}

fn failure_code(error: &anyhow::Error, switching: bool) -> &'static str {
    match error.downcast_ref::<AiswError>() {
        Some(AiswError::ConfigLocked) => return "busy",
        Some(AiswError::ProfileAlreadyExists { .. } | AiswError::ProfileNotFound { .. }) => {
            return "changed"
        }
        Some(AiswError::KeyringUnavailable { .. } | AiswError::PermissionDenied { .. }) => {
            return "storage_unavailable"
        }
        Some(AiswError::UnsupportedCodexSharedChatgptAuthSwitch { .. }) => {
            return "unsupported_switch"
        }
        _ => (),
    }
    // aisw 0.3.14 has no typed errors for these cases.
    let message = error.to_string();
    if message.starts_with("no live credentials found")
        || message.starts_with("no live Antigravity credentials found")
    {
        "no_login"
    } else if message.contains(" OAuth profile for ") && message.contains(" already exists as '") {
        "already_saved"
    } else if message.contains("system keyring") || message.contains("Permission denied") {
        "storage_unavailable"
    } else if switching {
        "switch_failed"
    } else {
        "save_failed"
    }
}

fn check_login(tool: Client, user: &Path) -> Result<(), &'static str> {
    match tool {
        Client::Codex => {
            use codex::LiveAuthStorage::{Auto, File};
            if !matches!(
                codex::live_auth_storage(user).map_err(|_| "unreadable")?,
                None | Some(Auto | File)
            ) {
                return Err("unsupported_login");
            }
            let snapshot = codex::live_credentials_snapshot_for_import(user)
                .map_err(|_| "unreadable")?
                .ok_or("no_login")?;
            let data: Value = serde_json::from_slice(&snapshot.bytes).map_err(|_| "unreadable")?;
            if !data["OPENAI_API_KEY"].is_null() || !data["token"].is_null() {
                return Err("unsupported_login");
            }
            if !data
                .as_object()
                .is_some_and(|obj| obj.values().any(|v| !v.is_null()))
            {
                return Err("no_login");
            }
        }
        Client::Claude => {
            let snapshot = claude::live_credentials_snapshot_for_import(user)
                .map_err(|_| "unreadable")?
                .ok_or("no_login")?;
            if claude::classify_live_credentials(&snapshot.bytes) != Some(AuthMethod::OAuth) {
                return Err("unsupported_login");
            }
        }
        Client::Antigravity => {
            let snapshot = antigravity::live_credentials_snapshot_for_import(user)
                .map_err(|_| "unreadable")?
                .ok_or("no_login")?;
            if let Some(settings) = snapshot.settings {
                let data: Value = serde_json::from_slice(&settings).map_err(|_| "unreadable")?;
                if data["modelProvider"] == "gemini" {
                    return Err("unsupported_login");
                }
            }
        }
        _ => return Err("unsupported_login"),
    }
    Ok(())
}

fn verify_agy(home: &Path, name: &str) -> Result<bool, &'static str> {
    let config = ConfigStore::new(home).load().map_err(|_| INVALID)?;
    let tool = Client::Antigravity;
    let meta = config.profiles_for(tool).get(name).ok_or(INVALID)?;
    Ok(config.active_for(tool) == Some(name)
        && meta.auth_method == AuthMethod::OAuth
        && antigravity::live_state_matches(
            &ProfileStore::new(home),
            name,
            meta.auth_method,
            meta.credential_backend,
            &runtime::user_home().ok_or(INVALID)?,
        )
        .unwrap_or(false))
}

pub(crate) fn run_worker(args: &[String]) -> Result<(), &'static str> {
    let home = home()?;
    if matches!(args, [op, ..] if op == "use" || op == "status" || op == "verify-agy") {
        vault::install(&home, &runtime::user_home().ok_or(INVALID)?, None);
    }
    runtime::configure(true, false, OutputMode::Json);
    output::configure(true, false);
    match args {
        [op] if op == "list" => list(&home),
        [op, name] if op == "verify-agy" && valid_name(name) => {
            serde_json::to_writer(io::stdout().lock(), &verify_agy(&home, name)?)
                .map_err(|_| INVALID)
        }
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
            if vault::locked(&home, tool, name) {
                return failure("locked");
            }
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
            .or_else(|error| failure(failure_code(&error, true)))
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
    let user = runtime::user_home().ok_or(INVALID)?;
    if !login {
        if let Err(code) = check_login(tool, &user) {
            return failure(code);
        }
    }
    let protected = (!vault::system_ready()).then(|| format!("profile:{id}:{name}"));
    vault::install(home, &user, protected);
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
    .or_else(|error| if login {
        Err("Could not save login. Check the host storage permissions and refresh AI accounts before retrying.")
    } else {
        failure(failure_code(&error, false))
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
