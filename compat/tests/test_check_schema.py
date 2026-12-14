import unittest
from unittest import mock

from _helpers import run_quiet

import check_schema as cs

BASE_SQL = """
-- policy master
CREATE TABLE ACMEINS.POLICIES (
    POLICY_NUMBER   CHAR(12)      NOT NULL,
    POLICY_TYPE     CHAR(3)       NOT NULL,
    AGENT_CODE      VARCHAR(6),
    TOTAL_PREMIUM   DECIMAL(11,2) DEFAULT 0,
    RENEWAL_COUNT   INTEGER       DEFAULT 0,
    CONSTRAINT PK_POLICIES PRIMARY KEY (POLICY_NUMBER),
    CONSTRAINT FK_POL_HOLDER FOREIGN KEY (POLICY_NUMBER) REFERENCES X (Y)
);
CREATE SEQUENCE ACMEINS.POLICY_SEQ START WITH 1 INCREMENT BY 1;
"""


class ParseTests(unittest.TestCase):
    def test_strip_comments(self):
        self.assertEqual(cs.strip_comments("a -- hidden\nb"), "a \nb")

    def test_split_top_ignores_nested_commas(self):
        self.assertEqual(cs.split_top("A DECIMAL(11,2), B CHAR(1) ,, "), ["A DECIMAL(11,2)", "B CHAR(1)"])

    def test_parse_columns_and_types(self):
        tables, seqs = cs.parse(BASE_SQL)
        cols = tables["ACMEINS.POLICIES"]["cols"]
        self.assertEqual(list(cols), ["POLICY_NUMBER", "POLICY_TYPE", "AGENT_CODE", "TOTAL_PREMIUM", "RENEWAL_COUNT"])
        self.assertEqual(cols["POLICY_NUMBER"], {"type": "CHAR", "len": 12, "scale": None, "notnull": True,
                                                 "default": False, "raw": "CHAR(12) NOT NULL"})
        self.assertEqual((cols["TOTAL_PREMIUM"]["len"], cols["TOTAL_PREMIUM"]["scale"]), (11, 2))
        self.assertTrue(cols["TOTAL_PREMIUM"]["default"])
        self.assertIsNone(cols["RENEWAL_COUNT"]["len"])
        self.assertEqual(seqs, {"ACMEINS.POLICY_SEQ": "START WITH 1 INCREMENT BY 1"})

    def test_parse_named_constraints(self):
        tables, _ = cs.parse(BASE_SQL)
        self.assertEqual(tables["ACMEINS.POLICIES"]["constraints"],
                         {"PRIMARY KEY:PK_POLICIES", "FOREIGN KEY:FK_POL_HOLDER"})

    def test_parse_unnamed_constraint_and_if_not_exists(self):
        tables, _ = cs.parse("create table if not exists t (a int, PRIMARY KEY (a), lonely);")
        self.assertEqual(list(tables["T"]["cols"]), ["A"])
        self.assertEqual(tables["T"]["constraints"], set())

    def test_parse_none_and_empty(self):
        self.assertEqual(cs.parse(None), ({}, {}))
        self.assertEqual(cs.parse(""), ({}, {}))

    def test_parse_real_schema_files(self):
        tables, _ = cs.parse(cs.head_file("java-facade/src/main/resources/schema.sql"))
        self.assertIn("ACMEINS.POLICIES", tables)
        self.assertTrue(tables["ACMEINS.POLICIES"]["cols"]["UPDATED_BY"]["notnull"])


def col(type_, length=None, scale=None):
    return {"type": type_, "len": length, "scale": scale}


class NarrowedTests(unittest.TestCase):
    def test_char_shorter_is_narrowed(self):
        self.assertTrue(cs.narrowed(col("CHAR", 12), col("CHAR", 10)))
        self.assertFalse(cs.narrowed(col("CHAR", 12), col("CHAR", 14)))

    def test_same_type_without_length(self):
        self.assertFalse(cs.narrowed(col("DATE"), col("DATE")))
        self.assertFalse(cs.narrowed(col("CHAR", 4), col("CHAR")))

    def test_decimal_scale_or_integer_digits(self):
        self.assertFalse(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 13, 2)))
        self.assertTrue(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 1)))
        self.assertTrue(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 4)))
        self.assertFalse(cs.narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 12, 3)))

    def test_integer_ranks(self):
        self.assertTrue(cs.narrowed(col("BIGINT"), col("INTEGER")))
        self.assertFalse(cs.narrowed(col("SMALLINT"), col("INT")))

    def test_char_varchar_switch(self):
        self.assertFalse(cs.narrowed(col("CHAR", 6), col("VARCHAR", 6)))
        self.assertTrue(cs.narrowed(col("VARCHAR", 6), col("CHAR", 4)))

    def test_unrelated_type_change_counts_as_narrowed(self):
        self.assertTrue(cs.narrowed(col("CHAR", 10), col("DATE")))


