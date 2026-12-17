from __future__ import annotations

import json
import os
import shutil
import time
from typing import Any, Dict, List, Optional, Tuple

from tk_acp_providers import is_provider


DAEMON_VERSION = 7
RING_CAPACITY = 2000
DEFAULT_ROOT = os.path.join(os.path.expanduser("~"), ".cache", "termkite", f"v{DAEMON_VERSION}")
KNOWN_CONTEXT_WINDOWS = (
    ("claude", 200_000),
    ("gemini", 1_000_000),
    ("gpt-5", 400_000),
    ("gpt-4", 128_000),
    ("o3", 200_000),
    ("o4", 200_000),
)


def now_ms() -> int:
    return int(time.time() * 1000)


def expand_cwd(raw: str) -> str:
    val = (raw or "").strip()
    if not val or val == "~":
        return os.path.expanduser("~")
    if val.startswith("~/"):
        return os.path.expanduser(val)
    return val


def project_dir(raw: str) -> str:
    path = expand_cwd(raw)
    if not os.path.isabs(path) or not os.path.isdir(path):
        raise ValueError(f"项目目录不可用: {path}")
    return os.path.normpath(path)


def normalize_harness(raw: str) -> str:
    low = (raw or "").strip().lower()
    if low.startswith("acp:"):
        if not is_provider(raw):
            raise ValueError("无效的 ACP 客户端标识")
        return raw
    head = low.split()[0].rsplit("/", 1)[-1] if low else ""
    if head in ("agy", "antigravity", "antigravity-cli"):
        return "agy"
    if head in ("cursor-agent", "cursor"):
        return "cursor"
    if head in ("codex", "codex-cli", "codex-raw") or low == "openai codex":
        return "codex"
    if head in ("claude", "claude-code", "claude_code") or low == "claude code":
        return "claude"
    raise ValueError(f"Unsupported harness: {raw}")


def display_agent_name(harness: str) -> str:
    if is_provider(harness):
        return harness  # Also used as agent_kind in the existing dashboard DTO.
    return {
        "agy": "Agy",
        "cursor": "Cursor",
        "codex": "Codex",
        "claude": "Claude",
    }.get(harness, harness.capitalize() if harness else "AI")


def infer_context_window(model: str, explicit: int = 0) -> int:
    if explicit > 0:
        return explicit
    low = (model or "").lower()
    for needle, win in KNOWN_CONTEXT_WINDOWS:
        if needle in low:
            return win
    return 0


def parse_context_token_size(raw: str) -> int:
    """Turn a Cursor context option such as ``256k`` or ``1m`` into a token count."""
    text = (raw or "").strip().lower().replace(",", "").replace(" ", "")
    if not text:
        return 0
    mult = 1
    if text.endswith("k"):
        mult = 1_000
        text = text[:-1]
    elif text.endswith("m"):
        mult = 1_000_000
        text = text[:-1]
    try:
        value = float(text)
    except ValueError:
        return 0
    if value <= 0:
        return 0
    return int(value * mult)


def truncate_text(s: str, limit: int = 12_000) -> str:
    if len(s) <= limit:
        return s
    return s[:limit] + "\n… (内容过长已截断)"


def summarize_args(obj: Any) -> str:
    if isinstance(obj, dict):
        for key in (
            "toolSummary",
            "CommandLine",
            "command",
            "cmd",
            "Path",
            "file_path",
            "path",
            "pattern",
            "query",
            "url",
            "description",
        ):
            val = obj.get(key)
            if isinstance(val, str) and val.strip():
                one = " ".join(val.strip().splitlines())
                return one[:72] + ("…" if len(one) > 72 else "")
    return ""


def format_detail(obj: Any) -> str:
    if obj is None:
        return ""
    if isinstance(obj, str):
        return truncate_text(obj.strip(), 12_000)
    if isinstance(obj, list):
        parts: List[str] = []
        for item in obj:
            if isinstance(item, dict) and isinstance(item.get("text"), str):
                if item["text"].strip():
                    parts.append(item["text"].strip())
            elif isinstance(item, str) and item.strip():
                parts.append(item.strip())
        if parts:
            return truncate_text("\n".join(parts), 12_000)
    if isinstance(obj, dict):
        lines: List[str] = []
        for k, v in obj.items():
            if v is None:
                continue
            txt = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
            txt = txt.strip()
            if not txt:
                continue
            bounded = truncate_text(txt, 4000)
            if "\n" in bounded:
                lines.append(f"{k}:\n{bounded}")
            else:
                lines.append(f"{k}: {bounded}")
        if lines:
            return truncate_text("\n".join(lines), 16_000)
    return truncate_text(json.dumps(obj, ensure_ascii=False, indent=2), 12_000)


