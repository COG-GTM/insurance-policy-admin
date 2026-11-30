import unittest
from unittest import mock

from compat.tests.helpers import captured_stdout
import check_security as C

# Trigger strings are split so this file does not trip the gate itself.
SECRET_LINE = "db.pass" + "word=hunter2hunter2"
ACTUATOR_LINE = "management.security." + "enabled=false"
H2_LINE = "spring.h2.console." + "enabled=true"
KEY_LINE = "-----BEGIN RSA " + "PRIVATE KEY-----"
FTP_LINE = "//STEP2 EXEC PGM=" + "FTP,PARM='host'"


def diff(*files):
    out = []
    for path, lines in files:
        out.append("diff --git a/x b/x")
        out.append("+++ " + ("b/" + path if path else "/dev/null"))
        out.append("@@ -0,0 +1 @@")
        out.extend("+" + l for l in lines)
    return "\n".join(out) + "\n"


class AddedLinesTests(unittest.TestCase):
    def lines(self, text):
        with mock.patch.object(C, "merge_base", return_value="abc"), \
                mock.patch.object(C, "git", return_value=text) as git:
            result = list(C.added_lines())
        git.assert_called_once_with("diff", "-U0", "--no-color", "abc...HEAD")
        return result

    def test_yields_added_lines_with_path(self):
        text = diff(("a.txt", ["one", "two"])) + "-removed\n context\n"
        self.assertEqual(self.lines(text), [("a.txt", "one"), ("a.txt", "two")])

    def test_skips_deleted_files_and_self(self):
        text = diff((None, ["gone"]), (C.SELF, ["rule"]), ("b.txt", ["kept"]))
        self.assertEqual(self.lines(text), [("b.txt", "kept")])


class MainTests(unittest.TestCase):
    def run_main(self, *files):
        with mock.patch.object(C, "merge_base", return_value="abc"), \
                mock.patch.object(C, "git", return_value=diff(*files)), \
                mock.patch("common.allowed_ids", return_value={}), \
                mock.patch.dict("os.environ", {"GITHUB_STEP_SUMMARY": ""}), \
                captured_stdout() as out:
            code = C.main()
        return code, out.getvalue()

    def test_clean_diff_passes(self):
        code, out = self.run_main(("README.md", ["just docs"]))
        self.assertEqual(code, 0)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_hardcoded_secret_fails_in_main_config(self):
        path = "svc/src/main/resources/application.properties"
        code, out = self.run_main((path, [SECRET_LINE]))
        self.assertEqual(code, 1)
        self.assertIn(f"security:hardcoded-secret:{path}", out)

    def test_placeholder_and_changeme_secrets_pass(self):
        code, _ = self.run_main(("app.properties", ["db.pass" + "word=${DB2_PASSWORD:x}", "db.pass" + "word=changeme"]))
        self.assertEqual(code, 0)

    def test_short_secret_value_passes(self):
        code, _ = self.run_main(("app.properties", ["tok" + "en=abc"]))
        self.assertEqual(code, 0)

    def test_secret_allowed_in_local_and_test_files(self):
        code, _ = self.run_main(
            ("svc/src/main/resources/application-local.properties", [SECRET_LINE, ACTUATOR_LINE, H2_LINE]),
            ("svc/src/test/resources/application.properties", [SECRET_LINE]))
        self.assertEqual(code, 0)

    def test_actuator_and_h2_console_fail_in_prod_config(self):
        path = "svc/src/main/resources/application.properties"
        code, out = self.run_main((path, [ACTUATOR_LINE, H2_LINE]))
        self.assertEqual(code, 1)
        self.assertIn(f"security:actuator-exposed:{path}", out)
        self.assertIn(f"security:h2-console-enabled:{path}", out)

    def test_actuator_wildcard_exposure_fails(self):
        code, out = self.run_main(("app.properties", ["management.endpoints.web.exposure." + "include=*"]))
        self.assertEqual(code, 1)
        self.assertIn("security:actuator-exposed", out)

    def test_private_key_and_ftp_fail_even_in_tests(self):
        code, out = self.run_main(("svc/src/test/resources/key.pem", [KEY_LINE]), ("jcl/SEND.jcl", [FTP_LINE]))
        self.assertEqual(code, 1)
        self.assertIn("security:private-key:svc/src/test/resources/key.pem", out)
        self.assertIn("security:plaintext-ftp:jcl/SEND.jcl", out)

    def test_pii_field_is_note_outside_schema(self):
        code, out = self.run_main(("svc/src/main/java/Dto.java", ["private String ssnLast4;"]),
                                  ("sql/ddl/x.sql", ["SSN_LAST4 CHAR(4),"]))
        self.assertEqual(code, 0)
        self.assertIn("NOTE      security:pii-field:svc/src/main/java/Dto.java", out)
        self.assertNotIn("sql/ddl/x.sql", out)

    def test_finding_message_is_truncated(self):
        code, out = self.run_main(("app.properties", [SECRET_LINE + "x" * 200]))
        self.assertEqual(code, 1)
        line = next(l for l in out.splitlines() if "hardcoded-secret" in l)
        self.assertLessEqual(len(line.split(": ", 1)[1]), 120)


if __name__ == "__main__":
    unittest.main()
