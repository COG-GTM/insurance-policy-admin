import unittest
from unittest import mock

from _helpers import run_quiet

import check_security as sec

# Risky samples are assembled at runtime so this file's own lines don't trip the
# security gate when it scans the PR diff.
PW = "pass" + "word"
SECRET_LINE = PW + "=Sup3rS3cretValue"
KEY_LINE = "-----BEGIN RSA " + "PRIVATE KEY-----"
ACTUATOR_LINE = "management.security." + "enabled=false"
EXPOSE_ALL_LINE = "management.endpoints.web.exposure." + "include=*"
H2_LINE = "spring.h2.console." + "enabled=true"
FTP_LINE = "//STEP1 EXEC " + "PGM=" + "FTP"
SECRET_RULE = "hardcoded-" + "secret"
FTP_URL_LINE = "url=" + "ftp" + "://host/file"


def diff(*files):
    """files: (path, [added lines]) -> unified diff text like `git diff -U0`."""
    out = []
    for path, lines in files:
        out += [f"diff --git a/{path} b/{path}", f"--- a/{path}", f"+++ b/{path}", "@@ -1,0 +1,1 @@"]
        out += ["+" + l for l in lines]
        out.append("-removed line " + SECRET_LINE)
    return "\n".join(out) + "\n"


class SecurityTests(unittest.TestCase):
    def scan(self, diff_text):
        with mock.patch.object(sec, "merge_base", return_value="base"), \
                mock.patch.object(sec, "git", return_value=diff_text) as git, \
                mock.patch.object(sec, "report", side_effect=lambda name, f: f):
            findings = sec.main()
        git.assert_called_once_with("diff", "-U0", "--no-color", "base...HEAD")
        return findings

    def rules(self, findings):
        return {(sev, fid) for sev, fid, _ in findings}

    def test_added_lines_tracks_paths_and_skips_deleted_files_and_self(self):
        text = diff(("a.txt", ["one", "two"]), (sec.SELF, ["ignored"])) + "--- a/gone.txt\n+++ /dev/null\n+not a real add\n"
        with mock.patch.object(sec, "merge_base", return_value="b"), mock.patch.object(sec, "git", return_value=text):
            self.assertEqual(list(sec.added_lines()), [("a.txt", "one"), ("a.txt", "two")])

    def test_clean_diff_has_no_findings(self):
        self.assertEqual(self.scan(diff(("src/main/App.java", ["int x = 1;", PW + "=${DB2_PASSWORD}"]))), [])

    def test_hardcoded_secret(self):
        f = self.scan(diff(("app/src/main/resources/application.properties", [SECRET_LINE])))
        self.assertEqual(self.rules(f), {("FAIL", f"security:{SECRET_RULE}:app/src/main/resources/application.properties")})
        self.assertEqual(f[0][2], SECRET_LINE)

    def test_secret_allowed_placeholders(self):
        lines = [PW + "=changeme", PW + "=${X}", PW + "=short", "api_key: <set-me>"]
        self.assertEqual(self.scan(diff(("app/application.properties", lines))), [])

    def test_secret_variants(self):
        for line in ("api-" + "key: abcdef123456", "TOK" + "EN = 'abcdef123'", "pass" + "wd:abcdefg"):
            with self.subTest(line=line):
                self.assertEqual({r[1] for r in self.scan(diff(("cfg.yml", [line])))}, {f"security:{SECRET_RULE}:cfg.yml"})

    def test_local_and_test_paths_exempt_from_config_rules(self):
        lines = [SECRET_LINE, ACTUATOR_LINE, H2_LINE]
        self.assertEqual(self.scan(diff(("app/src/main/resources/application-local.properties", lines),
                                        ("app/src/test/resources/application.properties", lines))), [])

    def test_private_key_flagged_even_in_tests(self):
        f = self.scan(diff(("app/src/test/resources/key.pem", [KEY_LINE])))
        self.assertEqual(self.rules(f), {("FAIL", "security:private-key:app/src/test/resources/key.pem")})

    def test_actuator_and_h2_console(self):
        path = "app/src/main/resources/application.properties"
        f = self.scan(diff((path, [ACTUATOR_LINE, EXPOSE_ALL_LINE, H2_LINE])))
        self.assertEqual([fid for _, fid, _ in f], [f"security:actuator-exposed:{path}"] * 2 + [f"security:h2-console-enabled:{path}"])

    def test_plaintext_ftp(self):
        f = self.scan(diff(("jcl/SEND.jcl", [FTP_LINE]), ("app/src/test/Ftp.java", [FTP_URL_LINE])))
        self.assertEqual(self.rules(f), {("FAIL", "security:plaintext-ftp:jcl/SEND.jcl"),
                                         ("FAIL", "security:plaintext-ftp:app/src/test/Ftp.java")})

    def test_pii_is_note_outside_schema_and_tests(self):
        line = "private String ssn" + "Last4;"
        f = self.scan(diff(("app/src/main/Customer.java", [line]), ("sql/ddl/t.sql", [line]),
                           ("cobol/copybooks/C.cpy", [line]), ("compat/x.py", [line])))
        self.assertEqual(self.rules(f), {("NOTE", "security:pii-field:app/src/main/Customer.java")})

    def test_findings_truncated_to_120_chars(self):
        f = self.scan(diff(("jcl/X.jcl", ["   " + FTP_LINE + " " + "x" * 200])))
        self.assertEqual(len(f[0][2]), 120)
        self.assertTrue(f[0][2].startswith("//STEP1"))

    def test_main_fails_on_secret(self):
        with mock.patch.object(sec, "merge_base", return_value="b"), \
                mock.patch.object(sec, "git", return_value=diff(("a.properties", [SECRET_LINE]))), \
                mock.patch("common.allowed_ids", return_value={}):
            rc, out = run_quiet(sec.main)
        self.assertEqual(rc, 1)
        self.assertIn("== Security non-regression: FAIL", out)


if __name__ == "__main__":
    unittest.main()
