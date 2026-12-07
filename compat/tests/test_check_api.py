import io
import json
import os
import tempfile
import unittest
import urllib.error
from unittest import mock

from tests import _paths  # noqa: F401
import check_api as ca


class FakeResponse(io.BytesIO):
    status = 200

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class JtypeTests(unittest.TestCase):

    def test_json_type_names(self):
        self.assertEqual([ca.jtype(v) for v in (True, 1, 1.5, "s", [], {}, None)],
                         ["boolean", "number", "number", "string", "array", "object", "null"])


class CompareTests(unittest.TestCase):

    def findings(self, exp, act):
        out = []
        ca.compare(exp, act, "GET /p", out)
        return {(sev, fid) for sev, fid, _ in out}

    def test_equal_documents_and_int_float_equivalence(self):
        self.assertEqual(self.findings({"a": 1250.0, "b": [1, "x"]}, {"a": 1250, "b": [1, "x"]}), set())

    def test_type_change(self):
        self.assertEqual(self.findings({"a": 1}, {"a": "1"}), {("FAIL", "api:GET /p.a:type")})
        self.assertEqual(self.findings({"a": True}, {"a": 1}), {("FAIL", "api:GET /p.a:type")})

    def test_removed_and_added_fields(self):
        self.assertEqual(self.findings({"a": 1, "b": 2}, {"a": 1, "c": 3}),
                         {("FAIL", "api:GET /p.b:removed"), ("NOTE", "api:GET /p.c:added")})

    def test_value_change(self):
        self.assertEqual(self.findings({"a": "AC"}, {"a": "CN"}), {("FAIL", "api:GET /p.a:value")})

    def test_volatile_field_only_type_checked(self):
        self.assertEqual(self.findings({"lastUpdated": 1}, {"lastUpdated": 2}), set())
        self.assertEqual(self.findings({"lastUpdated": 1}, {"lastUpdated": "x"}),
                         {("FAIL", "api:GET /p.lastUpdated:type")})

    def test_array_length_and_element_paths(self):
        exp = [{"t": "DWEL"}, {"t": "PERS"}]
        self.assertEqual(self.findings(exp, [{"t": "DWEL"}]), {("FAIL", "api:GET /p:length")})
        self.assertEqual(self.findings(exp, [{"t": "PERS"}, {"t": "DWEL"}]),
                         {("FAIL", "api:GET /p[0].t:value"), ("FAIL", "api:GET /p[1].t:value")})


class FetchTests(unittest.TestCase):

    def test_returns_status_and_json_with_auth_header(self):
        seen = {}

        def urlopen(req, timeout):
            seen["req"] = req
            return FakeResponse(b'{"a": 1}')

        with mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "Authorization: Bearer t:1"}), \
                mock.patch.object(ca.urllib.request, "urlopen", urlopen):
            self.assertEqual(ca.fetch("http://h", "/p"), (200, {"a": 1}))
        self.assertEqual(seen["req"].full_url, "http://h/p")
        self.assertEqual(seen["req"].get_header("Authorization"), "Bearer t:1")
        self.assertEqual(seen["req"].get_header("Accept"), "application/json")

    def test_empty_body_and_malformed_auth_header(self):
        seen = {}

        def urlopen(req, timeout):
            seen["req"] = req
            return FakeResponse(b"")

        with mock.patch.dict(os.environ, {"COMPAT_AUTH_HEADER": "no-colon"}), \
                mock.patch.object(ca.urllib.request, "urlopen", urlopen):
            self.assertEqual(ca.fetch("http://h", "/p"), (200, None))
        self.assertEqual(seen["req"].header_items(), [("Accept", "application/json")])

    def test_http_error_returns_code(self):
        def urlopen(req, timeout):
            raise urllib.error.HTTPError(req.full_url, 404, "Not Found", {}, None)

        with mock.patch.object(ca.urllib.request, "urlopen", urlopen):
            self.assertEqual(ca.fetch("http://h", "/p"), (404, None))


class MainTests(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        patcher = mock.patch.object(ca, "SNAP_DIR", self.tmp.name)
        patcher.start()
        self.addCleanup(patcher.stop)

    def run_main(self, argv, responses):
        with mock.patch("sys.argv", ["check_api.py"] + argv), \
                mock.patch.object(ca, "fetch", lambda base, path: responses[path]), \
                mock.patch.object(ca, "report", lambda name, f: f), \
                mock.patch("builtins.print"):
            return ca.main()

    def test_record_writes_every_endpoint(self):
        responses = {p: (200, {"p": p}) for p in ca.ENDPOINTS}
        self.assertEqual(self.run_main(["--record"], responses), 0)
        with open(os.path.join(self.tmp.name, "policies-v1.json")) as fh:
            data = json.load(fh)
        self.assertEqual(set(data), set(ca.ENDPOINTS))
        self.assertEqual(data[ca.ENDPOINTS[0]], {"status": 200, "body": {"p": ca.ENDPOINTS[0]}})

    def test_compare_against_snapshots(self):
        snaps = {
            "/ok": {"status": 200, "body": {"a": 1}},
            "/changed": {"status": 200, "body": {"a": 1}},
            "/gone": {"status": 200, "body": {"a": 1}},
            "/missing": {"status": 404, "body": None},
        }
        with open(os.path.join(self.tmp.name, "policies-v1.json"), "w") as fh:
            json.dump(snaps, fh)
        responses = {"/ok": (200, {"a": 1}), "/changed": (200, {"a": 2}),
                     "/gone": (401, None), "/missing": (404, None)}
        findings = self.run_main([], responses)
        self.assertEqual({(s, f) for s, f, _ in findings},
                         {("FAIL", "api:GET /changed.a:value"), ("FAIL", "api:GET /gone:status")})


if __name__ == "__main__":
    unittest.main()
