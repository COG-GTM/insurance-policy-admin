import json
import os
import tempfile
import unittest
from unittest import mock

from tests import _paths  # noqa: F401
import common


class CommonTests(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def write_allowed(self, entries):
        path = os.path.join(self.tmp.name, "allowed.json")
        with open(path, "w") as fh:
            json.dump({"allowed": entries}, fh)
        return path

    def report(self, findings, allowed_file, env=None):
        with mock.patch.object(common, "ALLOWED_FILE", allowed_file), \
                mock.patch.dict(os.environ, env or {}, clear=False), \
                mock.patch("builtins.print") as printed:
            if not env:
                os.environ.pop("GITHUB_STEP_SUMMARY", None)
            code = common.report("Check", findings)
        return code, [c.args[0] for c in printed.call_args_list]

    def test_allowed_ids_missing_file(self):
        with mock.patch.object(common, "ALLOWED_FILE", os.path.join(self.tmp.name, "nope.json")):
            self.assertEqual(common.allowed_ids(), {})

    def test_allowed_ids_indexed_by_id(self):
        path = self.write_allowed([{"id": "a", "ticket": "AB-1"}, {"id": "b"}])
        with mock.patch.object(common, "ALLOWED_FILE", path):
            self.assertEqual(common.allowed_ids(), {"a": {"id": "a", "ticket": "AB-1"}, "b": {"id": "b"}})

    def test_report_no_findings_passes(self):
        code, lines = self.report([], self.write_allowed([]))
        self.assertEqual(code, 0)
        self.assertEqual(lines, ["== Check: PASS", "  no compatibility-relevant changes found"])

    def test_report_notes_do_not_fail(self):
        code, lines = self.report([("NOTE", "n1", "additive")], self.write_allowed([]))
        self.assertEqual(code, 0)
        self.assertEqual(lines[1], "  NOTE      n1: additive")

    def test_report_unapproved_fail(self):
        code, lines = self.report([("FAIL", "f1", "broken"), ("NOTE", "n1", "x")], self.write_allowed([]))
        self.assertEqual(code, 1)
        self.assertEqual(lines[0], "== Check: FAIL")
        self.assertIn("  FAIL      f1: broken", lines)

    def test_report_approved_fail_is_downgraded(self):
        path = self.write_allowed([{"id": "f1", "ticket": "AB-524", "reason": "auth added"}, {"id": "f2"}])
        code, lines = self.report([("FAIL", "f1", "broken"), ("FAIL", "f2", "other")], path)
        self.assertEqual(code, 0)
        self.assertEqual(lines[1:], ["  APPROVED  f1: broken (ticket AB-524: auth added)",
                                     "  APPROVED  f2: other (ticket ?: )"])

    def test_approval_does_not_apply_to_notes(self):
        code, lines = self.report([("NOTE", "n1", "x")], self.write_allowed([{"id": "n1", "ticket": "T"}]))
        self.assertEqual(code, 0)
        self.assertEqual(lines[1], "  NOTE      n1: x")

    def test_report_appends_github_step_summary(self):
        summary = os.path.join(self.tmp.name, "summary.md")
        self.report([("FAIL", "f1", "broken")], self.write_allowed([]), {"GITHUB_STEP_SUMMARY": summary})
        self.report([], self.write_allowed([]), {"GITHUB_STEP_SUMMARY": summary})
        with open(summary) as fh:
            self.assertEqual(fh.read(), "### Check: FAIL\n- `FAIL      f1: broken`\n\n"
                                        "### Check: PASS\n- `no compatibility-relevant changes found`\n\n")

    def test_head_file_reads_existing_and_missing(self):
        self.assertIn("compat", common.head_file("compat/README.md"))
        self.assertIsNone(common.head_file("compat/does-not-exist.txt"))

    def test_exit_with(self):
        with self.assertRaises(SystemExit) as ctx:
            common.exit_with(3)
        self.assertEqual(ctx.exception.code, 3)


if __name__ == "__main__":
    unittest.main()
