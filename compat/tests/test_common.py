import json  # noqa: I001
import os
import unittest

from support import COMPAT_DIR, CompatTestCase, GitRepoTestCase, run_quietly
import common


class ReportTests(CompatTestCase):
    def test_no_findings_passes_with_placeholder_line(self):
        code, out = run_quietly(common.report, "Demo check", [])
        self.assertEqual(code, 0)
        self.assertIn("== Demo check: PASS", out)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_notes_only_pass(self):
        code, out = run_quietly(
            common.report, "Demo check", [("NOTE", "x:added", "additive")]
        )
        self.assertEqual(code, 0)
        self.assertIn("== Demo check: PASS", out)
        self.assertIn("NOTE      x:added: additive", out)

    def test_any_fail_fails_the_check(self):
        findings = [("NOTE", "x:added", "additive"), ("FAIL", "x:removed", "gone")]
        code, out = run_quietly(common.report, "Demo check", findings)
        self.assertEqual(code, 1)
        self.assertIn("== Demo check: FAIL", out)
        self.assertIn("FAIL      x:removed: gone", out)

    def test_allowed_fail_is_downgraded_to_approved(self):
        self.write_file(
            "allowed-changes.json",
            json.dumps(
                {
                    "allowed": [
                        {
                            "id": "x:removed",
                            "ticket": "AB-524",
                            "reason": "consumers migrated",
                        }
                    ]
                }
            ),
        )
        code, out = run_quietly(
            common.report, "Demo check", [("FAIL", "x:removed", "gone")]
        )
        self.assertEqual(code, 0)
        self.assertIn("== Demo check: PASS", out)
        self.assertIn(
            "APPROVED  x:removed: gone (ticket AB-524: consumers migrated)", out
        )

    def test_allow_list_only_covers_listed_ids(self):
        self.write_file(
            "allowed-changes.json", json.dumps({"allowed": [{"id": "x:removed"}]})
        )
        findings = [("FAIL", "x:removed", "gone"), ("FAIL", "y:removed", "also gone")]
        code, out = run_quietly(common.report, "Demo check", findings)
        self.assertEqual(code, 1)
        self.assertIn("APPROVED  x:removed: gone (ticket ?: )", out)
        self.assertIn("FAIL      y:removed: also gone", out)

    def test_writes_markdown_to_github_step_summary(self):
        summary = self.write_file("summary.md", "")
        os.environ["GITHUB_STEP_SUMMARY"] = summary
        run_quietly(common.report, "Demo check", [("FAIL", "x:removed", "gone")])
        run_quietly(common.report, "Other check", [])
        with open(summary) as fh:
            text = fh.read()
        self.assertIn("### Demo check: FAIL\n- `FAIL      x:removed: gone`\n", text)
        self.assertIn(
            "### Other check: PASS\n- `no compatibility-relevant changes found`\n", text
        )


class AllowedIdsTests(CompatTestCase):
    def test_missing_file_means_nothing_allowed(self):
        self.assertEqual(common.allowed_ids(), {})

    def test_entries_are_keyed_by_id(self):
        entry = {"id": "api:x", "ticket": "AB-1", "reason": "r"}
        self.write_file("allowed-changes.json", json.dumps({"allowed": [entry]}))
        self.assertEqual(common.allowed_ids(), {"api:x": entry})

    def test_file_without_allowed_key_is_empty(self):
        self.write_file("allowed-changes.json", "{}")
        self.assertEqual(common.allowed_ids(), {})

    def test_repo_allow_list_is_valid(self):
        with open(os.path.join(COMPAT_DIR, "allowed-changes.json")) as fh:
            data = json.load(fh)
        for entry in data["allowed"]:
            self.assertIn("id", entry)
            self.assertIn("ticket", entry)


class GitHelperTests(GitRepoTestCase):
    def setUp(self):
        super().setUp()
        self.commit_base(
            {"sql/a.sql": "base a\n", "sql/b.sql": "base b\n", "README.md": "readme\n"}
        )

    def test_base_and_head_file_contents(self):
        self.commit_head({"sql/a.sql": "head a\n"}, removed=["sql/b.sql"])
        self.assertEqual(common.base_file("sql/a.sql"), "base a\n")
        self.assertEqual(common.head_file("sql/a.sql"), "head a\n")
        self.assertEqual(common.base_file("sql/b.sql"), "base b\n")
        self.assertIsNone(common.head_file("sql/b.sql"))

    def test_base_file_missing_at_base_is_none(self):
        self.commit_head({"sql/new.sql": "new\n"})
        self.assertIsNone(common.base_file("sql/new.sql"))

    def test_merge_base_is_the_base_branch_commit(self):
        base = self.git("rev-parse", "main").strip()
        self.commit_head({"sql/a.sql": "head a\n"})
        self.assertEqual(common.merge_base(), base)

    def test_file_listings_filter_by_prefix(self):
        self.commit_head({"sql/c.sql": "c\n"}, removed=["sql/b.sql"])
        self.assertEqual(
            sorted(common.files_at_base("sql/")), ["sql/a.sql", "sql/b.sql"]
        )
        self.assertEqual(
            sorted(common.files_at_head("sql/")), ["sql/a.sql", "sql/c.sql"]
        )
        self.assertIn("README.md", common.files_at_head())


if __name__ == "__main__":
    unittest.main()
