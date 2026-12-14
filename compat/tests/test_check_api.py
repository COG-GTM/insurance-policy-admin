import io
import json
import os
import shutil
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock

from _helpers import run_quiet

import check_api as api


class FakeResponse(io.BytesIO):
    def __init__(self, status, body):
        super().__init__(body.encode())
        self.status = status

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class JtypeTests(unittest.TestCase):
    def test_json_types(self):
        self.assertEqual([api.jtype(v) for v in (True, 1, 1.5, "s", [], {}, None)],
                         ["boolean", "number", "number", "string", "array", "object", "null"])


class CompareTests(unittest.TestCase):
    def compare(self, exp, act):
        out = []
        api.compare(exp, act, "GET /p", out)
        return out

    def test_identical(self):
        body = {"a": 1, "b": [{"c": "x"}], "d": None}
        self.assertEqual(self.compare(body, json.loads(json.dumps(body))), [])

    def test_int_and_float_are_same_type(self):
        self.assertEqual(self.compare({"p": 1250.0}, {"p": 1250}), [])

    def test_type_change(self):
        out = self.compare({"p": 1250.0}, {"p": "1250.00"})
        self.assertEqual(out, [("FAIL", "api:GET /p.p:type", 'number -> string (1250.0 -> "1250.00")')])

    def test_removed_and_added_fields(self):
        out = self.compare({"a": 1, "b": 2}, {"a": 1, "c": 3})
        self.assertEqual(out, [("FAIL", "api:GET /p.b:removed", "field missing from response"),
                               ("NOTE", "api:GET /p.c:added", "additive field")])

    def test_value_change(self):
        self.assertEqual(self.compare({"s": "AC"}, {"s": "CN"}), [("FAIL", "api:GET /p.s:value", "'AC' -> 'CN'")])

    def test_volatile_field_type_checked_only(self):
        self.assertEqual(self.compare({"lastUpdated": 1}, {"lastUpdated": 2}), [])
        self.assertEqual(self.compare({"lastUpdated": 1}, {"lastUpdated": None})[0][1], "api:GET /p.lastUpdated:type")

    def test_array_length_and_element_paths(self):
        out = self.compare([{"t": "A"}, {"t": "B"}], [{"t": "B"}])
        self.assertEqual(out, [("FAIL", "api:GET /p:length", "2 -> 1 items"),
                               ("FAIL", "api:GET /p[0].t:value", "'A' -> 'B'")])


class FetchTests(unittest.TestCase):
    def test_returns_status_and_json(self):
        with mock.patch.dict(os.environ, {}, clear=True), \
                mock.patch("urllib.request.urlopen", return_value=FakeResponse(200, '{"a": 1}')) as uo:
            self.assertEqual(api.fetch("http://h", "/p"), (200, {"a": 1}))
        req = uo.call_args[0][0]
        self.assertEqual(req.full_url, "http://h/p")
        self.assertEqual(req.get_header("Accept"), "application/json")
        self.assertEqual(uo.call_args[1], {"timeout": 15})

    def test_empty_body_is_none(self):
        with mock.patch("urllib.request.urlopen", return_value=FakeResponse(204, "")):
            self.assertEqual(api.fetch("http://h", "/p"), (204, None))

    def test_http_error_returns_code(self):
        err = urllib.error.HTTPError("http://h/p", 404, "Not Found", {}, None)
        with mock.patch("urllib.request.urlopen", side_effect=err):
            self.assertEqual(api.fetch("http://h", "/p"), (404, None))

    def test_auth_header_added(self):
        with mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "Authorization: Bearer abc:def"}), \
                mock.patch("urllib.request.urlopen", return_value=FakeResponse(200, "{}")) as uo:
            api.fetch("http://h", "/p")
        self.assertEqual(uo.call_args[0][0].get_header("Authorization"), "Bearer abc:def")

    def test_malformed_auth_header_ignored(self):
        with mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "no-colon"}), \
                mock.patch("urllib.request.urlopen", return_value=FakeResponse(200, "{}")) as uo:
            api.fetch("http://h", "/p")
        self.assertEqual(uo.call_args[0][0].header_items(), [("Accept", "application/json")])


