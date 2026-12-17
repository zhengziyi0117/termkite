from __future__ import annotations

import collections
import fcntl
import json
import os
import select
import signal
import socket
import subprocess
import threading
import uuid
from typing import Any, Dict, List, Optional
from tk_common import (
    DAEMON_VERSION,
    RING_CAPACITY,
    display_agent_name,
    project_dir,
    normalize_harness,
    now_ms,
    parse_question_answers,
)
from tk_session import ManagedSession
from tk_acp import AcpHarnessAdapter
from tk_acp_providers import is_provider
from tk_codex import CodexAppServerAdapter
from tk_claude import ClaudeStreamAdapter


class ClientSubscriber:
    """Thread-safe socket client with atomic replay + live broadcast ordering."""

    def __init__(self, conn: socket.socket):
        self.conn = conn
        self.write_lock = threading.Lock()
        self.last_sent_seq = 0
        self.target_filter: Optional[str] = None
        self.closed = False

    def send_json_unlocked(self, payload: Dict[str, Any]) -> None:
        raw = (json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        self.conn.sendall(raw)

    def send_event(self, event: Dict[str, Any]) -> bool:
        if self.closed:
            return False
        if self.target_filter and event.get("target_id") not in (None, "", self.target_filter):
            return True
        seq = int(event.get("seq", 0))
        with self.write_lock:
            if self.closed:
                return False
            if seq > 0 and seq <= self.last_sent_seq:
                return True
            try:
                self.send_json_unlocked(event)
                if seq > self.last_sent_seq:
                    self.last_sent_seq = seq
                return True
            except OSError:
                self.closed = True
                return False


class TermKiteDaemon:
    """Central remote Unix-socket daemon hosting all active harness sessions."""

    def __init__(self, root_dir: str):
        self.root_dir = root_dir
        self.sock_path = os.path.join(root_dir, "daemon.sock")
        self.pid_path = os.path.join(root_dir, "daemon.pid")
        self.lock_path = os.path.join(root_dir, "daemon.lock")

        self._lock = threading.RLock()
        self._seq = 0
        self._ring: collections.deque[Dict[str, Any]] = collections.deque(maxlen=RING_CAPACITY)
        self._clients: List[ClientSubscriber] = []
        self._sessions: Dict[str, ManagedSession] = {}
        self._pending_permissions: Dict[str, Dict[str, Any]] = {}
        self._running = True
        self._session_counter = 0

    def publish_event(self, event: Dict[str, Any]) -> int:
        with self._lock:
            self._seq += 1
            seq = self._seq
            stamped = dict(event)
            stamped["seq"] = seq
            self._ring.append(stamped)
            clients = list(self._clients)

        dead: List[ClientSubscriber] = []
        for client in clients:
            if not client.send_event(stamped):
                dead.append(client)
        if dead:
            with self._lock:
                for c in dead:
                    if c in self._clients:
                        self._clients.remove(c)
        return seq

    def register_pending_permission(self, request_id: str, record: Dict[str, Any]) -> None:
        with self._lock:
            sess = self._sessions.get(record["target_id"])
            if not sess:
                return
            self._pending_permissions[request_id] = record
            if "approval" in record and not sess._active_approval:
                sess._active_approval = record["approval"]

    def _advance_approval(self, sess: ManagedSession) -> None:
        # Dict order preserves requests made by parallel tool calls.
        sess._active_approval = next((
            rec["approval"] for rec in self._pending_permissions.values()
            if rec["target_id"] == sess.target_id and "approval" in rec
        ), None)

    def resolve_native_request(self, target_id: str, rpc_id: Any) -> bool:
        if rpc_id is None:
            return False
        with self._lock:
            sess = self._sessions.get(target_id)
            if not sess:
                return False
            for key, rec in self._pending_permissions.items():
                if rec["target_id"] != target_id or rec.get("rpc_id") != rpc_id:
                    continue
                del self._pending_permissions[key]
                if "approval" in rec:
                    self._advance_approval(sess)
                elif (sess._active_question or {}).get("request_id") == key:
                    sess._active_question = None
                return True
        return False

    def expire_approvals(self) -> None:
        with self._lock:
            expired = [s._active_approval["request_id"] for s in self._sessions.values()
                       if s._active_approval and s._active_approval["expires_at_ms"] <= now_ms()]
        for key in expired:
            try:
                self.respond_permission({"request_id": key, "decision": "deny"})
            except (OSError, RuntimeError):
                # The agent may already have exited. Never retry a write.
                continue

    def remove_pending_by_id(self, request_id: str) -> None:
        if not request_id:
            return
        with self._lock:
            self._pending_permissions.pop(request_id, None)

    def remove_pending_for_target(self, target_id: str) -> List[Dict[str, Any]]:
        with self._lock:
            sess = self._sessions.get(target_id)
            if sess:
                sess._active_approval = None
                sess._active_question = None
            to_drop = [k for k, v in self._pending_permissions.items() if v.get("target_id") == target_id]
            return [self._pending_permissions.pop(k) for k in to_drop]

    def respond_permission(self, params: Dict[str, Any]) -> Dict[str, Any]:
        req_id = str(params.get("request_id") or "")
        decision = params.get("decision")
        message = str(params.get("message") or "")
        stale = {"delivered": False, "status": "already_resolved", "message": "请求已失效或已处理"}
        with self._lock:
            rec = self._pending_permissions.get(req_id)
            sess = self._sessions.get(rec["target_id"]) if rec else None
            if not rec or not sess:
                return stale
            question = rec.get("question")
            active = sess._active_question if question else sess._active_approval
            if not active or active["request_id"] != req_id:
                return stale
            if not question and active["session_id"] != sess.native_session_id:
                del self._pending_permissions[req_id]
                self._advance_approval(sess)
                return stale
            expired = not question and now_ms() >= active["expires_at_ms"]
            choices = ("answer", "cancel") if question else ("allow", "deny")
            if not expired and decision not in choices:
                return {"delivered": False, "status": "unsupported", "message": "无效的请求操作"}
            if decision == "answer" and question:
                answers = parse_question_answers(message, question)
                if not answers:
                    return {"delivered": False, "status": "invalid", "message": "请填写所有回答"}
            # Claim exactly once before writing to the child process.
            del self._pending_permissions[req_id]
            if not question:
                self._advance_approval(sess)
        if expired:
            sess.resolve_permission(rec, "deny", "Approval expired")
            return {"delivered": False, "status": "expired", "message": "审批已过期，已拒绝"}
        return sess.resolve_permission(rec, decision, message)

    def _adapter_cls(self, harness: str):
        if harness in ("agy", "cursor") or is_provider(harness):
            return AcpHarnessAdapter
        if harness == "codex":
            return CodexAppServerAdapter
        if harness == "claude":
            return ClaudeStreamAdapter
        raise ValueError(f"Unsupported harness: {harness}")

    def handle_rpc(self, method: str, params: Dict[str, Any]) -> Dict[str, Any]:
        if method == "daemon/health":
            with self._lock:
                return {
                    "version": DAEMON_VERSION,
                    "pid": os.getpid(),
                    "session_count": len(self._sessions),
                    "latest_seq": self._seq,
                    "pending_count": len(self._pending_permissions),
                }

        if method == "daemon/list_sessions":
            with self._lock:
                items = [s.to_item_dto() for s in self._sessions.values()]
                items.sort(key=lambda i: int(i.get("created_ms", 0)), reverse=True)
                return {
                    "version": f"daemon-{DAEMON_VERSION}",
                    "running": True,
                    "workspaces": ["TermKite"] if items else [],
                    "items": items,
                    "note": "",
                }

        if method == "daemon/create_session":
            harness = normalize_harness(str(params.get("harness") or ""))
            cwd = str(params.get("cwd") or "~")
            perm = str(params.get("permission_mode") or "default").lower()
            model = str(params.get("model") or "")
            resume_id = str(params.get("resume_session_id") or "")
            cont = bool(params.get("continue_last", False))
            if is_provider(harness) and perm != "default":
                raise ValueError("通用 ACP 只能使用客户端默认权限启动")
            if perm not in ("default", "auto", "plan", "yolo") and not (harness == "cursor" and perm == "ask"):
                raise ValueError("未知权限模式")
            if cont and resume_id:
                raise ValueError("请只指定一种续接方式")
            title = str(params.get("title") or display_agent_name(harness))

            with self._lock:
                self._session_counter += 1
                target_id = f"{harness}-{self._session_counter}-{uuid.uuid4().hex[:6]}"
                cls = self._adapter_cls(harness)
                sess = cls(self, target_id, harness, cwd, title, perm, model)
                self._sessions[target_id] = sess
            try:
                sess.start(resume_session_id=resume_id, continue_last=cont)
            except Exception:
                with self._lock:
                    self._sessions.pop(target_id, None)
                try:
                    sess.close()
                except Exception:
                    pass
                raise
            item = sess.to_item_dto()
            item["target_id"] = target_id
            return item

        if method == "daemon/get_snapshot":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            return sess.to_snapshot_dto()

        if method == "daemon/send_prompt":
            tid = str(params.get("target_id") or "")
            text = str(params.get("text") or "")
            cmsg = str(params.get("client_msg_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            if sess._active_approval or sess._active_question:
                raise ValueError("请先处理当前审批或提问")
            return sess.send_prompt(text, cmsg)

        if method == "daemon/cancel_turn":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.get(tid)
            if sess is None:
                raise KeyError(f"Unknown target_id: {tid}")
            sess.cancel_turn()
            return {"cancelled": True}

        if method == "daemon/respond_permission":
            return self.respond_permission(params)

        if method == "daemon/close_session":
            tid = str(params.get("target_id") or "")
            with self._lock:
                sess = self._sessions.pop(tid, None)
            if sess is None:
                return {"closed": False}
            self.remove_pending_for_target(tid)
            sess.close()
            self.publish_event(
                {
                    "type": "event",
                    "kind": "session_closed",
                    "target_id": tid,
                    "item": sess.to_item_dto(),
                }
            )
            return {"closed": True}

        if method == "daemon/list_history":
            harness = normalize_harness(str(params.get("harness") or ""))
            cwd = project_dir(str(params.get("cwd") or "~"))
            with self._lock:
                live = next((s for s in self._sessions.values() if s.harness == harness and s.cwd == cwd and s.status != "exited"), None)
            if live is not None and hasattr(live, "list_history"):
                return {"sessions": live.list_history()}
            return {"sessions": self._ephemeral_list_history(harness, cwd)}

        if method == "daemon/shutdown":
            self._running = False
            return {"shutting_down": True}

        raise ValueError(f"Method not found: {method}")

    def _ephemeral_list_history(self, harness: str, cwd: str) -> List[Dict[str, Any]]:
        if harness not in ("agy", "cursor", "codex") and not is_provider(harness):
            return []
        cls = self._adapter_cls(harness)
        temp = cls(self, f"hist-{uuid.uuid4().hex[:6]}", harness, cwd, harness)
        try:
            eff_cwd = project_dir(cwd)
            if isinstance(temp, AcpHarnessAdapter):
                temp._initialize(eff_cwd, timeout=6.0)
                return temp.list_history()
            cmd = temp._spawn_cmd()
            temp.proc = subprocess.Popen(
                cmd,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                cwd=eff_cwd,
                bufsize=0,
            )
            threading.Thread(target=temp._read_stdout_loop, daemon=True).start()
            threading.Thread(target=temp._drain_stderr_loop, daemon=True).start()
            temp._call_rpc(
                "initialize",
                {"clientInfo": {"name": "termkite", "version": "1"}, "capabilities": {}},
                timeout=10.0,
            )
            temp._send_notification("initialized", {})
            return temp.list_history()
        except Exception:
            return []
        finally:
            temp.close()

    def attach_subscriber(
        self, conn: socket.socket, since_seq: int, target_filter: Optional[str] = None
    ) -> ClientSubscriber:
        client = ClientSubscriber(conn)
        client.target_filter = target_filter or None
        with client.write_lock:
            with self._lock:
                replay = [ev for ev in self._ring if int(ev.get("seq", 0)) > since_seq]
                cur_seq = self._seq
                items = [s.to_item_dto() for s in self._sessions.values()]
                self._clients.append(client)

            client.send_json_unlocked(
                {
                    "type": "attached",
                    "version": DAEMON_VERSION,
                    "latest_seq": cur_seq,
                    "items": items,
                }
            )
            for ev in replay:
                if client.target_filter and ev.get("target_id") not in (None, "", client.target_filter):
                    continue
                ev_seq = int(ev.get("seq", 0))
                if ev_seq > client.last_sent_seq:
                    client.send_json_unlocked(ev)
                    client.last_sent_seq = ev_seq
        return client

    def _serve_client(self, conn: socket.socket) -> None:
        sub: Optional[ClientSubscriber] = None
        f = conn.makefile("r", encoding="utf-8", errors="replace")
        try:
            for raw_line in f:
                line = raw_line.strip()
                if not line:
                    continue
                try:
                    req = json.loads(line)
                except json.JSONDecodeError as exc:
                    conn.sendall(
                        (
                            json.dumps({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": str(exc)}})
                            + "\n"
                        ).encode("utf-8")
                    )
                    continue

                method = req.get("method")
                rid = req.get("id")
                params = req.get("params") or {}
                if method == "daemon/subscribe":
                    since = int(params.get("since_seq") or 0)
                    tfilter = params.get("target_id")
                    sub = self.attach_subscriber(conn, since, str(tfilter) if tfilter else None)
                    # Keep socket open until client disconnects or daemon exits
                    while self._running and not sub.closed:
                        readable, _, _ = select.select([conn], [], [], 0.5)
                        if readable:
                            try:
                                chunk = conn.recv(1)
                            except OSError:
                                break
                            if not chunk:
                                break
                    break

                try:
                    res = self.handle_rpc(str(method), params if isinstance(params, dict) else {})
                    resp = {"jsonrpc": "2.0", "id": rid, "result": res}
                except Exception as exc:
                    resp = {"jsonrpc": "2.0", "id": rid, "error": {"code": -32000, "message": str(exc)}}
                conn.sendall((json.dumps(resp, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))
                if not self._running:
                    break
        except OSError:
            pass
        finally:
            if sub is not None:
                sub.closed = True
                with self._lock:
                    if sub in self._clients:
                        self._clients.remove(sub)
            try:
                f.close()
            except OSError:
                pass
            try:
                conn.close()
            except OSError:
                pass

    def serve(self) -> None:
        os.makedirs(self.root_dir, mode=0o700, exist_ok=True)
        try:
            os.chmod(self.root_dir, 0o700)
        except OSError:
            pass

        lock_fd = open(self.lock_path, "w", encoding="utf-8")
        try:
            fcntl.flock(lock_fd.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            # Another healthy daemon already holds the lock
            return

        if os.path.exists(self.sock_path):
            try:
                os.unlink(self.sock_path)
            except OSError:
                pass

        with open(self.pid_path, "w", encoding="utf-8") as pf:
            pf.write(str(os.getpid()))

        srv = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        srv.bind(self.sock_path)
        os.chmod(self.sock_path, 0o600)
        srv.listen(16)
        srv.settimeout(0.4)

        def on_sig(_sig: int, _frame: Any) -> None:
            self._running = False

        signal.signal(signal.SIGTERM, on_sig)
        signal.signal(signal.SIGINT, on_sig)

        try:
            while self._running:
                self.expire_approvals()
                try:
                    conn, _ = srv.accept()
                except socket.timeout:
                    continue
                threading.Thread(target=self._serve_client, args=(conn,), daemon=True).start()
        finally:
            try:
                srv.close()
            except OSError:
                pass
            with self._lock:
                sessions = list(self._sessions.values())
                self._sessions.clear()
            for s in sessions:
                try:
                    s.close()
                except Exception:
                    pass
            for p in (self.sock_path, self.pid_path):
                if os.path.exists(p):
                    try:
                        os.unlink(p)
                    except OSError:
                        pass
            try:
                fcntl.flock(lock_fd.fileno(), fcntl.LOCK_UN)
                lock_fd.close()
            except OSError:
                pass
