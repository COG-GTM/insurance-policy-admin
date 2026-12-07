import unittest
from unittest import mock

from tests import _paths  # noqa: F401
import check_schema as cs

BASE_DDL = """
-- comment with CREATE TABLE FAKE (X INT)
CREATE TABLE IF NOT EXISTS ACMEINS.POLICIES (
    POLICY_NUMBER   CHAR(12)      NOT NULL,
    TOTAL_PREMIUM   DECIMAL(11,2) DEFAULT 0,
    RISK_SCORE      SMALLINT,
    AGENT_CODE      VARCHAR(6),
    NOTE            CHAR(10),
    CONSTRAINT PK_POLICIES PRIMARY KEY (POLICY_NUMBER),
    PRIMARY KEY (POLICY_NUMBER)
);
CREATE TABLE ACMEINS.COVERAGES (
    POLICY_NUMBER   CHAR(12) NOT NULL
);
CREATE SEQUENCE ACMEINS.POLICY_SEQ START WITH 1 INCREMENT BY 1;
"""


def col(type_, length=None, scale=None, notnull=False, default=False):
    return {"type": type_, "len": length, "scale": scale, "notnull": notnull, "default": default, "raw": type_}


class ParseTests(unittest.TestCase):

    def test_strip_comments_removes_line_comments_only(self):
        self.assertEqual(cs.strip_comments("A -- x\nB"), "A \nB")

    def test_split_top_ignores_commas_inside_parentheses(self):
        self.assertEqual(cs.split_top("A DECIMAL(11,2), B INT ,, C CHAR(1)"),
                         ["A DECIMAL(11,2)", "B INT", "C CHAR(1)"])

    def test_parse_columns_types_and_flags(self):
        tables, _ = cs.parse(BASE_DDL)
        cols = tables["ACMEINS.POLICIES"]["cols"]
        self.assertEqual(set(cols), {"POLICY_NUMBER", "TOTAL_PREMIUM", "RISK_SCORE", "AGENT_CODE", "NOTE"})
        self.assertEqual(cols["POLICY_NUMBER"]["type"], "CHAR")
        self.assertEqual(cols["POLICY_NUMBER"]["len"], 12)
        self.assertTrue(cols["POLICY_NUMBER"]["notnull"])
        self.assertFalse(cols["POLICY_NUMBER"]["default"])
        self.assertEqual((cols["TOTAL_PREMIUM"]["len"], cols["TOTAL_PREMIUM"]["scale"]), (11, 2))
        self.assertTrue(cols["TOTAL_PREMIUM"]["default"])
        self.assertIsNone(cols["RISK_SCORE"]["len"])
        self.assertEqual(cols["TOTAL_PREMIUM"]["raw"], "DECIMAL(11,2) DEFAULT 0")

    def test_parse_named_constraints_only(self):
        tables, _ = cs.parse(BASE_DDL)
        self.assertEqual(tables["ACMEINS.POLICIES"]["constraints"], {"PRIMARY KEY:PK_POLICIES"})

    def test_parse_ignores_commented_tables_and_reads_sequences(self):
        tables, seqs = cs.parse(BASE_DDL)
        self.assertEqual(set(tables), {"ACMEINS.POLICIES", "ACMEINS.COVERAGES"})
        self.assertEqual(seqs, {"ACMEINS.POLICY_SEQ": "START WITH 1 INCREMENT BY 1"})

    def test_parse_none_is_empty(self):
        self.assertEqual(cs.parse(None), ({}, {}))

    def test_parse_skips_single_token_parts(self):
        tables, _ = cs.parse("CREATE TABLE T (A INT, B)")
        self.assertEqual(set(tables["T"]["cols"]), {"A"})


class NarrowedTests(unittest.TestCase):

    def test_char_length(self):
        self.assertTrue(cs.narrowed(col("CHAR", 10), col("CHAR", 8)))
        self.assertFalse(cs.narrowed(col("CHAR", 10), col("CHAR", 12)))
        self.assertFalse(cs.narrowed(col("DATE"), col("DATE")))

    def test_decimal_scale_and_integer_digits(self):
        self.assertTrue(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 1)))
        self.assertTrue(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 4)))
        self.assertFalse(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 13, 2)))
        self.assertFalse(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 12, 3)))

    def test_integer_rank(self):
        self.assertTrue(cs.narrowed(col("INTEGER"), col("SMALLINT")))
        self.assertFalse(cs.narrowed(col("SMALLINT"), col("BIGINT")))
        self.assertFalse(cs.narrowed(col("INT"), col("INTEGER")))

    def test_char_varchar_interchange(self):
        self.assertFalse(cs.narrowed(col("CHAR", 6), col("VARCHAR", 6)))
        self.assertTrue(cs.narrowed(col("VARCHAR", 40), col("CHAR", 20)))

    def test_unrelated_type_change_is_incompatible(self):
        self.assertTrue(cs.narrowed(col("DATE"), col("TIMESTAMP")))

    def test_schema_files_filter(self):
        files = ["sql/ddl/a.sql", "x/src/main/resources/schema.sql", "x/src/main/resources/data.sql", "sql/readme.md"]
        self.assertEqual(cs.schema_files(lambda: files), ["sql/ddl/a.sql", "x/src/main/resources/schema.sql"])


