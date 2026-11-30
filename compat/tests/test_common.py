import json
import os
import tempfile
import unittest
from unittest import mock

from compat.tests.helpers import captured_stdout
import common


class AllowedIdsTests(unittest.TestCase):
    def test_missing_file_returns_empty(self):
        with mock.patch.object(common, "ALLOWED_FILE", "/nonexistent/allowed.json"):
            self.assertEqual(common.allowed_ids(), {})

    def test_entries_indexed_by_id(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "allowed.json")
            with open(path, "w") as fh:
                json.dump({"allowed": [{"id": "a", "ticket": "AB-1"}, {"id": "b", "ticket": "AB-2"}]}, fh)
            with mock.patch.object(common, "ALLOWED_FILE", path):
                ids = common.allowed_ids()
        self.assertEqual(set(ids), {"a", "b"})
        self.assertEqual(ids["b"]["ticket"], "AB-2")

    def test_file_without_allowed_key_returns_empty(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "allowed.json")
            with open(path, "w") as fh:
                fh.write("{}")
            with mock.patch.object(common, "ALLOWED_FILE", path):
                self.assertEqual(common.allowed_ids(), {})


class ReportTests(unittest.TestCase):
    def setUp(self):
        env = mock.patch.dict(os.environ, {}, clear=False)
        env.start()
        os.environ.pop("GITHUB_STEP_SUMMARY", None)
        self.addCleanup(env.stop)

    def run_report(self, findings, allowed=None):
        with mock.patch.object(common, "allowed_ids", return_value=allowed or {}), captured_stdout() as out:
            code = common.report("Check", findings)
        return code, out.getvalue()

    def test_no_findings_passes(self):
        code, out = self.run_report([])
        self.assertEqual(code, 0)
        self.assertIn("== Check: PASS", out)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_fail_finding_fails(self):
        code, out = self.run_report([("FAIL", "x:1", "broken")])
        self.assertEqual(code, 1)
        self.assertIn("== Check: FAIL", out)
        self.assertIn("FAIL      x:1: broken", out)

    def test_note_only_passes(self):
        code, out = self.run_report([("NOTE", "x:2", "fyi")])
        self.assertEqual(code, 0)
        self.assertIn("NOTE      x:2: fyi", out)

    def test_allowed_fail_is_approved(self):
        code, out = self.run_report(
            [("FAIL", "x:1", "broken")], {"x:1": {"ticket": "AB-516", "reason": "planned"}})
        self.assertEqual(code, 0)
        self.assertIn("APPROVED  x:1: broken (ticket AB-516: planned)", out)

    def test_allowed_entry_without_ticket(self):
        code, out = self.run_report([("FAIL", "x:1", "m")], {"x:1": {}})
        self.assertEqual(code, 0)
        self.assertIn("(ticket ?: )", out)

    def test_allowed_does_not_mask_other_fails(self):
        code, _ = self.run_report(
            [("FAIL", "x:1", "a"), ("FAIL", "x:2", "b")], {"x:1": {"ticket": "T"}})
        self.assertEqual(code, 1)

    def test_writes_github_step_summary(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "summary.md")
            os.environ["GITHUB_STEP_SUMMARY"] = path
            self.run_report([("FAIL", "x:1", "broken")])
            self.run_report([])
            with open(path) as fh:
                text = fh.read()
        self.assertIn("### Check: FAIL\n- `FAIL      x:1: broken`", text)
        self.assertIn("### Check: PASS\n- `no compatibility-relevant changes found`", text)


class GitHelperTests(unittest.TestCase):
    def test_head_file_reads_tracked_file(self):
        self.assertIn("compat-static", common.head_file("Makefile"))

    def test_head_file_missing_returns_none(self):
        self.assertIsNone(common.head_file("does/not/exist.txt"))

    def test_base_file_missing_returns_none(self):
        with mock.patch.object(common, "merge_base", return_value="HEAD"):
            self.assertIsNone(common.base_file("does/not/exist.txt"))
            self.assertIn("compat-static", common.base_file("Makefile"))

    def test_files_at_head_filters_by_prefix(self):
        files = common.files_at_head("compat/")
        self.assertIn("compat/common.py", files)
        self.assertTrue(all(f.startswith("compat/") for f in files))

    def test_files_at_base_filters_by_prefix(self):
        with mock.patch.object(common, "merge_base", return_value="HEAD"):
            files = common.files_at_base("sql/")
        self.assertIn("sql/ddl/create-tables.sql", files)
        self.assertTrue(all(f.startswith("sql/") for f in files))

    def test_exit_with_exits_with_code(self):
        with self.assertRaises(SystemExit) as cm:
            common.exit_with(3)
        self.assertEqual(cm.exception.code, 3)


if __name__ == "__main__":
    unittest.main()
