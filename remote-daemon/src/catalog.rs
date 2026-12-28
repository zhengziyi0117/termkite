//! Host-local ACP launch policy for the Unix daemon. Discovery only inspects files.
//! The client supplies a single provider ID, never arguments, executable, environment or config path.
use serde::{
    de::{self, MapAccess, Visitor},
    Deserialize, Deserializer,
};
use std::{
    collections::{BTreeMap, VecDeque},
    env,
    ffi::{CString, OsStr},
    fmt,
    fs::{self, File},
    io::{self, Read},
    os::unix::{
        ffi::OsStrExt,
        fs::MetadataExt,
        io::{AsRawFd, FromRawFd},
        process::CommandExt,
    },
    path::{Path, PathBuf},
    process::Command,
};

const INVALID: &str = "请检查 ~/.config/termkite/acp.json 的格式和文件权限";
const MISSING: &str = "未找到 ACP 可执行文件，请在远端安装并刷新";
const UNKNOWN: &str = "当前主机未配置此 ACP 客户端";
const LIMIT: usize = 32768;

// Match the installed argv snapshot in docs/ACP.md. One source for both probe and spawn.
const PRESETS: &[(&str, &[&str])] = &[
    ("amp-acp", &["amp-acp"]),
    (
        "antigravity-acp",
        &["antigravity", "acp", "--process-per-session"],
    ),
    ("auggie", &["auggie", "--acp"]),
    ("autohand", &["autohand", "--acp"]),
    ("bob", &["bob", "acp"]),
    ("claude-acp", &["claude-agent-acp"]),
    ("cline", &["cline", "--acp"]),
    ("codebuddy-code", &["codebuddy", "--acp"]),
    ("cortex-code", &["cortex", "acp", "serve"]),
    ("corust-agent", &["corust-agent-acp"]),
    ("crow-cli", &["crow-cli", "acp"]),
    ("deepagents", &["deepagents-acp"]),
    ("devin", &["devin", "acp"]),
    ("dimcode", &["dimcode", "acp"]),
    ("dirac", &["dirac", "--acp"]),
    (
        "factory-droid",
        &["droid", "exec", "--output-format", "acp-daemon"],
    ),
    ("fast-agent", &["fast-agent-acp"]),
    ("gemini", &["gemini", "--acp"]),
    ("github-copilot-cli", &["copilot", "--acp"]),
    ("gitlab-duo", &["duo", "acp"]),
    ("glm-acp-agent", &["glm-acp-agent"]),
    ("goose", &["goose", "acp"]),
    ("grok-build", &["grok", "agent", "stdio"]),
    ("harn", &["harn", "serve", "acp"]),
    ("junie", &["junie", "--acp=true"]),
    ("kilo", &["kilo", "acp"]),
    ("kimchi", &["kimchi", "--mode", "acp"]),
    ("kimi", &["kimi", "acp"]),
    ("kiro", &["kiro-cli", "acp"]),
    ("minimax-code", &["code-acp", "acp"]),
    ("minion-code", &["mcode", "acp"]),
    ("mistral-vibe", &["vibe-acp"]),
    ("muse-code", &["muse", "acp"]),
    ("nova", &["nova", "acp"]),
    ("opencode", &["opencode", "acp"]),
    ("pi-acp", &["pi-acp"]),
    ("poolside", &["pool", "acp"]),
    ("qoder", &["qodercli", "--acp"]),
    ("qwen-code", &["qwen", "--acp"]),
    ("sigit", &["sigit"]),
    ("stakpak", &["stakpak", "acp"]),
    ("vtcode", &["vtcode", "acp"]),
];

fn preset_env(id: &str) -> &'static [(&'static str, &'static str)] {
    match id {
        "auggie" => &[("AUGMENT_DISABLE_AUTO_UPDATE", "1")],
        "factory-droid" => &[
            ("DROID_DISABLE_AUTO_UPDATE", "true"),
            ("FACTORY_DROID_AUTO_UPDATE_ENABLED", "false"),
        ],
        "muse-code" => &[("MUSE_EXPERIMENTAL_ACP", "on")],
        "vtcode" => &[("VT_ACP_ENABLED", "1"), ("VT_ACP_ZED_ENABLED", "1")],
        _ => &[],
    }
}

