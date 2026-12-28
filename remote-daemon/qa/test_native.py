"""Black-box tests: fake native agents, real TermKite CLI. Unittest fails (never silently skips) on a broken transport.
TERMKITE_QA_BIN=/absolute/path/to/termkite-daemon python3 -m unittest discover -s qa -p test_native.py
"""

import json, os, selectors, stat, subprocess, sys, tempfile, time, unittest
from pathlib import Path


class RustQA(unittest.TestCase):
    def setUp(self):
        self.base = Path(tempfile.mkdtemp(prefix="tk-native-qa-"))
        self.addCleanup(__import__("shutil").rmtree, self.base)
        # Force a real pathname longer than both 104-byte Darwin and 108-byte Linux sun_path.
        # Every SSH-style CLI invocation must use the same verified directory and basename.
        self.root = self.base / ("service-" + "r" * 112)
        self.assertGreater(len(os.fsencode(self.root / "rust-daemon.sock")), 108)
        self.root.mkdir(mode=0o700)
        self.bin = self.base / "bin"
        self.bin.mkdir()
        self.cwd = self.base / "project"
        self.cwd.mkdir()
        self.trace = self.base / "trace.ndjson"
        self.trace.touch()
        self.exe = str(Path(os.environ["TERMKITE_QA_BIN"]).resolve())
        self.env = dict(
            os.environ,
            PATH=str(self.bin),
            HOME=str(self.base),
            AISW_HOME=str(self.base / "account store"),
            DBUS_SESSION_BUS_ADDRESS="unix:path=" + str(self.base / "no-bus"),
            GEMINI_FORCE_ENCRYPTED_FILE_STORAGE="false",
            TK_QA_TRACE=str(self.trace),
        )
        for name in ("agy", "codex", "claude"):
            file = self.bin / name
            file.write_text(
                "#!"
                + sys.executable
                + "\n"
                + Path(__file__).with_name("fixture_native.py").read_text()
            )
            file.chmod(0o700)
        from fixture_codex_socket import serve_codex
        serve_codex(self, self.env, self.cwd)
        self.launch()

    def launch(self):
        self.runner = subprocess.Popen(
            self.argv("--serve"),
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            env=self.env,
        )
        self.addCleanup(self.stop)
        until = time.monotonic() + 5
        while time.monotonic() < until:
            if self.runner.poll() is not None:
                self.fail(
                    "Rust --serve exited before health: "
                    + self.runner.stderr.read().decode()[:300]
                )
            result = subprocess.run(
                self.argv("--health"), env=self.env, capture_output=True, timeout=2
            )
            if result.returncode == 0:
                break
            time.sleep(0.025)
        else:
            self.fail("Rust --health was not ready within 5 seconds")

    def stop(self):
        if self.runner.poll() is None:
            try:
                self.rpc("shutdown")
            except Exception:
                pass
        if self.runner.poll() is None:
            try:
                self.runner.wait(timeout=2)
            except subprocess.TimeoutExpired:
                self.runner.terminate()
                self.runner.wait(timeout=3)
        self.runner.stderr.close()

    def argv(self, *args):
        return [self.exe, *args, "--root", str(self.root)]

    def request(self, method, **params):
        js = {
            "jsonrpc": "2.0",
            "id": "qa-42",
            "method": "daemon/" + method,
            "params": params,
        }
        p = subprocess.run(
            self.argv("--rpc"),
            env=self.env,
            input=json.dumps(js) + "\n",
            capture_output=True,
            text=True,
            timeout=8,
        )
        v = json.loads(p.stdout)
        self.assertEqual(v.get("id"), "qa-42")
        return v

    def rpc(self, method, **params):
        v = self.request(method, **params)
        self.assertNotIn("error", v, v)
        return v["result"]

    def test_accounts_without_aisw_cargo_or_shell_setup(self):
        result = self.rpc("aisw", action="list")
        self.assertEqual(result["state"], "ok")
        self.assertTrue({"agy", "codex", "claude"} <= {t["tool"] for t in result["tools"] if t["available"]})
        self.assertTrue(all(not t["profiles"] for t in result["tools"]))
        for name in ("aisw", "cargo"):
            os.link(self.bin / "agy", self.bin / name)
        self.assertEqual(self.rpc("aisw", action="list"), result)
        self.assertIn("error", self.request("aisw", action="install"))
        for args in (["install"], ["login", "agy", "../bad", ""], ["login", "sh", "name", ""]):
            p = subprocess.run(self.argv("--aisw-terminal", *args), env=self.env, capture_output=True, timeout=5)
            self.assertNotEqual(p.returncode, 0)
        self.assertFalse(Path(self.env["AISW_HOME"]).exists())
        self.assertFalse((self.base / ".aisw").exists())
        self.assertEqual(self.rows(), [])

    def test_headless_accounts_survive_restart_and_switch_without_a_desktop(self):
        store = Path(self.env["AISW_HOME"])
        keys = self.base / ".local/share/termkite/keys"
        live = {
            "codex": self.base / ".codex/auth.json",
            "claude": self.base / ".claude/.credentials.json",
            "agy": self.base / ".gemini/antigravity-cli/antigravity-oauth-token",
        }

        def call(tool, action, number, expected, **extra):
            result = self.rpc("aisw", action=action, tool=tool, name=f"account-{number}",
                              label=f"Example-{number}", **extra)
            self.assertNotIn("ONLY_ON_HOST", json.dumps(result))
            self.assertEqual(result["state"], expected, tool)
            return next(t for t in result["tools"] if t["tool"] == tool)

        for tool in live:
            call(tool, "import", 1, "no_login")
        self.assertFalse(keys.exists())
        self.assertFalse(store.exists())
        for tool, path in live.items():
            path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
            for n in (1, 2):
                # Only structured identity metadata. No token or live account.
                path.write_text(json.dumps(dict(fixture=f"ONLY_ON_HOST-{n}",
                                                account=dict(email=f"sample-{n}@example.invalid"))))
                path.chmod(0o600)
                saved = call(tool, "import", n, "saved")
                self.assertTrue(saved["applied"], tool)
                self.assertEqual(len(saved["profiles"]), n)
            duplicate = call(tool, "import", 3, "already_saved")
            self.assertEqual(len(duplicate["profiles"]), 2)
        self.stop()
        self.launch()
        for tool, path in live.items():
            switched = call(tool, "switch", 1, "ok", previous="account-2")
            self.assertTrue(switched["applied"], tool)
            self.assertEqual(json.loads(path.read_text())["fixture"], "ONLY_ON_HOST-1")
        self.assertEqual(self.rows(), [])
        vault = store / "termkite-v1"
        key = keys / "aisw-v1.key"
        self.assertEqual(stat.S_IMODE(key.stat().st_mode), 0o600)
        self.assertEqual(stat.S_IMODE(keys.stat().st_mode), 0o700)
        self.assertEqual(stat.S_IMODE(vault.stat().st_mode), 0o700)
        self.assertGreaterEqual(len(list(vault.iterdir())), 9)  # Six profiles and switch backups.
        for file in store.rglob("*"):
            if file.is_file():
                self.assertNotIn(b"ONLY_ON_HOST", file.read_bytes())
                if file.parent == vault:
                    self.assertEqual(stat.S_IMODE(file.stat().st_mode), 0o600)
        before = live["codex"].read_bytes()
        key.chmod(0o644)
        call("codex", "switch", 2, "locked", previous="account-1")
        key.unlink()
        call("codex", "switch", 2, "locked", previous="account-1")
        self.assertFalse(key.exists())
        self.assertEqual(live["codex"].read_bytes(), before)

    def test_account_import_handles_unsupported_and_invalid_logins(self):
        req = dict(action="import", tool="codex", name="account-1", label="First")
        config = self.base / ".codex/config.toml"
        live = config.with_name("auth.json")
        live.write_text("{")
        self.assertEqual(self.rpc("aisw", **req)["state"], "unreadable")
        config.write_text('cli_auth_credentials_store = "keyring"')
        self.assertEqual(self.rpc("aisw", **req)["state"], "unsupported_login")
        self.assertEqual(live.read_text(), "{")
        self.assertFalse(Path(self.env["AISW_HOME"]).exists())
        self.assertEqual(self.rows(), [])

    def test_unified_agy_import_only_invokes_its_trusted_version_check(self):
        path = self.base / ".gemini/antigravity-cli/antigravity-oauth-token-unified"
        path.parent.mkdir(mode=0o700, parents=True)
        (path.parent.parent / "antigravity-unified-session").touch()
        path.write_text('{"fixture":"ONLY_ON_HOST"}')
        path.chmod(0o600)
        self.assertEqual(self.rpc("aisw", action="list")["state"], "ok")
        self.assertEqual(self.rows(), [])
        result = self.rpc("aisw", action="import", tool="agy", name="account-1", label="One")
        self.assertNotIn("ONLY_ON_HOST", json.dumps(result))
        self.assertEqual(result["state"], "saved")
        self.assertTrue(next(t for t in result["tools"] if t["tool"] == "agy")["applied"])
        switched = self.rpc("aisw", action="switch", tool="agy", name="account-1", label="One", previous="account-1")
        self.assertEqual(switched["state"], "ok")
        self.assertNotIn("ONLY_ON_HOST", json.dumps(switched))
        calls = self.rows()
        self.assertTrue(calls)
        self.assertTrue(all(row == ["agy", "spawn", ["--version"]] for row in calls))
        self.assertEqual(self.rpc("aisw", action="list")["state"], "ok")
        self.assertEqual(self.rows(), calls)

    def test_accounts_use_existing_profiles_and_verify_live_state(self):
        # The real library switches isolated, inert JSON markers. No login, tokens or keyring.
        os.link(self.bin / "agy", self.bin / "gemini")
        store = Path(self.env["AISW_HOME"])
        store.mkdir(mode=0o700)
        config = store / "config.json"
        def profile(label, auth="o_auth"):
            return dict(added_at="2026-01-01T00:00:00Z", auth_method=auth, label=label)
        saved = {"account-1": profile(None), "account-2": profile("Example"), "key": profile(None, "api_key")}
        data = dict(version=1, active={"gemini": "account-1"},
                    profiles=dict(gemini=saved, codex={}, claude={}),
                    settings=dict(backup_on_switch=True, max_backups=10))
        config.write_text(json.dumps(data))
        marker = store / "profiles/gemini/account-2/oauth_creds.json"
        marker.parent.mkdir(parents=True, mode=0o700)
        marker.write_text('{"fixture":"PRIVATE"}')
        marker.chmod(0o600)
        def gemini(result):
            self.assertNotIn("PRIVATE", json.dumps(result))
            return next(t for t in result["tools"] if t["tool"] == "gemini")
        tool = gemini(self.rpc("aisw", action="list"))
        self.assertFalse(tool["applied"])
        self.assertEqual(tool["profiles"][0]["label"], "")
        switch = dict(action="switch", tool="gemini", name="account-2", label="Example", previous="account-1")
        for changes in (dict(tool="unknown"), dict(name="--all"), dict(name="../bad"), dict(extra=True)):
            self.assertIn("error", self.request("aisw", **(switch | changes)))
        for changes in (dict(label="stale"), dict(previous="another"), dict(name="key", label="")):
            self.assertEqual(self.rpc("aisw", **(switch | changes))["state"], "changed")
        self.assertEqual(json.loads(config.read_text()), data)
        self.assertFalse((self.base / ".gemini").exists())
        result = self.rpc("aisw", **switch)
        self.assertEqual(result["state"], "ok")
        self.assertEqual(gemini(result)["active"], "account-2")
        self.assertTrue(gemini(result)["applied"])
        live = self.base / ".gemini" / marker.name
        self.assertEqual(live.read_bytes(), marker.read_bytes())
        live.unlink()
        self.assertFalse(gemini(self.rpc("aisw", action="list"))["applied"])
        saved["account-2"]["label"] = "invalid\u202eabc"
        config.write_text(json.dumps(data))
        self.assertIn("error", self.request("aisw", action="list"))
        self.assertEqual(self.rows(), [])

    def test_account_import_refuses_busy_agent(self):
        tid = self.create("agy")
        self.prompt(tid, "permission", "account-busy")
        req = self.until(tid, lambda x: x.get("pending_approval"))["pending_approval"]["request_id"]
        result = self.rpc("aisw", action="import", tool="agy", name="account-1", label="Example")
        self.assertEqual(result["state"], "busy")
        self.assertFalse(Path(self.env["AISW_HOME"]).exists())
        self.assertTrue(self.approve(tid, req, "deny")["result"]["delivered"])

    def rows(self):
        return [json.loads(line) for line in self.trace.read_text().splitlines()]

    def create(self, kind):
        return self.rpc(
            "create_session", harness=kind, cwd=str(self.cwd), permission_mode="default"
        )["id"]

    def prompt(self, tid, text, nonce):
        return self.rpc("send_prompt", target_id=tid, text=text, client_msg_id=nonce)

    def until(self, tid, check):
        deadline = time.monotonic() + 4
        while time.monotonic() < deadline:
            s = self.rpc("get_snapshot", target_id=tid)
            if check(s):
                return s
            time.sleep(0.02)
        self.fail("Timed out awaiting fixture for target " + tid)

    def approve(self, tid, req, decision):
        return self.request(
            "respond_permission", target_id=tid, request_id=req, decision=decision
        )

    def not_delivered(self, reply):
        self.assertTrue(
            "error" in reply or reply.get("result", {}).get("delivered") is False, reply
        )

    def test_local_private_runtime_and_explicit_backend(self):
        h = self.rpc("health")
        self.assertIn("version", h)
        self.assertEqual(h["session_count"], 0)
        self.assertEqual(stat.S_IMODE(self.root.stat().st_mode), 0o700)
        # Starting a detached daemon in another deep root must use that root, not ours.
        second = self.root / "detached"
        def cli(*args, **opts):
            return subprocess.run([self.exe, *args, "--root", str(second)], env=self.env,
                                  timeout=8, capture_output=True, text=True, **opts)
        try:
            cli("--serve", "--daemonize", check=True)
            instance = json.loads(cli("--health", check=True).stdout)["result"]["instance_id"]
            self.assertNotEqual(instance, h["instance_id"])
            cli("--serve", "--daemonize", check=True)
            self.assertEqual(json.loads(cli("--health", check=True).stdout)["result"]["instance_id"], instance)
        finally:
            cli("--rpc", input=json.dumps({"jsonrpc":"2.0","id":1,"method":"daemon/shutdown","params":{}}))
        observed = [p for p in self.root.iterdir() if stat.S_ISSOCK(p.stat().st_mode)]
        self.assertEqual(len(observed), 1)
        self.assertNotEqual(observed[0].name, "daemon.sock")
        self.assertEqual(stat.S_IMODE(observed[0].stat().st_mode), 0o600)
        self.assertIn(
            "error",
            self.request(
                "create_session", harness="unknown-fixture", cwd=str(self.cwd)
            ),
        )
        self.assertEqual(self.rpc("list_sessions")["items"], [])
        self.assertEqual(self.rows(), [])

    def test_approval_identity_and_fail_closed_replay(self):
        a = self.create("agy")
        b = self.create("agy")
        self.assertNotEqual(a, b)
        p = self.prompt(a, "permission", "ui-test-nonce")
        self.assertTrue(p["accepted"])
        s = self.until(a, lambda x: x.get("pending_approval"))
        req = s["pending_approval"]["request_id"]
        self.not_delivered(self.approve(b, req, "allow"))
        self.not_delivered(self.approve(a, req, "always"))
        self.assertIsNone(self.rpc("get_snapshot", target_id=b).get("pending_approval"))
        self.assertTrue(self.approve(a, req, "deny")["result"]["delivered"])
        self.not_delivered(self.approve(a, req, "allow"))
        self.until(a, lambda x: x["status"] == "done")
        self.assertTrue(
            self.prompt(a, "permission", "ui-test-nonce").get("deduplicated")
        )
        dump = self.rows()
        self.assertEqual(dump.count(["agy", "prompt", "permission"]), 1)
        self.assertIn(
            ["agy", "response", {"outcome": "selected", "optionId": "decline"}], dump
        )
        self.assertFalse(any(r[0] == "codex" for r in dump))

    def test_parallel_approval_queue(self):
        tid = self.create("agy")
        self.prompt(tid, "parallel", "parallel-1")
        first = self.until(tid, lambda x: x.get("pending_approval"))["pending_approval"]
        self.assertEqual(first["summary"], "fixture 51")
        req = first["request_id"]
        # Stdio is deliberately sequential. On Unix, separate CLI processes race on
        # the same one-shot id, as two independent phone channels might.
        if isinstance(self, RustPipes):
            replies = [self.approve(tid, req, "deny") for _ in range(2)]
        else:
            import threading
            from concurrent.futures import ThreadPoolExecutor

            gate = threading.Barrier(2)

            def click():
                gate.wait(timeout=2)
                return self.approve(tid, req, "deny")

            with ThreadPoolExecutor(max_workers=2) as pool:
                jobs = [pool.submit(click) for _ in range(2)]
                replies = [j.result(timeout=10) for j in jobs]
        self.assertEqual(
            sum(r.get("result", {}).get("delivered") is True for r in replies), 1
        )
        second = self.until(
            tid,
            lambda x: x.get("pending_approval")
            and x["pending_approval"]["request_id"] != req,
        )["pending_approval"]
        self.assertEqual(second["summary"], "fixture 52")
        self.assertTrue(
            self.approve(tid, second["request_id"], "allow")["result"]["delivered"]
        )
        self.until(tid, lambda x: x["status"] == "done")
        self.assertEqual(
            [r[2:] for r in self.rows() if r[1] == "queue-response"],
            [
                [51, {"outcome": "selected", "optionId": "no"}],
                [52, {"outcome": "selected", "optionId": "yes"}],
            ],
        )

    def test_codex_final_status_plan_and_compaction(self):
        tid = self.create("codex")
        self.until(tid, lambda s: "plan" in s["context"]["supported_controls"])
        self.prompt(tid, "/plan on", "plan")
        self.prompt(tid, "/compact 80", "limit")
        self.prompt(tid, "stream", "prompt")
        s = self.until(tid, lambda v: v["status"] == "done" and any(
            m["id"].startswith("a-compact-") for m in v["messages"]))
        self.assertEqual([m["text"] for m in s["messages"] if m["role"] == "assistant" and m["text"]],
                         ["progress", "final plan", "final answer"])
        tools = {t["name"]:t for m in s["messages"] for t in m.get("tools", [])}
        self.assertEqual(tools["Bash"]["status"], "declined")
        self.assertEqual(tools["Diff"]["output_detail"], "-old\n+new")
        self.assertEqual(self.rows().count(["codex","method","thread/compact/start"]), 1)
        self.prompt(tid, "/compact off", "off")
        self.prompt(tid, "/compact", "manual")
        self.until(tid, lambda s: s["status"]=="done" and sum(
            m["id"].startswith("a-compact-") for m in s["messages"]) == 2)
        self.prompt(tid, "failed", "fail")
        err = self.until(tid, lambda s: s["status"]=="error")
        self.assertIn("context full", err["status_message"])
        self.assertNotIn("DO_NOT_ECHO", str(err))

    def test_codex_shared_daemon_close_only_detaches_one_connection(self):
        first = self.create("codex")
        other = self.base / "project-two"
        other.mkdir()
        second = self.rpc("create_session",harness="codex",cwd=str(other))["id"]
        self.prompt(first,"plain","a")
        self.prompt(second,"plain","b")
        a = self.until(first,lambda s:s["pending_approval"])["pending_approval"]
        b = self.until(second,lambda s:s["pending_approval"])["pending_approval"]
        self.assertNotEqual(a["session_id"], b["session_id"])
        self.not_delivered(self.approve(second,a["request_id"],"allow"))
        self.rpc("close_session",target_id=first)
        self.assertTrue(self.approve(second,b["request_id"],"deny")["result"]["delivered"])
        self.until(second,lambda s:s["status"]=="done")

    def test_codex_interrupted_turn_preserves_queue(self):
        tid = self.create("codex")
        self.prompt(tid, "pause", "first")
        self.until(tid, lambda s: any(m["text"]=="native" for m in s["messages"]))
        self.assertTrue(self.prompt(tid, "queued", "second")["queued"])
        self.rpc("cancel_turn", target_id=tid)
        self.until(tid, lambda s: s["status"]=="interrupted")
        self.assertEqual(len(self.rpc("get_snapshot",target_id=tid)["queued_prompts"]), 1)
        self.assertEqual(self.rows().count(["codex","method","turn/start"]), 1)

    def test_codex_file_without_reason_can_be_reviewed(self):
        tid = self.create("codex")
        self.prompt(tid, "file approval", "file")
        req = self.until(tid, lambda s: s["pending_approval"])["pending_approval"]
        self.assertEqual(req["tool_name"],"Edit")
        self.assertTrue(self.approve(tid,req["request_id"],"deny")["result"]["delivered"])

    def test_native_codex_only(self):
        tid = self.create("codex")
        self.prompt(tid, "hello", "cx-test")
        s = self.until(tid, lambda x: x.get("pending_approval"))
        r = s["pending_approval"]["request_id"]
        detail = json.loads(s["pending_approval"]["input_detail"])
        self.assertEqual(detail["availableDecisions"], ["accept", "decline"])
        self.assertEqual(detail["environmentId"], "fixture-env")
        self.assertEqual(detail["startedAtMs"], 7)
        self.assertTrue(self.approve(tid, r, "deny")["result"]["delivered"])
        self.until(tid, lambda x: x["status"] == "done")
        rows = self.rows()
        self.assertIn(["codex", "response", "decline"], rows)
        methods = [r[2] for r in rows if r[:2] == ["codex", "method"]]
        self.assertIn("thread/start", methods)
        self.assertIn("turn/start", methods)
        self.assertNotIn("session/new", methods)
        self.assertFalse(any(r[0] == "agy" for r in rows))

    def test_one_turn_consult_returns_only_to_authorized_codex(self):
        other = self.base / "peer project"
        other.mkdir()
        codex = self.create("codex")
        agy = self.rpc("create_session", harness="agy", cwd=str(other))["id"]
        self.assertTrue(self.rpc("get_snapshot", target_id=codex)["can_consult"])
        self.prompt(codex, "consult fixture", "ordinary")
        self.until(codex, lambda s: s["status"] == "done")
        self.assertIn(["codex", "grant", False, False], self.rows())
        self.assertFalse(any(r[:2] == ["agy", "prompt"] for r in self.rows()))
        params = dict(
            target_id=codex, target_session_id="thread-fixture", target_agent="codex",
            target_cwd=str(self.cwd.resolve()), peer_id=agy, peer_session_id="session-fixture",
            peer_agent="agy", peer_cwd=str(other.resolve()), role="fixture-role",
            client_msg_id="test-grant", text="consult fixture",
        )
        self.assertIn("error", self.request("send_consult", **dict(params, peer_cwd="/different")))
        self.assertTrue(self.rpc("send_consult", **params)["accepted"])
        waiting = self.until(codex, lambda s: s["consult"]["status"] == "approval")
        self.assertIsNone(waiting["pending_approval"])
        self.assertEqual(waiting["consult"]["peer_id"], agy)
        self.assertTrue(self.rpc("send_consult", **params)["deduplicated"])
        peer = self.rpc("get_snapshot", target_id=agy)
        self.assertIn(waiting["consult"]["id"], peer["messages"][0]["text"])
        key = peer["pending_approval"]["request_id"]
        self.assertTrue(self.approve(agy, key, "allow")["result"]["delivered"])
        done = self.until(codex, lambda s: s["status"] == "done")
        self.assertEqual(done["consult"]["status"], "completed")
        self.assertEqual(done["consult"]["id"], waiting["consult"]["id"])
        self.assertIn("choice:once", done["messages"][-1]["text"])
        rows = self.rows()
        self.assertIn(["codex", "grant", True, True], rows)
        self.assertEqual([r for r in rows if r[:2] == ["codex", "tool"] and r[3]],
                         [["codex", "tool", 71, True]])
        self.assertEqual(len([r for r in rows if r[:2] == ["agy", "prompt"]]), 1)
        self.prompt(codex, "consult fixture", "next")
        after = self.until(codex, lambda s: s["status"] == "done")
        self.assertIsNone(after["consult"])
        self.assertEqual(len([r for r in self.rows() if r[:2] == ["agy", "prompt"]]), 1)

    def test_cross_project_handoff_and_target_approval(self):
        other = self.base / "other project"
        other.mkdir()
        codex = self.create("codex")
        agy = self.rpc(
            "create_session", harness="agy", cwd=str(other), permission_mode="default"
        )["id"]
        items = {item["id"]: item for item in self.rpc("list_sessions")["items"]}
        self.assertEqual(set(items), {codex, agy})
        for tid, agent, sid, cwd in (
            (codex, "codex", "thread-fixture", self.cwd),
            (agy, "agy", "session-fixture", other),
        ):
            item = items[tid]
            self.assertEqual(item["session_id"], sid)
            self.assertEqual(item["agent_kind"], agent)
            self.assertEqual(item["cwd"], str(cwd.resolve()))
            snap = self.rpc("get_snapshot", target_id=tid)
            self.assertEqual(snap["context"]["cwd"], item["cwd"])
            self.assertEqual(snap["context"]["session_id"], sid)

        def handoff(source, target, name, nonce):
            done = self.until(source, lambda s: s["status"] == "done")
            reply = done["messages"][-1]
            self.assertEqual(reply["role"], "assistant")
            self.assertTrue(reply["text"])
            self.assertFalse(reply.get("text_truncated", False))
            text = f"[TermKite] {name}\n检查\n\n> {reply['text']}"
            params = dict(
                source_id=source,
                source_session_id=items[source]["session_id"],
                source_agent=items[source]["agent_kind"],
                source_cwd=items[source]["cwd"],
                target_id=target,
                target_session_id=items[target]["session_id"],
                target_agent=items[target]["agent_kind"],
                target_cwd=items[target]["cwd"],
                message_id=reply["id"],
                quote=reply["text"],
                text=text,
                client_msg_id=nonce,
            )
            stale = dict(params, target_cwd=items[source]["cwd"])
            self.assertIn("error", self.request("send_handoff", **stale))
            self.assertEqual(self.rpc("send_handoff", **params), {"accepted": True})
            self.assertEqual(
                self.rpc("send_handoff", **params),
                {"accepted": True, "deduplicated": True},
            )
            return text

        self.prompt(codex, "plain", "seed")
        seed = self.until(codex, lambda s: s["pending_approval"])["pending_approval"]
        self.assertTrue(
            self.approve(codex, seed["request_id"], "deny")["result"]["delivered"]
        )
        outgoing = handoff(codex, agy, "Codex", "to-agy")
        returning = handoff(agy, codex, "Agy", "to-codex")
        self.assertEqual(outgoing, "[TermKite] Codex\n检查\n\n> native")
        self.assertEqual(returning, "[TermKite] Agy\n检查\n\n> fixture text")
        pending = self.until(codex, lambda s: s["pending_approval"])["pending_approval"]
        self.assertEqual(pending["target_id"], codex)
        self.assertIsNone(self.rpc("get_snapshot", target_id=agy)["pending_approval"])
        self.not_delivered(self.approve(agy, pending["request_id"], "allow"))
        self.assertTrue(
            self.approve(codex, pending["request_id"], "deny")["result"]["delivered"]
        )
        done = self.until(codex, lambda s: s["status"] == "done")
        self.assertEqual(
            [m["text"] for m in done["messages"] if m["role"] == "user"],
            ["plain", returning],
        )
        rows = self.rows()
        self.assertEqual([r[2] for r in rows if r[:2] == ["agy", "prompt"]], [outgoing])
        self.assertEqual(rows.count(["codex", "method", "turn/start"]), 2)

    def test_unknown_native_grant_never_offers_mobile_approval(self):
        tid = self.create("codex")
        self.prompt(tid, "extra grant fixture", "denied-shape")
        s = self.until(tid, lambda snap: snap["status"] == "done")
        self.assertIsNone(s.get("pending_approval"))
        self.assertIn(["codex", "response", "decline"], self.rows())

    def attached(self, args):
        sub = subprocess.Popen(
            self.argv("--subscribe", *args),
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            env=self.env,
            bufsize=0,
        )

        def cleanup():
            if sub.poll() is None:
                sub.terminate()
                sub.wait(timeout=3)
            sub.stdout.close()
            sub.stderr.close()

        self.addCleanup(cleanup)
        return sub

    def frame(self, sub):
        with selectors.DefaultSelector() as sel:
            sel.register(sub.stdout, selectors.EVENT_READ)
            self.assertTrue(sel.select(4), "subscription timed out")
        line = sub.stdout.readline()
        self.assertTrue(line, "subscription closed")
        return json.loads(line)

    def test_subscriber_disconnect_and_replay(self):
        a = self.create("agy")
        orig = self.attached(["--since", "0", "--target", a])
        hdr = self.frame(orig)
        self.assertEqual(hdr["type"], "attached")
        orig.terminate()
        orig.wait(timeout=2)
        seq = hdr["latest_seq"]
        self.prompt(a, "plain", "ui-test-first")
        self.until(a, lambda x: x["status"] == "done")
        end = self.rpc("health")["latest_seq"]
        sub = self.attached(["--since", str(seq), "--target", a])
        self.assertEqual(self.frame(sub)["type"], "attached")
        seen = []
        while not seen or seen[-1] < end:
            ev = self.frame(sub)
            self.assertEqual(ev["target_id"], a)
            seen.append(ev["seq"])
        self.assertEqual(seen, list(range(seq + 1, end + 1)))
        self.assertEqual(self.rows().count(["agy", "prompt", "plain"]), 1)


