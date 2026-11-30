import io
import json
import os
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock

from compat.tests.helpers import COMPAT_DIR, captured_stdout

sys.path.insert(0, os.path.join(COMPAT_DIR, "api"))
import check_api as A  # noqa: E402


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
        self.assertEqual([A.jtype(v) for v in (True, 1, 1.5, "s", [], {}, None)],
                         ["boolean", "number", "number", "string", "array", "object", "null"])


class CompareTests(unittest.TestCase):
    def compare(self, exp, act):
        out = []
        A.compare(exp, act, "GET /p", out)
        return out

    def test_equal_values_no_findings(self):
        self.assertEqual(self.compare({"a": 1, "b": [1, "x"]}, {"a": 1.0, "b": [1, "x"]}), [])

    def test_type_change_fails(self):
        out = self.compare({"a": 1250.0}, {"a": "1250.00"})
        self.assertEqual(out[0][:2], ("FAIL", "api:GET /p.a:type"))
        self.assertIn("number -> string", out[0][2])

    def test_value_change_fails(self):
        self.assertEqual(self.compare({"s": "AC"}, {"s": "EX"}), [("FAIL", "api:GET /p.s:value", "'AC' -> 'EX'")])

    def test_volatile_field_is_type_checked_only(self):
        self.assertEqual(self.compare({"lastUpdated": 1}, {"lastUpdated": 2}), [])
        self.assertEqual(self.compare({"lastUpdated": 1}, {"lastUpdated": "x"})[0][1], "api:GET /p.lastUpdated:type")

    def test_removed_and_added_fields(self):
        out = self.compare({"a": 1, "b": 2}, {"a": 1, "c": 3})
        self.assertIn(("FAIL", "api:GET /p.b:removed", "field missing from response"), out)
        self.assertIn(("NOTE", "api:GET /p.c:added", "additive field"), out)

    def test_array_length_and_items(self):
        out = self.compare([{"t": "DWEL"}, {"t": "PERS"}], [{"t": "DWEL"}])
        self.assertEqual(out, [("FAIL", "api:GET /p:length", "2 -> 1 items")])
        out = self.compare([{"t": "DWEL"}, {"t": "PERS"}], [{"t": "PERS"}, {"t": "DWEL"}])
        self.assertEqual([f[1] for f in out], ["api:GET /p[0].t:value", "api:GET /p[1].t:value"])

    def test_null_to_value_is_type_change(self):
        self.assertEqual(self.compare({"d": None}, {"d": "x"})[0][1], "api:GET /p.d:type")


class FetchTests(unittest.TestCase):
    def test_returns_status_and_json(self):
        with mock.patch.object(A.urllib.request, "urlopen", return_value=FakeResponse(200, '{"a": 1}')) as uo, \
                mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop("COMPAT_AUTH_HEADER", None)
            self.assertEqual(A.fetch("http://h", "/p"), (200, {"a": 1}))
        req = uo.call_args[0][0]
        self.assertEqual(req.full_url, "http://h/p")
        self.assertEqual(req.get_header("Accept"), "application/json")
        self.assertIsNone(req.get_header("Authorization"))

    def test_empty_body_is_none(self):
        with mock.patch.object(A.urllib.request, "urlopen", return_value=FakeResponse(204, "")):
            self.assertEqual(A.fetch("http://h", "/p"), (204, None))

    def test_auth_header_added(self):
        with mock.patch.object(A.urllib.request, "urlopen", return_value=FakeResponse(200, "[]")) as uo, \
                mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "Authorization:  Bearer abc "}):
            A.fetch("http://h", "/p")
        self.assertEqual(uo.call_args[0][0].get_header("Authorization"), "Bearer abc")

    def test_malformed_auth_header_ignored(self):
        with mock.patch.object(A.urllib.request, "urlopen", return_value=FakeResponse(200, "[]")) as uo, \
                mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "no-colon"}):
            A.fetch("http://h", "/p")
        self.assertEqual(uo.call_args[0][0].header_items(), [("Accept", "application/json")])

    def test_http_error_returns_code(self):
        err = urllib.error.HTTPError("http://h/p", 404, "Not Found", {}, io.BytesIO(b""))
        with mock.patch.object(A.urllib.request, "urlopen", side_effect=err):
            self.assertEqual(A.fetch("http://h", "/p"), (404, None))


class MainTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.snap_dir = os.path.join(tmp.name, "snaps")
        for p in (mock.patch.object(A, "SNAP_DIR", self.snap_dir),
                  mock.patch("common.allowed_ids", return_value={}),
                  mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": ""})):
            p.start()
            self.addCleanup(p.stop)

    def run_main(self, args, responses):
        with mock.patch.object(sys, "argv", ["check_api.py", *args]), \
                mock.patch.object(A, "fetch", side_effect=lambda base, path: responses[path]) as fetch, \
                captured_stdout() as out:
            code = A.main()
        return code, out.getvalue(), fetch

    def write_snap(self, data):
        os.makedirs(self.snap_dir)
        with open(os.path.join(self.snap_dir, "policies-v1.json"), "w") as fh:
            json.dump(data, fh)

    def test_record_writes_all_endpoints(self):
        responses = {p: (200, {"p": p}) for p in A.ENDPOINTS}
        code, out, fetch = self.run_main(["--record", "--base-url", "http://h:1"], responses)
        self.assertEqual(code, 0)
        self.assertIn(f"recorded {len(A.ENDPOINTS)} responses", out)
        self.assertEqual(fetch.call_args[0][0], "http://h:1")
        with open(os.path.join(self.snap_dir, "policies-v1.json")) as fh:
            snap = json.load(fh)
        self.assertEqual(set(snap), set(A.ENDPOINTS))
        self.assertEqual(snap["/api/v1/policies/POL-00000001"], {"status": 200, "body": {"p": "/api/v1/policies/POL-00000001"}})

    def test_matching_responses_pass(self):
        self.write_snap({"/a": {"status": 200, "body": {"x": 1}}, "/b": {"status": 404, "body": None}})
        code, out, _ = self.run_main([], {"/a": (200, {"x": 1, "y": 2}), "/b": (404, None)})
        self.assertEqual(code, 0)
        self.assertIn("NOTE      api:GET /a.y:added", out)

    def test_status_mismatch_fails_without_body_compare(self):
        self.write_snap({"/a": {"status": 200, "body": {"x": 1}}})
        code, out, _ = self.run_main([], {"/a": (500, None)})
        self.assertEqual(code, 1)
        self.assertIn("api:GET /a:status: 200 -> 500", out)
        self.assertNotIn(":type", out)

    def test_body_mismatch_fails(self):
        self.write_snap({"/a": {"status": 200, "body": {"x": 1}}})
        code, out, _ = self.run_main([], {"/a": (200, {"x": 2})})
        self.assertEqual(code, 1)
        self.assertIn("api:GET /a.x:value: 1 -> 2", out)

    def test_base_url_from_env(self):
        self.write_snap({"/a": {"status": 404, "body": None}})
        with mock.patch.dict(os.environ, {"COMPAT_BASE_URL": "http://env:9"}):
            _, _, fetch = self.run_main([], {"/a": (404, None)})
        fetch.assert_called_once_with("http://env:9", "/a")

    def test_recorded_snapshot_covers_contract_endpoints(self):
        with open(os.path.join(COMPAT_DIR, "api", "snapshots", "policies-v1.json")) as fh:
            snap = json.load(fh)
        self.assertEqual(set(snap), set(A.ENDPOINTS))
        self.assertEqual(snap["/api/v1/policies/POL-99999999"]["status"], 404)


if __name__ == "__main__":
    unittest.main()
