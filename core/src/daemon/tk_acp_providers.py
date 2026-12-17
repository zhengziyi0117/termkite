"""Host-local ACP argv registry, shared verbatim by the SSH probe and daemon.

Only a provider ID crosses the wire. Neither probe results, project files, nor
session requests can supply an executable, arguments or environment variables.
"""
from __future__ import annotations

import json
import os
import re
import shutil
import stat
import sys
import zipfile  # Also check the daemon's zipapp prerequisite during the probe.


# Installed entry points only, based on the ACP registry v1 (see docs/ACP.md).
# No package runners, policy overrides, model defaults or registry downloads.
PRESETS = {
    "amp-acp": ("amp-acp",),
    "antigravity-acp": ("antigravity", "acp", "--process-per-session"),
    "auggie": ("auggie", "--acp"),
    "autohand": ("autohand", "--acp"),
    "bob": ("bob", "acp"),
    "claude-acp": ("claude-agent-acp",),
    "cline": ("cline", "--acp"),
    "codebuddy-code": ("codebuddy", "--acp"),
    "codex-acp": ("codex-acp",),
    "cortex-code": ("cortex", "acp", "serve"),
    "corust-agent": ("corust-agent-acp",),
    "crow-cli": ("crow-cli", "acp"),
    "deepagents": ("deepagents-acp",),
    "devin": ("devin", "acp"),
    "dimcode": ("dimcode", "acp"),
    "dirac": ("dirac", "--acp"),
    "factory-droid": ("droid", "exec", "--output-format", "acp-daemon"),
    "fast-agent": ("fast-agent-acp",),
    "gemini": ("gemini", "--acp"),
    "github-copilot-cli": ("copilot", "--acp"),
    "gitlab-duo": ("duo", "acp"),
    "glm-acp-agent": ("glm-acp-agent",),
    "goose": ("goose", "acp"),
    "grok-build": ("grok", "agent", "stdio"),
    "harn": ("harn", "serve", "acp"),
    "junie": ("junie", "--acp=true"),
    "kilo": ("kilo", "acp"),
    "kimchi": ("kimchi", "--mode", "acp"),
    "kimi": ("kimi", "acp"),
    "kiro": ("kiro-cli", "acp"),
    "minimax-code": ("code-acp", "acp"),
    "minion-code": ("mcode", "acp"),
    "mistral-vibe": ("vibe-acp",),
    "muse-code": ("muse", "acp"),
    "nova": ("nova", "acp"),
    "opencode": ("opencode", "acp"),
    "pi-acp": ("pi-acp",),
    "poolside": ("pool", "acp"),
    "qoder": ("qodercli", "--acp"),
    "qwen-code": ("qwen", "--acp"),
    "sigit": ("sigit",),
    "stakpak": ("stakpak", "acp"),
    "vtcode": ("vtcode", "acp"),
}
_PRESET_ENV = {
    "auggie": {"AUGMENT_DISABLE_AUTO_UPDATE": "1"},
    "factory-droid": {"DROID_DISABLE_AUTO_UPDATE": "true", "FACTORY_DROID_AUTO_UPDATE_ENABLED": "false"},
    "muse-code": {"MUSE_EXPERIMENTAL_ACP": "on"},
    "vtcode": {"VT_ACP_ENABLED": "1", "VT_ACP_ZED_ENABLED": "1"},
}
_ID = re.compile(r"[a-z0-9][a-z0-9._-]{0,47}")
_MAX_BYTES = 32768
_MAX_CUSTOM = 32
_CONFIG_ERROR = "请检查 ~/.config/termkite/acp.json 的格式和文件权限"
# Guard common configuration mistakes. This is not a sandbox: the remote
# account owner must still trust every executable and its arguments.
_RUNNERS = {"sh", "dash", "bash", "zsh", "fish", "env", "npx", "npm", "pnpm", "yarn",
            "bunx", "bun", "uv", "uvx", "pip", "pipx", "sudo", "doas", "su"}
_UNSAFE_ARGS = {"--force", "--yolo", "--auto-approve", "--allow-all", "--allow-all-tools",
                "--dangerously-skip-permissions", "--dangerously-bypass-approvals-and-sandbox"}


