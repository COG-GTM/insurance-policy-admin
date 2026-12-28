import json  # noqa: I001
import os
import sys
import threading
import unittest
from typing import ClassVar
from http.server import BaseHTTPRequestHandler, HTTPServer
from unittest import mock

from support import CompatTestCase, run_quietly
import check_api
from check_api import compare, jtype


class JtypeTests(unittest.TestCase):
    def test_json_types(self):
        self.assertEqual(
            [jtype(v) for v in (True, 1, 1.5, "s", [], {}, None)],
            ["boolean", "number", "number", "string", "array", "object", "null"],
        )


class CompareTests(unittest.TestCase):
    def diff(self, exp, act):
        out = []
        compare(exp, act, "GET /p", out)
        return out

    def test_identical_bodies_have_no_findings(self):
        body = {"policyNumber": "POL-1", "coverages": [{"seq": 1}], "premium": 1250.0}
        self.assertEqual(self.diff(body, json.loads(json.dumps(body))), [])

    def test_int_and_float_are_the_same_json_number(self):
        self.assertEqual(self.diff({"premium": 1250.0}, {"premium": 1250}), [])

    def test_changed_value_fails(self):
        self.assertEqual(
            self.diff({"status": "AC"}, {"status": "CN"}),
            [("FAIL", "api:GET /p.status:value", "'AC' -> 'CN'")],
        )

    def test_changed_type_fails(self):
        self.assertEqual(
            self.diff({"premium": 1250.0}, {"premium": "1250.00"}),
            [
                (
                    "FAIL",
                    "api:GET /p.premium:type",
                    'number -> string (1250.0 -> "1250.00")',
                )
            ],
        )

    def test_null_to_value_is_a_type_change(self):
        self.assertEqual(
            self.diff({"agentCode": None}, {"agentCode": "AG1"})[0][1],
            "api:GET /p.agentCode:type",
        )

    def test_removed_field_fails_and_added_field_is_a_note(self):
        self.assertEqual(
            self.diff({"a": 1, "b": 2}, {"a": 1, "c": 3}),
            [
                ("FAIL", "api:GET /p.b:removed", "field missing from response"),
                ("NOTE", "api:GET /p.c:added", "additive field"),
            ],
        )

    def test_array_length_and_items_are_compared_in_order(self):
        out = self.diff([{"t": "DWEL"}, {"t": "PERS"}], [{"t": "PERS"}])
        self.assertEqual(
            out,
            [
                ("FAIL", "api:GET /p:length", "2 -> 1 items"),
                ("FAIL", "api:GET /p[0].t:value", "'DWEL' -> 'PERS'"),
            ],
        )

    def test_volatile_fields_are_type_checked_only(self):
        self.assertEqual(self.diff({"lastUpdated": 1}, {"lastUpdated": 2}), [])
        self.assertEqual(
            self.diff({"lastUpdated": 1}, {"lastUpdated": "now"})[0][1],
            "api:GET /p.lastUpdated:type",
        )

    def test_nested_paths_are_reported(self):
        out = self.diff(
            {"items": [{"limit": {"amount": 1}}]}, {"items": [{"limit": {"amount": 2}}]}
        )
        self.assertEqual(
            out, [("FAIL", "api:GET /p.items[0].limit.amount:value", "1 -> 2")]
        )


class _Handler(BaseHTTPRequestHandler):
    routes: ClassVar[dict] = {}
    seen_headers: ClassVar[list] = []

    def do_GET(self):
        _Handler.seen_headers.append(dict(self.headers))
        status, body = self.routes.get(self.path, (404, b""))
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