const RUNNERS: &[&str] = &[
    "sh", "dash", "bash", "zsh", "fish", "env", "npx", "npm", "pnpm", "yarn", "bunx", "bun", "uv",
    "uvx", "pip", "pipx", "sudo", "doas", "su",
];
const UNSAFE: &[&str] = &[
    "--force",
    "--yolo",
    "--auto-approve",
    "--allow-all",
    "--allow-all-tools",
    "--dangerously-skip-permissions",
    "--dangerously-bypass-approvals-and-sandbox",
];

pub fn supports_yolo_flag(harness: &str) -> bool {
    matches!(harness, "agy" | "cursor")
}
fn valid_id(s: &str) -> bool {
    let alpha = |b: u8| b.is_ascii_lowercase() || b.is_ascii_digit();
    !s.is_empty()
        && s.len() <= 48
        && alpha(s.as_bytes()[0])
        && s.bytes().all(|b| alpha(b) || b"._-".contains(&b))
}
pub fn is_provider(harness: &str) -> bool {
    harness.strip_prefix("acp:").is_some_and(valid_id)
}
fn blocked_runner(path: &Path) -> bool {
    path.file_name()
        .and_then(OsStr::to_str)
        .is_some_and(|s| RUNNERS.iter().any(|r| s.eq_ignore_ascii_case(r)))
}
// Rust's conservative printable set, with common Latin and Japanese combining
// marks (important for decomposed macOS filenames). Never permit bidi controls.
fn printable(c: char) -> bool {
    if c.is_ascii() {
        return !c.is_ascii_control();
    }
    matches!(c, '\u{0300}'..='\u{036f}' | '\u{3099}' | '\u{309a}')
        || (!c.is_whitespace() && !c.is_control() && c.escape_debug().next() == Some(c))
}
fn valid_entry(id: &str, argv: &[String]) -> bool {
    if !valid_id(id)
        || matches!(id, "codex" | "codex-acp" | "agy" | "cursor" | "claude")
        || PRESETS.iter().any(|&(name, _)| name == id)
        || !(1..=32).contains(&argv.len())
    {
        return false;
    }
    if argv
        .iter()
        .any(|arg| arg.chars().count() > 1024 || !arg.chars().all(printable))
    {
        return false;
    }
    let exe = &argv[0];
    let simple = exe
        .as_bytes()
        .first()
        .is_some_and(u8::is_ascii_alphanumeric)
        && exe
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"._+-".contains(&b));
    (Path::new(exe).is_absolute() || simple)
        && !blocked_runner(Path::new(exe))
        && !argv[1..].iter().any(|arg| {
            UNSAFE
                .iter()
                .any(|flag| arg.split('=').next().unwrap().eq_ignore_ascii_case(flag))
        })
}

// serde_json::Value would silently keep only the last duplicate. Reject the whole custom catalog.
#[derive(Default)]
struct Custom(BTreeMap<String, Vec<String>>);
impl<'de> Deserialize<'de> for Custom {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        struct Entries;
        impl<'de> Visitor<'de> for Entries {
            type Value = Custom;
            fn expecting(&self, f: &mut fmt::Formatter) -> fmt::Result {
                f.write_str("ACP provider map")
            }
            fn visit_map<M: MapAccess<'de>>(self, mut map: M) -> Result<Custom, M::Error> {
                let mut out = Custom::default();
                while let Some(key) = map.next_key::<String>()? {
                    if out.0.len() >= 32 || out.0.contains_key(&key) {
                        return Err(de::Error::custom(INVALID));
                    }
                    let argv = map.next_value::<Vec<String>>()?;
                    if !valid_entry(&key, &argv) {
                        return Err(de::Error::custom(INVALID));
                    }
                    out.0.insert(key, argv);
                }
                Ok(out)
            }
        }
        d.deserialize_map(Entries)
    }
}
fn uid() -> u32 {
    // SAFETY: getuid has no arguments or preconditions.
    unsafe { libc::getuid() }
}
fn invalid() -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, INVALID)
}

