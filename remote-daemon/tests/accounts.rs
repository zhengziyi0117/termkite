//! Only debug builds of the upstream library support a hermetic keyring.
#![cfg(all(target_os = "linux", debug_assertions))]

use serde_json::{json, Value};
use std::{
    fs,
    io::Write,
    os::unix::fs::PermissionsExt,
    process::{Command, Stdio},
};

#[test]
fn import_and_interactive_login_use_the_embedded_keyring_backend() {
    let tmp = tempfile::tempdir().unwrap();
    let home = tmp.path();
    let codex = home.join("codex");
    fs::write(
        &codex,
        r#"#!/bin/sh
[ "$1" = login ] || exit 1
printf '%s' '{"fixture":"second"}' > "$CODEX_HOME/auth.json"
"#,
    )
    .unwrap();
    fs::set_permissions(&codex, fs::Permissions::from_mode(0o700)).unwrap();
    let live = home.join(".codex");
    fs::create_dir(&live).unwrap();
    fs::write(
        live.join("config.toml"),
        "cli_auth_credentials_store = \"file\"\n",
    )
    .unwrap();
    fs::write(live.join("auth.json"), r#"{"fixture":"first"}"#).unwrap();
    let keyring = home.join("keyring");
    let daemon = || {
        let mut cmd = Command::new(env!("CARGO_BIN_EXE_termkite-daemon"));
        cmd.env_clear()
            .env("HOME", home)
            .env("PATH", home)
            .env("AISW_KEYRING_TEST_DIR", &keyring)
            .env("DBUS_SESSION_BUS_ADDRESS", "unix:path=/dev/null");
        cmd
    };
    let import = || {
        let mut child = daemon()
            .arg("--stdio")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .spawn()
            .unwrap();
        let req = json!({"jsonrpc":"2.0","id":1,"method":"daemon/aisw","params":{
            "action":"import","tool":"codex","name":"account-1","label":"First"
        }});
        writeln!(child.stdin.take().unwrap(), "{req}").unwrap();
        let out = child.wait_with_output().unwrap();
        assert!(out.status.success());
        let reply: Value = serde_json::from_slice(&out.stdout).unwrap();
        assert!(!reply.to_string().contains("fixture"));
        reply["result"]["state"].as_str().unwrap().to_owned()
    };
    // A broken keyring must never cause a fallback to a plaintext profile.
    fs::write(&keyring, "").unwrap();
    assert_eq!(import(), "save_failed");
    let profiles = home.join(".aisw/profiles/codex");
    assert!(!profiles.join("account-1/auth.json").exists());
    fs::remove_file(&keyring).unwrap();
    assert_eq!(import(), "saved");
    assert_eq!(import(), "changed");
    let login = daemon()
        .args([
            "--aisw-terminal",
            "login",
            "codex",
            "account-2",
            "Second",
            "--root",
        ])
        .arg(home)
        .output()
        .unwrap();
    assert!(login.status.success());
    let output = String::from_utf8(login.stdout).unwrap();
    assert!(output.contains("Return to AI accounts"));
    assert!(!output.contains("aisw use"));
    let data: Value =
        serde_json::from_slice(&fs::read(home.join(".aisw/config.json")).unwrap()).unwrap();
    assert_eq!(data["active"]["codex"], "account-1");
    assert_eq!(data["profiles"]["codex"]["account-2"]["label"], "Second");
    for id in ["account-1", "account-2"] {
        assert_eq!(
            data["profiles"]["codex"][id]["credential_backend"],
            "system_keyring"
        );
        assert!(!profiles.join(id).join("auth.json").exists());
    }
    assert!(!profiles.join("account-2/.oauth-capture").exists());
}