class MainTests(unittest.TestCase):
    """Drives main() with an in-memory base/head tree instead of git."""

    def run_main(self, base, head):
        with mock.patch.object(cs, "files_at_base", lambda prefix="": [p for p in base if p.startswith(prefix)]), \
                mock.patch.object(cs, "files_at_head", lambda prefix="": [p for p in head if p.startswith(prefix)]), \
                mock.patch.object(cs, "base_file", base.get), \
                mock.patch.object(cs, "head_file", head.get), \
                mock.patch.object(cs, "report", side_effect=lambda name, f: f):
            return cs.main()

    def ids(self, findings, sev=None):
        return {fid for s, fid, _ in findings if sev is None or s == sev}

    def test_unchanged_schema_has_no_findings(self):
        self.assertEqual(self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": BASE_SQL}), [])

    def test_non_schema_files_ignored(self):
        self.assertEqual(cs.schema_files(lambda: ["sql/a.sql", "x/src/main/resources/schema.sql", "x/data.sql", "sql/n.txt"]),
                         ["sql/a.sql", "x/src/main/resources/schema.sql"])

    def test_removed_file(self):
        f = self.run_main({"sql/a.sql": BASE_SQL}, {})
        self.assertEqual(self.ids(f, "FAIL"), {"schema:sql/a.sql:file-removed"})
        self.assertIn("1 tables", f[0][2])

    def test_removed_file_without_tables_is_ignored(self):
        self.assertEqual(self.run_main({"sql/a.sql": "-- nothing\n"}, {}), [])

    def test_table_and_sequence_dropped(self):
        f = self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": "CREATE TABLE OTHER (A INT);"})
        self.assertEqual(self.ids(f, "FAIL"), {"schema:ACMEINS.POLICIES:table-dropped", "schema:ACMEINS.POLICY_SEQ:sequence-dropped"})

    def test_column_changes(self):
        head = (BASE_SQL
                .replace("    AGENT_CODE      VARCHAR(6),\n", "")
                .replace("CHAR(12)      NOT NULL", "CHAR(10)      NOT NULL")
                .replace("CHAR(3)       NOT NULL", "DATE          NOT NULL")
                .replace("INTEGER       DEFAULT 0", "SMALLINT")
                .replace("START WITH 1", "START WITH 100"))
        f = self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": head})
        self.assertEqual(self.ids(f, "FAIL"), {
            "schema:ACMEINS.POLICIES.AGENT_CODE:column-dropped",
            "schema:ACMEINS.POLICIES.POLICY_NUMBER:type-narrowed",
            "schema:ACMEINS.POLICIES.POLICY_TYPE:type-changed",
            "schema:ACMEINS.POLICIES.RENEWAL_COUNT:type-narrowed",
            "schema:ACMEINS.POLICY_SEQ:sequence-changed",
        })
        msgs = {fid: m for _, fid, m in f}
        self.assertEqual(msgs["schema:ACMEINS.POLICIES.POLICY_NUMBER:type-narrowed"], "CHAR(12) NOT NULL -> CHAR(10) NOT NULL (sql/a.sql)")

    def test_made_not_null(self):
        head = BASE_SQL.replace("VARCHAR(6),", "VARCHAR(6) NOT NULL,")
        f = self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": head})
        self.assertEqual(self.ids(f, "FAIL"), {"schema:ACMEINS.POLICIES.AGENT_CODE:made-not-null"})

    def test_made_not_null_with_default_is_ok(self):
        head = BASE_SQL.replace("VARCHAR(6),", "VARCHAR(6) NOT NULL DEFAULT 'NONE',")
        self.assertEqual(self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": head}), [])

    def test_added_columns(self):
        head = BASE_SQL.replace("    CONSTRAINT PK_POLICIES",
                                "    NEW_REQ CHAR(1) NOT NULL,\n    NEW_OPT CHAR(1),\n    NEW_DEF CHAR(1) NOT NULL DEFAULT 'N',\n    CONSTRAINT PK_POLICIES")
        f = self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": head})
        self.assertEqual(self.ids(f, "FAIL"), {"schema:ACMEINS.POLICIES.NEW_REQ:new-required-column"})
        self.assertEqual(self.ids(f, "NOTE"), {"schema:ACMEINS.POLICIES.NEW_OPT:column-added",
                                               "schema:ACMEINS.POLICIES.NEW_DEF:column-added"})

    def test_constraint_removed(self):
        head = BASE_SQL.replace(",\n    CONSTRAINT FK_POL_HOLDER FOREIGN KEY (POLICY_NUMBER) REFERENCES X (Y)", "")
        f = self.run_main({"sql/a.sql": BASE_SQL}, {"sql/a.sql": head})
        self.assertEqual(self.ids(f, "FAIL"), {"schema:ACMEINS.POLICIES:FOREIGN KEY:FK_POL_HOLDER:constraint-removed"})

    def test_applied_migration_edits_fail(self):
        mig = "x/src/main/resources/db/migration/V1__init.sql"
        base = {mig: "CREATE TABLE A (B INT);", "x/db/migration/V2__b.sql": "SELECT 1;"}
        head = {mig: "CREATE TABLE A (B INT, C INT);", "x/db/migration/V2__b.sql": "SELECT 1;"}
        f = self.run_main(base, head)
        self.assertEqual(self.ids(f, "FAIL"), {f"schema:{mig}:applied-migration-modified"})

    def test_main_returns_report_exit_code(self):
        with mock.patch.object(cs, "files_at_base", return_value=[]):
            rc, out = run_quiet(cs.main)
        self.assertEqual(rc, 0)
        self.assertIn("== DB schema compatibility: PASS", out)


if __name__ == "__main__":
    unittest.main()