fn read_custom(home: &Path) -> io::Result<Custom> {
    if !home.is_absolute() {
        return Err(invalid());
    }
    let user = uid();
    let mut parent = File::open(home)?;
    let home_meta = parent.metadata()?;
    if !home_meta.is_dir() || home_meta.uid() != user || home_meta.mode() & 0o022 != 0 {
        return Err(invalid());
    }
    for (name, directory) in [(".config", true), ("termkite", true), ("acp.json", false)] {
        let name = CString::new(name).unwrap();
        let flags = libc::O_RDONLY
            | libc::O_NOFOLLOW
            | libc::O_NONBLOCK
            | libc::O_CLOEXEC
            | if directory { libc::O_DIRECTORY } else { 0 };
        // SAFETY: parent and name stay alive across openat. We take ownership of a successful new fd.
        let fd = unsafe { libc::openat(parent.as_raw_fd(), name.as_ptr(), flags) };
        if fd < 0 {
            let e = io::Error::last_os_error();
            return if e.kind() == io::ErrorKind::NotFound {
                Ok(Custom::default())
            } else {
                Err(e)
            };
        }
        parent = unsafe { File::from_raw_fd(fd) };
        let info = parent.metadata()?;
        if info.uid() != user
            || info.mode() & 0o022 != 0
            || (directory && !info.is_dir())
            || (!directory && (!info.is_file() || info.len() > LIMIT as u64))
        {
            return Err(invalid());
        }
    }
    let mut bytes = Vec::new();
    parent.take((LIMIT + 1) as u64).read_to_end(&mut bytes)?;
    if bytes.len() > LIMIT {
        return Err(invalid());
    }
    serde_json::from_slice(&bytes).map_err(|_| invalid())
}

// Resolve each link component under trusted ownership before use. Return the canonical
// executable/directory, not a mutable original lookup path. Root-owned sticky ancestors
// such as /tmp may contain a trusted private subdirectory, but are never PATH entries.
fn checked_path(input: &Path, want_dir: bool) -> Option<PathBuf> {
    if !input.is_absolute() {
        return None;
    }
    let uid = uid();
    let mut left: VecDeque<_> = input
        .components()
        .map(|x| x.as_os_str().to_owned())
        .collect();
    let mut path = PathBuf::from("/");
    let mut links = 0;
    while let Some(part) = left.pop_front() {
        if part == OsStr::new("/") {
            path = "/".into();
            continue;
        }
        if part == OsStr::new(".") {
            continue;
        }
        if part == OsStr::new("..") {
            path.pop();
            continue;
        }
        path.push(part);
        let m = fs::symlink_metadata(&path).ok()?;
        if m.uid() != 0 && m.uid() != uid {
            return None;
        }
        if m.file_type().is_symlink() {
            links += 1;
            if links > 40 {
                return None;
            }
            let to = fs::read_link(&path).ok()?;
            path.pop();
            for p in to.components().rev() {
                left.push_front(p.as_os_str().to_owned());
            }
            continue;
        }
        let sticky_parent =
            !left.is_empty() && m.is_dir() && m.uid() == 0 && m.mode() & 0o1000 != 0;
        if (m.mode() & 0o022 != 0 && !sticky_parent) || (!left.is_empty() && !m.is_dir()) {
            return None;
        }
    }
    let m = fs::metadata(&path).ok()?;
    if (m.uid() != 0 && m.uid() != uid) || m.mode() & 0o022 != 0 {
        return None;
    }
    if want_dir {
        return m.is_dir().then_some(path);
    }
    if !m.is_file() || m.mode() & 0o6000 != 0 {
        return None;
    }
    let c = CString::new(path.as_os_str().as_bytes()).ok()?;
    // SAFETY: c is a valid null-terminated path for this call.
    (unsafe { libc::access(c.as_ptr(), libc::X_OK) } == 0).then_some(path)
}