class RustPipes(RustQA):
    """This is a fresh RPC process, *not* a Unix socket or an SSH reconnect test."""

    test_subscriber_disconnect_and_replay = None
    test_local_private_runtime_and_explicit_backend = None

    def launch(self):
        self.idx = 0
        self.runner = subprocess.Popen(
            self.argv("--stdio"),
            env=self.env,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            bufsize=0,
        )
        self.addCleanup(self.stop)

    def stop(self):
        try:
            self.runner.stdin.close()
            self.runner.wait(timeout=4)
        except (BrokenPipeError, subprocess.TimeoutExpired):
            if self.runner.poll() is None:
                self.runner.terminate()
                self.runner.wait(timeout=3)
        finally:
            self.runner.stdout.close()
            self.runner.stderr.close()

    def request(self, method, **params):
        self.idx += 1
        rid = "qa-" + str(self.idx)
        self.runner.stdin.write(
            (
                json.dumps(
                    {
                        "jsonrpc": "2.0",
                        "id": rid,
                        "method": "daemon/" + method,
                        "params": params,
                    }
                )
                + "\n"
            ).encode()
        )
        self.runner.stdin.flush()
        with selectors.DefaultSelector() as sel:
            sel.register(self.runner.stdout, selectors.EVENT_READ)
            self.assertTrue(sel.select(16), "no stdio RPC reply")
        line = self.runner.stdout.readline()
        if not line:
            self.fail("no JSON response: " + self.runner.stderr.read().decode()[:300])
        v = json.loads(line)
        self.assertEqual(v.get("id"), rid)
        return v

    def test_version_identity_and_default_limits(self):
        h = self.rpc("health")
        self.assertEqual(h["version"], 1)
        self.assertEqual(h["implementation"], "termkite-rust-preview")
        self.assertEqual(h["session_count"], 0)
        self.assertTrue(h["instance_id"])
        self.assertEqual(self.rpc("health")["instance_id"], h["instance_id"])
        for args in [
            dict(harness="unknown-fixture"),
            dict(harness="agy", resume_session_id="id", continue_last=True),
            dict(harness="acp:fixture", permission_mode="yolo"),
            dict(harness="agy", cwd="not-absolute"),
        ]:
            result = self.request(
                "create_session", **dict({"cwd": str(self.cwd)}, **args)
            )
            self.assertIn("error", result)
        self.assertEqual(self.rpc("list_sessions")["items"], [])
        self.assertEqual(self.rows(), [])

    def test_stale_request_after_target_close(self):
        a = self.create("agy")
        self.prompt(a, "permission", "request-A")
        r = self.until(a, lambda x: x.get("pending_approval"))["pending_approval"][
            "request_id"
        ]
        self.assertTrue(self.rpc("close_session", target_id=a)["closed"])
        b = self.create("agy")
        self.prompt(b, "permission", "request-B")
        r2 = self.until(b, lambda x: x.get("pending_approval"))["pending_approval"][
            "request_id"
        ]
        self.assertNotEqual(r, r2)
        self.not_delivered(self.approve(b, r, "allow"))
        self.assertEqual(
            self.rpc("get_snapshot", target_id=b)["pending_approval"]["request_id"], r2
        )
        self.assertTrue(self.approve(b, r2, "allow")["result"]["delivered"])
        self.assertIn(
            ["agy", "response", {"outcome": "selected", "optionId": "once"}],
            self.until_response(b),
        )

    def until_response(self, tid):
        self.until(tid, lambda x: x["status"] == "done")
        return self.rows()

    def test_native_claude_only(self):
        tid = self.create("claude")
        self.prompt(tid, "hello", "cl-test")
        r = self.until(tid, lambda x: x.get("pending_approval"))["pending_approval"][
            "request_id"
        ]
        self.assertTrue(self.approve(tid, r, "deny")["result"]["delivered"])
        self.assertIn(["claude", "response", "deny"], self.until_response(tid))
        self.assertTrue(all(r[0] == "claude" for r in self.rows()))


if __name__ == "__main__":
    unittest.main()
