import sys
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src" / "daemon"))

from tk_acp import AcpHarnessAdapter
from tk_server import TermKiteDaemon


class TestAcpPermissionResponse(unittest.TestCase):
    def _run_permission_flow(self, option_kinds, decision):
        daemon = TermKiteDaemon("/tmp")
        adapter = AcpHarnessAdapter(daemon, "test", "agy", "/tmp", "Example")
        daemon._sessions["test"] = adapter

        captured = []
        adapter._send_response = lambda idx, res: captured.append((idx, res))

        adapter._handle_agent_request(
            {
                "method": "session/request_permission",
                "id": 1,
                "params": {
                    "options": [{"kind": k, "optionId": k} for k in option_kinds]
                },
            }
        )

        req_id = next(iter(daemon._pending_permissions))
        daemon.handle_rpc(
            "daemon/respond_permission",
            {"request_id": req_id, "decision": decision},
        )

        self.assertEqual(len(captured), 1)
        idx, res = captured[0]
        self.assertEqual(idx, 1)
        return res

    def test_deny_with_only_allow_once_returns_cancelled(self):
        res = self._run_permission_flow(["allow_once"], "deny")
        self.assertEqual(res, {"outcome": {"outcome": "cancelled"}})

    def test_allow_with_only_allow_always_returns_cancelled(self):
        res = self._run_permission_flow(["allow_always"], "allow")
        self.assertEqual(res, {"outcome": {"outcome": "cancelled"}})

    def test_allow_with_allow_once_and_allow_always_selects_allow_once(self):
        for option_kinds in (
            ["allow_once", "allow_always"],
            ["allow_always", "allow_once"],
        ):
            with self.subTest(option_kinds=option_kinds):
                res = self._run_permission_flow(option_kinds, "allow")
                self.assertEqual(
                    res,
                    {"outcome": {"outcome": "selected", "optionId": "allow_once"}},
                )


class ApprovalLifecycleTest(unittest.TestCase):
    def setUp(self):
        self.daemon = TermKiteDaemon("/tmp")
        self.session = AcpHarnessAdapter(self.daemon, "test", "agy", "/tmp", "Example")
        self.daemon._sessions["test"] = self.session
        self.sent = []
        self.session._send_response = lambda idx, res: self.sent.append((idx, res["outcome"]))

    def request(self, rpc_id=1, duplicate_id=False):
        self.session._handle_agent_request({
            "method": "session/request_permission", "id": rpc_id,
            "params": {"options": [
                {"kind": "allow_once", "optionId": "yes"},
                {"kind": "reject_once", "optionId": "yes" if duplicate_id else "no"},
            ]},
        })
        return next(reversed(self.daemon._pending_permissions))

    def decide(self, key, decision="allow"):
        return self.daemon.handle_rpc("daemon/respond_permission", {"request_id": key, "decision": decision})

    def test_invalid_decisions_never_grant_or_consume_a_request(self):
        key = self.request()
        for value in (None, "", "always", "allow_always", "answer", "cancel", "allow "):
            self.assertFalse(self.decide(key, value)["delivered"])
        self.assertEqual(self.sent, [])
        self.assertTrue(self.decide(key, "deny")["delivered"])
        self.assertEqual(self.sent[0][1]["optionId"], "no")

    def test_expired_request_denied_even_if_client_allows(self):
        key = self.request()
        self.session._active_approval["expires_at_ms"] = 0
        self.assertEqual(self.decide(key)["status"], "expired")
        self.assertEqual(self.sent[0][1]["optionId"], "no")
        self.assertIsNone(self.session._active_approval)

    def test_expiration_releases_agent_without_a_client(self):
        self.request()
        self.session._active_approval["expires_at_ms"] = 0
        self.daemon.expire_approvals()
        self.assertEqual(self.sent[0][1]["optionId"], "no")

    def test_ambiguous_option_is_cancelled(self):
        self.assertFalse(self.decide(self.request(duplicate_id=True))["delivered"])
        self.assertEqual(self.sent[0][1], {"outcome": "cancelled"})

    def test_parallel_requests_are_presented_in_order(self):
        first, second = self.request(), self.request(2)
        self.assertFalse(self.decide(second)["delivered"])
        self.assertTrue(self.decide(first, "deny")["delivered"])
        self.assertEqual(self.session._active_approval["request_id"], second)
        self.assertTrue(self.decide(second)["delivered"])
        self.assertEqual([item[0] for item in self.sent], [1, 2])

    def test_reused_native_id_and_changed_session(self):
        old = self.request()
        self.assertTrue(self.decide(old)["delivered"])
        new = self.request()
        self.assertNotEqual(old, new)
        self.assertFalse(self.decide(old)["delivered"])
        self.session.native_session_id = "new-session"
        self.assertFalse(self.decide(new)["delivered"])
        self.assertEqual(len(self.sent), 1)

    def test_mismatched_native_session_is_cancelled(self):
        self.session.native_session_id = "current"
        self.session._handle_agent_request({
            "method": "session/request_permission", "id": 7, "params": {"sessionId": "stale"},
        })
        self.assertEqual(self.sent, [(7, {"outcome": "cancelled"})])
        self.assertIsNone(self.session._active_approval)