class MainTests(unittest.TestCase):

    def run_main(self, base, head, base_files=None):
        """base/head: path -> sql text (None = absent at head)."""
        files = base_files or list(base)
        with mock.patch.object(cs, "files_at_base", lambda prefix="": files), \
                mock.patch.object(cs, "files_at_head", lambda prefix="": list(head)), \
                mock.patch.object(cs, "base_file", lambda p: base.get(p)), \
                mock.patch.object(cs, "head_file", lambda p: head.get(p)), \
                mock.patch.object(cs, "report", lambda name, f: f):
            return {(sev, fid) for sev, fid, _ in cs.main()}

    def test_identical_schema_has_no_findings(self):
        self.assertEqual(self.run_main({"sql/a.sql": BASE_DDL}, {"sql/a.sql": BASE_DDL}), set())

    def test_breaking_changes_are_failures(self):
        head = """
        CREATE TABLE ACMEINS.POLICIES (
            POLICY_NUMBER CHAR(10) NOT NULL,
            TOTAL_PREMIUM DATE,
            RISK_SCORE SMALLINT NOT NULL,
            NOTE CHAR(10),
            NEW_REQ CHAR(1) NOT NULL,
            NEW_DEF CHAR(1) NOT NULL DEFAULT 'N',
            NEW_OPT CHAR(1)
        );
        CREATE SEQUENCE ACMEINS.POLICY_SEQ START WITH 1 INCREMENT BY 2;
        """
        got = self.run_main({"sql/a.sql": BASE_DDL}, {"sql/a.sql": head})
        self.assertEqual(got, {
            ("FAIL", "schema:ACMEINS.COVERAGES:table-dropped"),
            ("FAIL", "schema:ACMEINS.POLICIES.POLICY_NUMBER:type-narrowed"),
            ("FAIL", "schema:ACMEINS.POLICIES.TOTAL_PREMIUM:type-changed"),
            ("FAIL", "schema:ACMEINS.POLICIES.RISK_SCORE:made-not-null"),
            ("FAIL", "schema:ACMEINS.POLICIES.AGENT_CODE:column-dropped"),
            ("FAIL", "schema:ACMEINS.POLICIES.NEW_REQ:new-required-column"),
            ("NOTE", "schema:ACMEINS.POLICIES.NEW_DEF:column-added"),
            ("NOTE", "schema:ACMEINS.POLICIES.NEW_OPT:column-added"),
            ("FAIL", "schema:ACMEINS.POLICIES:PRIMARY KEY:PK_POLICIES:constraint-removed"),
            ("FAIL", "schema:ACMEINS.POLICY_SEQ:sequence-changed"),
        })

    def test_not_null_with_default_is_allowed(self):
        head = BASE_DDL.replace("RISK_SCORE      SMALLINT,", "RISK_SCORE SMALLINT NOT NULL DEFAULT 0,")
        self.assertEqual(self.run_main({"sql/a.sql": BASE_DDL}, {"sql/a.sql": head}), set())

    def test_sequence_dropped(self):
        head = BASE_DDL.split("CREATE SEQUENCE")[0]
        self.assertEqual(self.run_main({"sql/a.sql": BASE_DDL}, {"sql/a.sql": head}),
                         {("FAIL", "schema:ACMEINS.POLICY_SEQ:sequence-dropped")})

    def test_removed_schema_file(self):
        self.assertEqual(self.run_main({"sql/a.sql": BASE_DDL}, {}),
                         {("FAIL", "schema:sql/a.sql:file-removed")})

    def test_removed_file_without_tables_is_ignored(self):
        self.assertEqual(self.run_main({"sql/a.sql": "-- empty"}, {}), set())

    def test_applied_migration_edits_fail(self):
        mig = "db/src/main/resources/db/migration/V1__init.sql"
        same = "db/src/main/resources/db/migration/V2__more.sql"
        base = {mig: "CREATE TABLE T (A INT);", same: "SELECT 1;"}
        head = {mig: "CREATE TABLE T (A BIGINT);", same: "SELECT 1;"}
        self.assertEqual(self.run_main(base, head),
                         {("FAIL", f"schema:{mig}:applied-migration-modified")})


if __name__ == "__main__":
    unittest.main()