struct Catalog {
    custom: Custom,
    invalid: bool,
    path: Vec<PathBuf>,
}
impl Catalog {
    fn local(native: bool) -> Self {
        let home = env::var_os("HOME").map(PathBuf::from);
        let raw_path = env::var_os("PATH").unwrap_or_else(|| "/bin:/usr/bin".into());
        let mut dirs: Vec<_> = env::split_paths(&raw_path).collect();
        if native {
            dirs.extend(["/usr/bin", "/usr/local/bin", "/opt/homebrew/bin"].map(PathBuf::from));
            if let Some(ref home) = home {
                dirs.extend(
                    [".local/bin", ".cargo/bin", "bin", ".nix-profile/bin"].map(|d| home.join(d)),
                );
            }
        }
        if native {
            Self::from_entries(Ok(Custom::default()), dirs)
        } else {
            Self::load(home.as_deref(), dirs)
        }
    }
    fn load(home: Option<&Path>, dirs: Vec<PathBuf>) -> Self {
        Self::from_entries(home.ok_or_else(invalid).and_then(read_custom), dirs)
    }
    fn from_entries(entries: io::Result<Custom>, dirs: Vec<PathBuf>) -> Self {
        let invalid = entries.is_err();
        let mut path = Vec::new();
        for dir in dirs {
            if let Some(p) = checked_path(&dir, true) {
                if !path.contains(&p) {
                    path.push(p);
                }
            }
        }
        Self {
            custom: entries.unwrap_or_default(),
            invalid,
            path,
        }
    }
    fn entry<'a>(&'a self, id: &str) -> Option<Vec<&'a str>> {
        PRESETS
            .iter()
            .find(|(k, _)| *k == id)
            .map(|(_, a)| a.to_vec())
            .or_else(|| {
                self.custom
                    .0
                    .get(id)
                    .map(|a| a.iter().map(String::as_str).collect())
            })
    }
    fn installed(&self, exe: &str) -> Option<(PathBuf, PathBuf)> {
        let resolve = |p: PathBuf| {
            fs::symlink_metadata(&p).ok()?;
            // A direct child of a writable sticky folder is not an installation.
            checked_path(p.parent()?, true)?;
            let target = checked_path(&p, false)?;
            if blocked_runner(&target) {
                None
            } else {
                Some((target, p))
            }
        };
        if Path::new(exe).is_absolute() {
            return resolve(PathBuf::from(exe));
        }
        self.path.iter().find_map(|p| resolve(p.join(exe)))
    }
    fn command(&self, harness: &str, yolo: bool) -> Result<Command, String> {
        let (id, names, args): (&str, Vec<&str>, Vec<&str>) = match harness {
            "agy" => (
                "agy",
                vec!["agy", "antigravity"],
                if yolo {
                    vec!["acp", "--stdio", "--dangerously-skip-permissions"]
                } else {
                    vec!["acp", "--stdio"]
                },
            ),
            "cursor" => (
                "cursor",
                vec!["cursor-agent", "agent"],
                if yolo {
                    vec!["--force", "acp"]
                } else {
                    vec!["acp"]
                },
            ),
            _ if is_provider(harness) => {
                if yolo {
                    return Err("unsupported launch options for provider".into());
                }
                let id = &harness[4..];
                let argv = self
                    .entry(id)
                    .ok_or(if self.invalid { INVALID } else { UNKNOWN })?;
                (id, vec![argv[0]], argv[1..].to_vec())
            }
            _ => return Err(UNKNOWN.into()),
        };
        let mut cmd = self.base_command(&names).ok_or(MISSING)?;
        cmd.args(args).envs(preset_env(id).iter().copied());
        Ok(cmd)
    }
    fn base_command(&self, names: &[&str]) -> Option<Command> {
        let (exe, invocation) = names.iter().find_map(|name| self.installed(name))?;
        let mut cmd = Command::new(exe);
        // Preserve the installed alias for multicall programs; never parse argv as a shell command.
        cmd.arg0(invocation)
            .env("PATH", env::join_paths(&self.path).ok()?);
        Some(cmd)
    }
    /// Shared host executable policy only; the native adapters own their own protocol and argv.
    fn native_command(&self, name: &str) -> Result<Command, String> {
        let (aliases, missing): (&[&str], &str) = match name {
            "codex" => (&["codex"], "未找到可信的 Codex 可执行文件"),
            "claude" => (&["claude", "claude-code"], "未找到可信的 Claude 可执行文件"),
            _ => return Err("未知原生客户端".into()),
        };
        self.base_command(aliases).ok_or_else(|| missing.into())
    }
    fn discover(&self) -> Vec<String> {
        let mut found: Vec<_> = PRESETS
            .iter()
            .map(|(k, _)| *k)
            .chain(self.custom.0.keys().map(String::as_str))
            .filter(|k| {
                self.entry(k)
                    .is_some_and(|a| self.installed(a[0]).is_some())
            })
            .map(|k| format!("acp:{k}"))
            .collect();
        found.sort_unstable();
        found
    }
}
pub fn command_with_yolo(harness: &str, yolo: bool) -> Result<Command, String> {
    Catalog::local(matches!(harness, "agy" | "cursor")).command(harness, yolo)
}
pub(crate) fn native_command(name: &str) -> Result<Command, String> {
    Catalog::local(true).native_command(name)
}
pub fn discover() -> (Vec<String>, bool) {
    let catalog = Catalog::local(false);
    (catalog.discover(), catalog.invalid)
}

