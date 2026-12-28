import unittest  # noqa: I001

from support import GitRepoTestCase, run_quietly
import check_security

# Sample lines are assembled at runtime so this file's own added lines never
# match the rules it tests.
PRIVATE_KEY = "-----BEGIN RSA " + "PRIVATE KEY-----"
SECRET = "db." + "password=" + "Sup3rS3cretValue"
SECRET_PLACEHOLDER = "db." + "password=" + "${DB2_PASSWORD}"
SECRET_CHANGEME = "db." + "password=" + "${DB2_" + "PASSWORD:changeme}"
SHORT_SECRET = "pass" + "word=" + "abc"
ACTUATOR = "management.security" + ".enabled=false"
ACTUATOR_WILDCARD = "management.endpoints.web" + ".exposure.include=*"
H2_CONSOLE = "spring.h2.console" + ".enabled=true"
FTP_STEP = "//XFER EXEC PGM=" + "FTP"
FTP_URL = "url=" + "ftp:" + "//feeds.acme.local/out"
PII = "private String " + "ssn" + "Last4;"
HARDCODED_RULE = "security:hardcoded-" + "secret"


class SecurityCheckTests(GitRepoTestCase):
    def run_check(self, files, base=None):
        self.commit_base(base or {"README.md": "base\n"})
        self.commit_head(files)
        return run_quietly(check_security.main)

    def test_clean_change_passes(self):
        code, out = self.run_check({"app/src/main/java/App.java": "class App {}\n"})
        self.assertEqual(code, 0)
        self.assertIn("== Security non-regression: PASS", out)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_private_key_fails_everywhere_even_in_tests(self):
        code, out = self.run_check(
            {"app/src/test/resources/key.pem": PRIVATE_KEY + "\n"}
        )
        self.assertEqual(code, 1)
        self.assertIn("security:private-key:app/src/test/resources/key.pem", out)

    def test_hardcoded_secret_fails_in_production_config(self):
        code, out = self.run_check(
            {"app/src/main/resources/application.properties": SECRET + "\n"}
        )
        self.assertEqual(code, 1)
        self.assertIn(
            f"{HARDCODED_RULE}:app/src/main/resources/application.properties", out
        )

    def test_hardcoded_secret_allowed_in_tests_and_local_profile(self):
        code, out = self.run_check(
            {
                "app/src/test/resources/application.properties": SECRET + "\n",
                "app/src/main/resources/application-local.properties": SECRET + "\n",
            }
        )
        self.assertEqual(code, 0)
        self.assertNotIn("hardcoded-secret", out)

    def test_placeholders_changeme_and_short_values_are_not_secrets(self):
        code, out = self.run_check(
            {
                "app/application.properties": f"{SECRET_PLACEHOLDER}\n{SECRET_CHANGEME}\n{SHORT_SECRET}"
                + "\n"
            }
        )
        self.assertEqual(code, 0)
        self.assertNotIn("hardcoded-secret", out)

    def test_exposed_actuator_fails_outside_local_profile(self):
        code, out = self.run_check(
            {
                "app/src/main/resources/application.properties": ACTUATOR
                + "\n"
                + ACTUATOR_WILDCARD
                + "\n"
            }
        )
        self.assertEqual(code, 1)
        self.assertEqual(
            out.count(
                "security:actuator-exposed:app/src/main/resources/application.properties"
            ),
            2,
        )

    def test_exposed_actuator_allowed_in_local_profile(self):
        code, _ = self.run_check(
            {"app/src/main/resources/application-local.properties": ACTUATOR + "\n"}
        )
        self.assertEqual(code, 0)

    def test_h2_console_fails_outside_local_profile(self):
        code, out = self.run_check(
            {"app/src/main/resources/application-prod.properties": H2_CONSOLE + "\n"}
        )
        self.assertEqual(code, 1)
        self.assertIn(
            "security:h2-console-enabled:app/src/main/resources/application-prod.properties",
            out,
        )

    def test_plaintext_ftp_fails(self):
        code, out = self.run_check(
            {"jcl/XFER.jcl": FTP_STEP + "\n", "app/feeds.properties": FTP_URL + "\n"}
        )
        self.assertEqual(code, 1)
        self.assertIn("security:plaintext-ftp:jcl/XFER.jcl", out)
        self.assertIn("security:plaintext-ftp:app/feeds.properties", out)

    def test_pii_field_is_a_note_in_application_code(self):
        code, out = self.run_check({"app/src/main/java/Holder.java": PII + "\n"})
        self.assertEqual(code, 0)
        self.assertIn("NOTE      security:pii-field:app/src/main/java/Holder.java", out)

    def test_pii_field_is_ignored_in_schema_and_copybooks(self):
        code, out = self.run_check(
            {
                "sql/ddl/holders.sql": PII + "\n",
                "cobol/copybooks/HOLDER.cpy": PII + "\n",
            }
        )
        self.assertEqual(code, 0)
        self.assertNotIn("pii-field", out)

    def test_only_added_lines_are_scanned(self):
        code, out = self.run_check(
            {"app/application.properties": "server.port=8080\n"},
            base={"app/application.properties": SECRET + "\nserver.port=80\n"},
        )
        self.assertEqual(code, 0)
        self.assertNotIn("hardcoded-secret", out)

    def test_deleted_files_are_not_scanned(self):
        self.commit_base({"app/application.properties": "server.port=80\n"})
        self.commit_head(removed=["app/application.properties"])
        code, _ = run_quietly(check_security.main)
        self.assertEqual(code, 0)

    def test_check_script_itself_is_exempt(self):
        code, _ = self.run_check({check_security.SELF: SECRET + "\n"})
        self.assertEqual(code, 0)

    def test_finding_message_is_trimmed_offending_line(self):
        code, out = self.run_check({"app/a.properties": "   " + SECRET + "   \n"})
        self.assertEqual(code, 1)
        self.assertIn(f"{HARDCODED_RULE}:app/a.properties: {SECRET}\n", out)

    def test_allow_list_approves_a_finding(self):
        self.write_file(
            "allowed-changes.json",
            '{"allowed": [{"id": "security:plaintext-ftp:jcl/XFER.jcl", "ticket": "AB-600", "reason": "legacy partner"}]}',
        )
        code, out = self.run_check({"jcl/XFER.jcl": FTP_STEP + "\n"})
        self.assertEqual(code, 0)
        self.assertIn("APPROVED  security:plaintext-ftp:jcl/XFER.jcl", out)

    def test_added_lines_yields_path_and_text(self):
        self.commit_base({"a.txt": "one\n"})
        self.commit_head({"a.txt": "one\ntwo\n", "b.txt": "three\n"})
        self.assertEqual(
            sorted(check_security.added_lines()), [("a.txt", "two"), ("b.txt", "three")]
        )


if __name__ == "__main__":
    unittest.main()