class MainTests(unittest.TestCase):
    def setUp(self):
        self.snap_dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.snap_dir)
        patcher = mock.patch.object(api, "SNAP_DIR", self.snap_dir)
        patcher.start()
        self.addCleanup(patcher.stop)
        allowed = mock.patch("common.allowed_ids", return_value={})
        allowed.start()
        self.addCleanup(allowed.stop)

    def write_snaps(self, snaps):
        with open(os.path.join(self.snap_dir, "policies-v1.json"), "w") as fh:
            json.dump(snaps, fh)

    def run_main(self, argv, responses):
        with mock.patch.object(sys, "argv", ["check_api.py", *argv]), \
                mock.patch.object(api, "fetch", side_effect=lambda base, path: responses[path]) as fetch:
            rc, out = run_quiet(api.main)
        return rc, out, fetch

    def test_matching_responses_pass(self):
        self.write_snaps({"/a": {"status": 200, "body": {"x": 1}}, "/missing": {"status": 404, "body": None}})
        rc, out, fetch = self.run_main(["--base-url", "http://svc"], {"/a": (200, {"x": 1, "y": 2}), "/missing": (404, None)})
        self.assertEqual(rc, 0)
        self.assertIn("NOTE      api:GET /a.y:added", out)
        fetch.assert_any_call("http://svc", "/a")

    def test_status_change_fails_without_body_compare(self):
        self.write_snaps({"/a": {"status": 200, "body": {"x": 1}}})
        rc, out, _ = self.run_main([], {"/a": (401, None)})
        self.assertEqual(rc, 1)
        self.assertIn("FAIL      api:GET /a:status: 200 -> 401", out)
        self.assertNotIn(":type", out)

    def test_body_change_fails(self):
        self.write_snaps({"/a": {"status": 200, "body": {"x": 1}}})
        rc, out, _ = self.run_main([], {"/a": (200, {"x": 2})})
        self.assertEqual(rc, 1)
        self.assertIn("api:GET /a.x:value", out)

    def test_default_base_url_from_env(self):
        self.write_snaps({"/a": {"status": 404, "body": None}})
        with mock.patch.dict(os.environ, {"COMPAT_BASE_URL": "http://env:1"}):
            # run_quiet drops only GITHUB_STEP_SUMMARY, so COMPAT_BASE_URL is kept
            _, _, fetch = self.run_main([], {"/a": (404, None)})
        fetch.assert_called_once_with("http://env:1", "/a")

    def test_record_writes_every_endpoint(self):
        os.rmdir(self.snap_dir)
        responses = {p: (200, {"p": p}) for p in api.ENDPOINTS}
        rc, out, _ = self.run_main(["--record"], responses)
        self.assertEqual(rc, 0)
        self.assertIn(f"recorded {len(api.ENDPOINTS)} responses", out)
        with open(os.path.join(self.snap_dir, "policies-v1.json")) as fh:
            text = fh.read()
        self.assertTrue(text.endswith("}\n"))
        data = json.loads(text)
        self.assertEqual(set(data), set(api.ENDPOINTS))
        self.assertEqual(data["/api/v1/policies/POL-00000001"], {"status": 200, "body": {"p": "/api/v1/policies/POL-00000001"}})

    def test_endpoints_cover_policy_and_coverages(self):
        self.assertEqual(len(api.ENDPOINTS), 2 * len(api.POLICIES))
        self.assertIn("/api/v1/policies/POL-99999999/coverages", api.ENDPOINTS)

    def test_committed_snapshot_matches_endpoint_list(self):
        with open(os.path.join(os.path.dirname(api.__file__), "snapshots", "policies-v1.json")) as fh:
            self.assertEqual(set(json.load(fh)), set(api.ENDPOINTS))


if __name__ == "__main__":
    unittest.main()