/// Host-level offline handshake; constructing a Command does not run it.
pub(crate) fn probe() -> (Vec<&'static str>, Vec<String>, bool) {
    let native = Catalog::local(true);
    let mut found = Vec::new();
    for harness in ["codex", "claude", "agy", "cursor"] {
        let command = match harness {
            "codex" | "claude" => native.native_command(harness),
            _ => native.command(harness, false),
        };
        if command.is_ok() {
            found.push(harness);
        }
    }
    let (acp, invalid) = discover();
    (found, acp, invalid)
}

pub(crate) enum Aisw {
    Ready(Command),
    Installable(Command),
    Missing,
    Unsafe,
}

/// Query, switching and foreground login must all use the same trusted search path.
pub(crate) fn aisw() -> Aisw {
    let mut catalog = Catalog::local(true);
    let mut blocked = false;
    for key in ["CARGO_INSTALL_ROOT", "CARGO_HOME"] {
        let Some(root) = env::var_os(key).map(PathBuf::from) else {
            continue;
        };
        let bin = root.join("bin");
        if !bin.is_absolute() {
            continue;
        }
        if let Some(path) = checked_path(&bin, true).filter(|p| env::join_paths([p]).is_ok()) {
            if !catalog.path.contains(&path) {
                catalog.path.push(path);
            }
        } else if bin.join("aisw").symlink_metadata().is_ok() {
            blocked = true;
        }
    }
    if let Some(cmd) = catalog.base_command(&["aisw"]) {
        return Aisw::Ready(cmd);
    }
    if blocked
        || catalog
            .path
            .iter()
            .any(|p| p.join("aisw").symlink_metadata().is_ok())
    {
        return Aisw::Unsafe;
    }
    let Some(home) = env::var_os("HOME").map(PathBuf::from) else {
        return Aisw::Missing;
    };
    let root = home.join(".cargo");
    if checked_path(&home, true).is_none()
        || [&root, &root.join("bin")]
            .iter()
            .any(|p| p.symlink_metadata().is_ok() && checked_path(p, true).is_none())
    {
        return Aisw::Unsafe;
    }
    let Some(mut cargo) = catalog.base_command(&["cargo"]) else {
        return Aisw::Missing;
    };
    // Use a known per-user destination, even when the interactive shell has another install.root.
    cargo
        .current_dir(home)
        .args([
            "install",
            "aisw",
            "--version",
            "0.3.14",
            "--locked",
            "--root",
        ])
        .arg(root);
    Aisw::Installable(cargo)
}