def is_provider(harness: str) -> bool:
    return harness.startswith("acp:") and bool(_ID.fullmatch(harness[4:]))


def _unique_keys(pairs):
    data = dict(pairs)
    if len(data) != len(pairs):
        raise ValueError(_CONFIG_ERROR)
    return data


def _custom_providers() -> dict:
    # Open only regular, user-owned files below private/non-writable directories.
    # dir_fd + O_NOFOLLOW avoids following project-controlled symlinks; NONBLOCK
    # prevents a fifo in place of the config file from hanging SSH discovery.
    flags = os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK
    fd = os.open(os.path.expanduser("~"), os.O_RDONLY | os.O_DIRECTORY)
    try:
        for name in (".config", "termkite", "acp.json"):
            directory = name != "acp.json"
            child = os.open(name, flags | (os.O_DIRECTORY if directory else 0), dir_fd=fd)
            os.close(fd)
            fd = child
            info = os.fstat(fd)
            if info.st_uid != os.getuid() or info.st_mode & 0o022:
                raise ValueError(_CONFIG_ERROR)
        if not stat.S_ISREG(info.st_mode) or info.st_size > _MAX_BYTES:
            raise ValueError(_CONFIG_ERROR)
        with os.fdopen(fd, "rb", closefd=False) as stream:
            raw = stream.read(_MAX_BYTES + 1)
    except FileNotFoundError:
        return {}
    finally:
        os.close(fd)
    if len(raw) > _MAX_BYTES:
        raise ValueError(_CONFIG_ERROR)
    data = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique_keys)
    if not isinstance(data, dict) or len(data) > _MAX_CUSTOM:
        raise ValueError(_CONFIG_ERROR)
    for key, argv in data.items():
        if (not _ID.fullmatch(key) or key in PRESETS or key in ("agy", "codex", "cursor", "claude")
                or not isinstance(argv, list) or not 1 <= len(argv) <= 32
                or any(not isinstance(arg, str) or len(arg) > 1024 or not arg.isprintable() for arg in argv)):
            raise ValueError(_CONFIG_ERROR)
        exe = argv[0]
        if (not (os.path.isabs(exe) or re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._+-]*", exe))
                or os.path.basename(exe).lower() in _RUNNERS
                or any(arg.partition("=")[0].lower() in _UNSAFE_ARGS for arg in argv[1:])):
            raise ValueError(_CONFIG_ERROR)
    return data


def _providers():
    try:
        return {**PRESETS, **_custom_providers()}, False
    except (OSError, ValueError, RecursionError):
        # Do not echo paths, argv, file contents or decoding errors to the phone.
        return PRESETS, True


def _search_path() -> str:
    return os.pathsep.join(p for p in os.get_exec_path() if os.path.isabs(p))


def provider_argv(harness: str):
    providers, invalid = _providers()
    argv = providers.get(harness[4:]) if is_provider(harness) else None
    if not argv:
        raise ValueError(_CONFIG_ERROR if invalid else "当前主机未配置此 ACP 客户端")
    exe = shutil.which(argv[0], path=_search_path())
    if not exe:
        raise ValueError("未找到 ACP 可执行文件，请在远端安装并刷新")
    return [exe, *argv[1:]]


def provider_env(harness: str):
    if not is_provider(harness):
        return None
    return {**os.environ, "PATH": _search_path(), **_PRESET_ENV.get(harness[4:], {})}


def probe():
    if sys.version_info < (3, 8):
        return
    providers, invalid = _providers()
    if invalid:
        print("TERMKITE_ACP_CONFIG_ERROR")
    path = _search_path()
    found = [key for key, argv in providers.items() if shutil.which(argv[0], path=path)]
    if found or any(shutil.which(exe, path=path) for exe in ("agy", "cursor-agent", "claude", "codex")):
        print("TERMKITE_AI_READY")
    for key in sorted(found):
        print("TERMKITE_ACP=acp:" + key)


if __name__ == "__main__":
    probe()