def normalize_tool_status(raw: Any) -> str:
    low = str(raw or "").strip().lower()
    if low in ("running", "in_progress", "pending", "started"):
        return "running"
    if low in ("done", "completed", "ok", "success", "succeeded"):
        return "done"
    if low in ("error", "failed", "failure", "denied", "rejected", "cancelled", "canceled"):
        return "error"
    if low == "unknown":
        return "unknown"
    return "running" if not low else low


def _strip_recommended_prefix(label: str) -> Tuple[str, bool]:
    clean = label.strip()
    if clean.lower().startswith("(recommended)"):
        rest = clean[len("(recommended)"):].strip()
        return (rest or clean, True)
    return (clean, False)


def normalize_pending_question(
    request_id: str,
    harness: str,
    raw_questions: Any,
    title: str = "",
) -> Optional[Dict[str, Any]]:
    if not isinstance(raw_questions, list):
        return None
    items: List[Dict[str, Any]] = []
    for idx, q in enumerate(raw_questions):
        if not isinstance(q, dict):
            continue
        qtext = str(q.get("question") or "").strip()
        if not qtext:
            continue
        qid = str(q.get("id") or f"q{idx + 1}")
        header = str(q.get("header") or "").strip()
        norm_opts: List[Dict[str, Any]] = []
        raw_opts = q.get("options")
        if isinstance(raw_opts, list):
            for opt in raw_opts:
                if isinstance(opt, str):
                    lbl, rec = _strip_recommended_prefix(opt)
                    if lbl:
                        norm_opts.append({"label": lbl, "description": "", "recommended": rec})
                elif isinstance(opt, dict):
                    raw_lbl = str(opt.get("label") or opt.get("name") or "")
                    lbl, rec_prefix = _strip_recommended_prefix(raw_lbl)
                    if not lbl:
                        continue
                    desc = str(opt.get("description") or "").strip()
                    rec = bool(opt.get("recommended")) or rec_prefix
                    norm_opts.append({"label": lbl, "description": desc, "recommended": rec})
        multi_select = bool(
            q.get("is_multi_select") or q.get("multiSelect") or q.get("multi_select")
        )
        is_secret = bool(q.get("isSecret") or q.get("is_secret"))
        if harness == "codex":
            allow_other = bool(q.get("isOther") or q.get("is_other")) or len(norm_opts) == 0
        else:
            explicit_other = q.get("allow_other")
            if explicit_other is False and norm_opts:
                allow_other = False
            else:
                allow_other = True
        items.append(
            {
                "id": qid,
                "header": header,
                "question": qtext,
                "options": norm_opts,
                "multi_select": multi_select,
                "allow_other": allow_other,
                "is_secret": is_secret,
            }
        )
    if not items:
        return None
    return {
        "request_id": request_id,
        "harness": harness,
        "title": title or ("请回答以下问题" if len(items) > 1 else "请选择或输入回复"),
        "questions": items,
    }


def parse_question_answers(message: str, question_dto: Dict[str, Any]) -> Dict[str, List[str]]:
    try:
        payload = json.loads(message)
    except (TypeError, ValueError):
        return {}
    answers = payload.get("answers") if isinstance(payload, dict) else None
    if not isinstance(answers, dict):
        return {}
    result = {}
    for question in question_dto.get("questions", []):
        key = question["id"]
        values = answers.get(key)
        if not isinstance(values, list) or not all(isinstance(v, str) for v in values):
            return {}
        result[key] = [v.strip() for v in values if v.strip()]
        if not result[key]:
            return {}
    return result


def format_answers_for_prompt(answers_by_id: Dict[str, List[str]], question_dto: Dict[str, Any]) -> str:
    questions = question_dto.get("questions") or []
    if not questions:
        return ""
    if len(questions) == 1:
        qid = str(questions[0].get("id") or "")
        vals = [v.strip() for v in (answers_by_id.get(qid) or []) if v.strip()]
        return ", ".join(vals)
    lines: List[str] = []
    for idx, q in enumerate(questions):
        qid = str(q.get("id") or f"q{idx + 1}")
        vals = [v.strip() for v in (answers_by_id.get(qid) or []) if v.strip()]
        if vals:
            lines.append(f"Q{idx + 1}: {', '.join(vals)}")
    return "\n".join(lines)


def compute_tps(output_tokens: int, duration_ms: int) -> float:
    if output_tokens < 4 or duration_ms < 200 or duration_ms > 600_000:
        return 0.0
    return round(output_tokens / (duration_ms / 1000.0), 2)


def find_executable(names: Tuple[str, ...]) -> Optional[str]:
    extra = [
        "/usr/bin",
        "/usr/local/bin",
        "/opt/homebrew/bin",
        os.path.expanduser("~/.local/bin"),
        os.path.expanduser("~/.cargo/bin"),
        os.path.expanduser("~/bin"),
        os.path.expanduser("~/.nix-profile/bin"),
    ]
    path_env = os.environ.get("PATH", "")
    search_path = path_env + os.pathsep + os.pathsep.join(extra)
    for name in names:
        found = shutil.which(name, path=search_path)
        if found:
            return found
    return None