class FetchTests(CompatTestCase):
    def setUp(self):
        super().setUp()
        _Handler.routes = {
            "/api/v1/policies/POL-1": (200, b'{"policyNumber": "POL-1"}'),
            "/empty": (200, b""),
            "/boom": (500, b'{"error": "x"}'),
        }
        _Handler.seen_headers = []
        self.server = HTTPServer(("127.0.0.1", 0), _Handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.base = f"http://127.0.0.1:{self.server.server_port}"

    def test_ok_response_is_parsed(self):
        self.assertEqual(
            check_api.fetch(self.base, "/api/v1/policies/POL-1"),
            (200, {"policyNumber": "POL-1"}),
        )
        self.assertEqual(_Handler.seen_headers[0]["Accept"], "application/json")

    def test_error_status_has_no_body(self):
        self.assertEqual(check_api.fetch(self.base, "/missing"), (404, None))
        self.assertEqual(check_api.fetch(self.base, "/boom"), (500, None))

    def test_empty_body_is_none(self):
        self.assertEqual(check_api.fetch(self.base, "/empty"), (200, None))

    def test_auth_header_is_sent_when_configured(self):
        os.environ["COMPAT_AUTH_HEADER"] = "X-Compat-Trace:  run-42 "
        check_api.fetch(self.base, "/empty")
        self.assertEqual(_Handler.seen_headers[0]["X-Compat-Trace"], "run-42")

    def test_malformed_auth_header_is_ignored(self):
        os.environ["COMPAT_AUTH_HEADER"] = "no-colon-here"
        self.assertEqual(check_api.fetch(self.base, "/empty"), (200, None))
        self.assertNotIn("no-colon-here", json.dumps(_Handler.seen_headers))


class MainTests(CompatTestCase):
    SNAPSHOT: ClassVar[dict] = {
        "/api/v1/policies/POL-1": {
            "status": 200,
            "body": {"policyNumber": "POL-1", "lastUpdated": 1},
        },
        "/api/v1/policies/POL-9": {"status": 404, "body": None},
    }

    def setUp(self):
        super().setUp()
        self.snap_dir = os.path.join(self.tmp, "snapshots")
        self.patch(check_api, "SNAP_DIR", self.snap_dir)
        self.patch(check_api, "ENDPOINTS", list(self.SNAPSHOT))

    def write_snapshot(self):
        self.write_file(
            os.path.join("snapshots", "policies-v1.json"), json.dumps(self.SNAPSHOT)
        )

    def run_main(self, responses, *argv):
        fetch = mock.Mock(side_effect=lambda base, path: responses[path])
        self.patch(check_api, "fetch", fetch)
        self.patch(
            sys, "argv", ["check_api.py", "--base-url", "http://api.test", *argv]
        )
        code, out = run_quietly(check_api.main)
        return code, out, fetch

    def test_matching_responses_pass(self):
        self.write_snapshot()
        code, out, fetch = self.run_main(
            {
                "/api/v1/policies/POL-1": (
                    200,
                    {"policyNumber": "POL-1", "lastUpdated": 99, "riskTier": "A"},
                ),
                "/api/v1/policies/POL-9": (404, None),
            }
        )
        self.assertEqual(code, 0)
        self.assertIn("== REST API contract (GET /api/v1/policies): PASS", out)
        self.assertIn("NOTE      api:GET /api/v1/policies/POL-1.riskTier:added", out)
        fetch.assert_any_call("http://api.test", "/api/v1/policies/POL-9")

    def test_status_change_fails_without_comparing_body(self):
        self.write_snapshot()
        code, out, _ = self.run_main(
            {
                "/api/v1/policies/POL-1": (401, None),
                "/api/v1/policies/POL-9": (404, None),
            }
        )
        self.assertEqual(code, 1)
        self.assertIn(
            "FAIL      api:GET /api/v1/policies/POL-1:status: 200 -> 401", out
        )
        self.assertNotIn("policyNumber", out)

    def test_body_change_fails(self):
        self.write_snapshot()
        code, out, _ = self.run_main(
            {
                "/api/v1/policies/POL-1": (200, {"lastUpdated": 1}),
                "/api/v1/policies/POL-9": (404, {"error": "not found"}),
            }
        )
        self.assertEqual(code, 1)
        self.assertIn("api:GET /api/v1/policies/POL-1.policyNumber:removed", out)
        self.assertNotIn("POL-9", out)

    def test_record_writes_sorted_snapshot(self):
        code, out, _ = self.run_main(
            {
                "/api/v1/policies/POL-1": (
                    200,
                    {"policyNumber": "POL-1", "lastUpdated": 1},
                ),
                "/api/v1/policies/POL-9": (404, None),
            },
            "--record",
        )
        self.assertEqual(code, 0)
        path = os.path.join(self.snap_dir, "policies-v1.json")
        self.assertIn(f"recorded 2 responses to {path}", out)
        with open(path) as fh:
            text = fh.read()
        self.assertEqual(
            text, json.dumps(self.SNAPSHOT, indent=2, sort_keys=True) + "\n"
        )


class DefaultEndpointsTests(unittest.TestCase):
    def test_endpoints_and_snapshot_cover_policy_and_coverages_for_each_policy(self):
        expected = sorted(
            p
            for n in check_api.POLICIES
            for p in (f"/api/v1/policies/{n}", f"/api/v1/policies/{n}/coverages")
        )
        self.assertEqual(sorted(check_api.ENDPOINTS), expected)
        with open(
            os.path.join(
                os.path.dirname(check_api.__file__), "snapshots", "policies-v1.json"
            )
        ) as fh:
            self.assertEqual(sorted(json.load(fh)), expected)


if __name__ == "__main__":
    unittest.main()
