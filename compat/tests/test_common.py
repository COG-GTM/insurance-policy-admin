import json
import os
import tempfile
import unittest
from unittest import mock

from _helpers import run_quiet

import common


class AllowedIdsTests(unittest.TestCase):
    def test_missing_file_returns_empty(self):
        with mock.patch.object(common, "ALLOWED_FILE", "/nonexistent/allowed.json"):
            self.assertEqual(common.allowed_ids(), {})

    def test_entries_indexed_by_id(self):
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as fh:
            json.dump({"allowed": [{"id": "a", "ticket": "AB-1"}, {"id": "b", "ticket": "AB-2"}]}, fh)
        self.addCleanup(os.unlink, fh.name)
        with mock.patch.object(common, "ALLOWED_FILE", fh.name):
            ids = common.allowed_ids()
        self.assertEqual(set(ids), {"a", "b"})
        self.assertEqual(ids["b"]["ticket"], "AB-2")

    def test_file_without_allowed_key_returns_empty(self):
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as fh:
            json.dump({}, fh)
        self.addCleanup(os.unlink, fh.name)
        with mock.patch.object(common, "ALLOWED_FILE", fh.name):
            self.assertEqual(common.allowed_ids(), {})


class ReportTests(unittest.TestCase):
    def setUp(self):
        patcher = mock.patch.object(common, "allowed_ids", return_value={})
        self.allowed = patcher.start()
        self.addCleanup(patcher.stop)

    def test_no_findings_passes(self):
        rc, out = run_quiet(common.report, "Check", [])
        self.assertEqual(rc, 0)
        self.assertIn("== Check: PASS", out)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_fail_finding_fails(self):
        rc, out = run_quiet(common.report, "Check", [("FAIL", "x:1", "broke it")])
        self.assertEqual(rc, 1)
        self.assertIn("== Check: FAIL", out)
        self.assertIn("FAIL      x:1: broke it", out)

    def test_note_only_passes(self):
        rc, out = run_quiet(common.report, "Check", [("NOTE", "x:2", "fyi")])
        self.assertEqual(rc, 0)
        self.assertIn("NOTE      x:2: fyi", out)

    def test_allowed_fail_is_approved(self):
        self.allowed.return_value = {"x:1": {"id": "x:1", "ticket": "AB-524", "reason": "auth"}}
        rc, out = run_quiet(common.report, "Check", [("FAIL", "x:1", "broke it")])
        self.assertEqual(rc, 0)
        self.assertIn("APPROVED  x:1: broke it (ticket AB-524: auth)", out)

    def test_allowed_entry_without_ticket(self):
        self.allowed.return_value = {"x:1": {"id": "x:1"}}
        rc, out = run_quiet(common.report, "Check", [("FAIL", "x:1", "m")])
        self.assertEqual(rc, 0)
        self.assertIn("(ticket ?: )", out)

    def test_allow_list_does_not_hide_other_failures(self):
        self.allowed.return_value = {"x:1": {"ticket": "AB-1"}}
        rc, _ = run_quiet(common.report, "Check", [("FAIL", "x:1", "a"), ("FAIL", "x:2", "b")])
        self.assertEqual(rc, 1)

    def test_writes_github_step_summary(self):
        with tempfile.NamedTemporaryFile("w", delete=False) as fh:
            pass
        self.addCleanup(os.unlink, fh.name)
        with mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": fh.name}), \
                mock.patch("sys.stdout"):
            rc = common.report("Layouts", [("FAIL", "id:1", "msg")])
        self.assertEqual(rc, 1)
        with open(fh.name) as f:
            text = f.read()
        self.assertIn("### Layouts: FAIL", text)
        self.assertIn("- `FAIL      id:1: msg`", text)


class GitHelperTests(unittest.TestCase):
    def test_head_file_missing_returns_none(self):
        self.assertIsNone(common.head_file("does/not/exist.txt"))

    def test_head_file_reads_tracked_file(self):
        self.assertIn('"allowed"', common.head_file("compat/allowed-changes.json"))

    def test_files_at_head_filters_by_prefix(self):
        files = common.files_at_head("compat/")
        self.assertIn("compat/common.py", files)
        self.assertTrue(all(f.startswith("compat/") for f in files))

    def test_base_file_none_when_git_show_fails(self):
        with mock.patch.object(common, "merge_base", return_value="HEAD"):
            self.assertIsNone(common.base_file("no/such/path.sql"))
            self.assertIn("def report", common.base_file("compat/common.py"))

    def test_files_at_base_lists_tree_at_merge_base(self):
        with mock.patch.object(common, "merge_base", return_value="HEAD"):
            files = common.files_at_base("compat/")
        self.assertIn("compat/common.py", files)

    def test_merge_base_uses_base_ref(self):
        with mock.patch.object(common, "git", return_value="abc123\n") as git:
            self.assertEqual(common.merge_base(), "abc123")
        git.assert_called_once_with("merge-base", common.BASE_REF, "HEAD")

    def test_exit_with_exits(self):
        with self.assertRaises(SystemExit) as cm:
            common.exit_with(3)
        self.assertEqual(cm.exception.code, 3)


if __name__ == "__main__":
    unittest.main()
