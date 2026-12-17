"""ACP v1 normalization. No executable discovery or agent-specific RPCs."""
from __future__ import annotations

from datetime import datetime, timezone
import time


def supports(caps: dict, action: str) -> bool:
    session = caps.get("sessionCapabilities")
    return isinstance(session, dict) and isinstance(session.get(action), dict)


def config_choices(opt: dict):
    """Flatten select groups, preserving the agent's order and opaque values."""
    if opt.get("type", "select") != "select":
        return []
    result = []
    items = opt.get("options")
    for group in items if isinstance(items, list) else []:
        if not isinstance(group, dict):
            continue
        values = group["options"] if "group" in group and isinstance(group.get("options"), list) else [group]
        for item in values:
            if not isinstance(item, dict):
                continue
            value = item.get("value")
            if not isinstance(value, str) or not value.strip():
                continue
            name = str(item.get("name") or value).replace("\u200b", "").strip()
            result.append({"value": value, "name": name or value})
    return result


def config_by_category(options: list, category: str):
    return next((opt for opt in options if isinstance(opt, dict)
                 and (opt.get("category") or opt.get("id")) == category), None)


def _timestamp(item):
    try:
        stamp = datetime.fromisoformat(item["updated_at"].replace("Z", "+00:00"))
        return stamp if stamp.tzinfo else stamp.replace(tzinfo=timezone.utc)
    except ValueError:
        return datetime.min.replace(tzinfo=timezone.utc)


def project_history(call_rpc, cwd: str, *, strict: bool = True):
    """Ignore cross-project entries for registered providers, even if an agent ignored cwd."""
    result, seen, cursors = [], set(), set()
    params = {"cwd": cwd}
    deadline = time.monotonic() + 5.0
    for _ in range(4):  # Bound buggy/cyclic pagination and stay below the RPC deadline.
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise TimeoutError("ACP 会话列表超时")
        page = call_rpc("session/list", params, timeout=remaining)
        rows = page.get("sessions") if isinstance(page, dict) else None
        if not isinstance(rows, list):
            break
        for row in rows:
            if not isinstance(row, dict) or (strict and row.get("cwd") != cwd):
                continue
            sid = row.get("sessionId")
            if not isinstance(sid, str) or not sid.strip() or sid in seen:
                continue
            seen.add(sid)
            result.append({
                "id": sid, "title": str(row.get("title") or "未命名会话"), "cwd": str(row.get("cwd") or ""),
                "updated_at": str(row.get("updatedAt") or ""), "step_count": 0, "status": "history",
            })
        cursor = page.get("nextCursor")
        if len(result) >= 50 or not isinstance(cursor, str) or not cursor or cursor in cursors:
            break
        cursors.add(cursor)
        params = {"cwd": cwd, "cursor": cursor}
    return sorted(result, key=_timestamp, reverse=True)[:50]