/// Fixed inventory tool only. ACP configuration cannot supply the binary or args.
pub(crate) fn tailscale_command() -> Result<Command, String> {
    Catalog::local(true)
        .base_command(&["tailscale"])
        .ok_or_else(|| "Tailscale CLI unavailable".into())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{
        os::unix::fs::{symlink, DirBuilderExt, PermissionsExt},
        sync::atomic::{AtomicUsize, Ordering},
    };
    static NEXT: AtomicUsize = AtomicUsize::new(0);
    struct Fixture(PathBuf);
    impl Fixture {
        fn new() -> Self {
            let base = env::temp_dir().canonicalize().unwrap();
            let path = loop {
                let p = base.join(format!(
                    "termkite-catalog-{}-{}",
                    std::process::id(),
                    NEXT.fetch_add(1, Ordering::Relaxed)
                ));
                match fs::DirBuilder::new().mode(0o700).create(&p) {
                    Ok(()) => break p,
                    Err(e) if e.kind() == io::ErrorKind::AlreadyExists => continue,
                    Err(e) => panic!("{e}"),
                }
            };
            let f = Self(path);
            fs::create_dir_all(f.config().parent().unwrap()).unwrap();
            fs::create_dir(f.bin()).unwrap();
            f
        }
        fn config(&self) -> PathBuf {
            self.0.join(".config/termkite/acp.json")
        }
        fn bin(&self) -> PathBuf {
            self.0.join("bin")
        }
        fn write(&self, raw: &[u8]) {
            fs::write(self.config(), raw).unwrap();
        }
        fn catalog(&self) -> Catalog {
            Catalog::load(Some(&self.0), vec![".".into(), self.bin()])
        }
        fn exe(&self, name: &str) {
            // Empty fixture deliberately cannot implement ACP. Discovery is not a handshake.
            let p = self.bin().join(name);
            fs::write(&p, []).unwrap();
            fs::set_permissions(p, fs::Permissions::from_mode(0o700)).unwrap();
        }
    }
    impl Drop for Fixture {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    #[test]
    fn native_routing_and_trusted_presets() {
        let f = Fixture::new();
        assert_eq!(PRESETS.len(), 42);
        f.exe("codex-acp");
        let mut all = std::collections::BTreeSet::new();
        for (id, argv) in PRESETS {
            assert!(all.insert(*id) && valid_id(id));
            assert!(!blocked_runner(Path::new(argv[0])));
            f.exe(argv[0]);
        }
        let c = f.catalog();
        assert_eq!(c.discover().len(), PRESETS.len());
        for (id, argv) in PRESETS {
            let cmd = c.command(&format!("acp:{id}"), false).unwrap();
            assert_eq!(Path::new(cmd.get_program()), f.bin().join(argv[0]));
            assert_eq!(cmd.get_args().collect::<Vec<_>>(), &argv[1..]);
        }
        assert!(c.command("codex", false).is_err());
        assert!(c.command("acp:codex", false).is_err());
        assert!(c.command("acp:codex-acp", false).is_err());
        assert!(c.command("acp:gemini", true).is_err());
        let cmd = c.command("acp:auggie", false).unwrap();
        assert!(cmd
            .get_envs()
            .any(|(k, v)| k == "AUGMENT_DISABLE_AUTO_UPDATE" && v == Some(OsStr::new("1"))));
    }

    #[test]
    fn printable_multilingual_arguments_accept_combining_marks() {
        for c in "中日éñ😀e\u{301}'\x22\x5c ".chars() {
            assert!(printable(c), "{c:?}");
        }
        for c in "\n\0\u{a0}\u{202e}\u{2069}\u{e000}\u{fffe}".chars() {
            assert!(!printable(c), "{c:?}");
        }
    }

    #[test]
    fn native_routes_use_only_fixed_aliases_and_trusted_absolute_path() {
        let f = Fixture::new();
        for name in ["codex", "claude-code", "agy", "cursor-agent"] {
            f.exe(name);
        }
        let c = f.catalog(); // only fixture bin is an absolute PATH element
        for (name, expected) in [("codex", "codex"), ("claude", "claude-code")] {
            let cmd = c.native_command(name).unwrap();
            assert_eq!(Path::new(cmd.get_program()), f.bin().join(expected));
            assert_eq!(cmd.get_args().count(), 0);
            assert!(cmd
                .get_envs()
                .any(|(k, v)| k == "PATH" && v == Some(f.bin().as_os_str())));
        }
        f.exe("claude");
        assert_eq!(
            Path::new(c.native_command("claude").unwrap().get_program()),
            f.bin().join("claude")
        );
        assert!(c.native_command("acp:codex-acp").is_err());
        assert!(c.native_command("/bin/sh").is_err());
        assert_eq!(
            c.command("agy", false)
                .unwrap()
                .get_args()
                .collect::<Vec<_>>(),
            ["acp", "--stdio"]
        );
        assert_eq!(
            c.command("agy", true)
                .unwrap()
                .get_args()
                .collect::<Vec<_>>(),
            ["acp", "--stdio", "--dangerously-skip-permissions"]
        );
        assert_eq!(
            c.command("cursor", false)
                .unwrap()
                .get_args()
                .collect::<Vec<_>>(),
            ["acp"]
        );
        assert_eq!(
            c.command("cursor", true)
                .unwrap()
                .get_args()
                .collect::<Vec<_>>(),
            ["--force", "acp"]
        );
    }

    #[test]
    fn discovery_keeps_only_ids_and_launch_keeps_literal_argv() {
        let f = Fixture::new();
        f.exe("mock-agent");
        let first = br#"{"my-agent":["mock-agent","$(literal)","with spaces","--stdio"]}"#;
        f.write(first);
        let c = f.catalog();
        assert!(!c.invalid);
        assert_eq!(c.discover(), ["acp:my-agent"]);
        let cmd = c.command("acp:my-agent", false).unwrap();
        assert_eq!(
            cmd.get_args().collect::<Vec<_>>(),
            ["$(literal)", "with spaces", "--stdio"]
        );
        // Launch sees a fresh disk snapshot; the phone cannot supply stale executable or argv.
        f.write(br#"{"my-agent":["missing"]}"#);
        assert_eq!(
            f.catalog().command("acp:my-agent", false).unwrap_err(),
            MISSING
        );
    }

    #[test]
    fn bad_custom_config_fails_closed_but_presets_survive() {
        let f = Fixture::new();
        f.exe("gemini");
        for json in [
            r#"{"x":["a"],"x":["b"]}"#,
            r#"{"x":["sh"]}"#,
            r#"{"x":["/usr/bin/npx"]}"#,
            r#"{"x":["agent","--FORCE=true"]}"#,
            r#"{"x":["./agent"]}"#,
            r#"{"X":["agent"]}"#,
            r#"{"codex":["agent"]}"#,
            r#"{"agy":["agent"]}"#,
            r#"{"cursor":["agent"]}"#,
            r#"{"claude":["agent"]}"#,
            r#"{"gemini":["agent"]}"#,
            r#"{"x":["agent","\u0000"]}"#,
            r#"{"x":["agent","\u202e"]}"#,
            r#"{"x":[]}"#,
            r#"{"x":["agent"],"y":{}}"#,
            "[]",
        ] {
            f.write(json.as_bytes());
            let c = f.catalog();
            assert!(c.invalid, "{json}");
            assert_eq!(c.discover(), ["acp:gemini"]);
            assert_eq!(c.command("acp:x", false).unwrap_err(), INVALID);
        }
        f.write(&vec![b' '; LIMIT + 1]);
        assert!(f.catalog().invalid);
        f.write(&[0xff]);
        assert!(f.catalog().invalid);
        let argv = serde_json::json!({"x": vec!["a";33]});
        f.write(argv.to_string().as_bytes());
        assert!(f.catalog().invalid);
        let many: BTreeMap<_, _> = (0..33).map(|n| (format!("x{n}"), vec!["agent"])).collect();
        f.write(&serde_json::to_vec(&many).unwrap());
        assert!(f.catalog().invalid);
    }

    #[test]
    fn unsafe_config_paths_never_block_or_follow_links() {
        let f = Fixture::new();
        f.write(b"{}");
        for p in [
            f.config(),
            f.config().parent().unwrap().to_owned(),
            f.0.join(".config"),
        ] {
            let before = fs::metadata(&p).unwrap().permissions();
            fs::set_permissions(&p, fs::Permissions::from_mode(0o777)).unwrap();
            assert!(f.catalog().invalid);
            fs::set_permissions(&p, before).unwrap();
        }
        let saved = f.0.join("saved");
        fs::rename(f.config(), &saved).unwrap();
        symlink(&saved, f.config()).unwrap();
        assert!(f.catalog().invalid);
        fs::remove_file(f.config()).unwrap();
        let fifo = CString::new(f.config().as_os_str().as_bytes()).unwrap();
        // SAFETY: fixture path is a valid, unique path owned by this test.
        assert_eq!(unsafe { libc::mkfifo(fifo.as_ptr(), 0o600) }, 0);
        assert!(f.catalog().invalid);
    }

    #[test]
    fn unsafe_executable_and_search_paths_not_offered() {
        let f = Fixture::new();
        f.exe("trusted");
        let alias = f.bin().join("provider");
        symlink("trusted", &alias).unwrap();
        f.write(br#"{"ok":["provider"]}"#);
        assert_eq!(f.catalog().discover(), ["acp:ok"]);
        assert_eq!(f.catalog().path, [f.bin()]);
        fs::set_permissions(f.bin().join("trusted"), fs::Permissions::from_mode(0o666)).unwrap();
        assert!(f.catalog().discover().is_empty());
        f.exe("trusted");
        fs::set_permissions(f.bin(), fs::Permissions::from_mode(0o777)).unwrap();
        assert!(f.catalog().path.is_empty());
        fs::set_permissions(f.bin(), fs::Permissions::from_mode(0o700)).unwrap();
        f.exe("bash");
        fs::remove_file(&alias).unwrap();
        symlink("bash", &alias).unwrap();
        assert!(f.catalog().discover().is_empty());
    }
}
