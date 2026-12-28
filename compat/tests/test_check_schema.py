import os  # noqa: I001
import unittest

from support import COMPAT_DIR, GitRepoTestCase, run_quietly
import check_schema
from check_schema import narrowed, parse, split_top, strip_comments

BASE_DDL = """\
-- Policies table
CREATE TABLE ACMEINS.POLICIES (
    POLICY_NUMBER   CHAR(12)      NOT NULL,
    POLICY_TYPE     CHAR(3)       NOT NULL,
    POLICY_STATUS   CHAR(2)       NOT NULL DEFAULT 'PN',
    AGENT_CODE      CHAR(6),
    TOTAL_PREMIUM   DECIMAL(11,2) DEFAULT 0,
    RENEWAL_COUNT   SMALLINT      DEFAULT 0,
    CONSTRAINT PK_POLICIES PRIMARY KEY (POLICY_NUMBER)
);
CREATE TABLE ACMEINS.COVERAGES (
    POLICY_NUMBER   CHAR(12)      NOT NULL,
    SEQUENCE_NUM    SMALLINT      NOT NULL,
    CONSTRAINT FK_COV_POLICY FOREIGN KEY (POLICY_NUMBER)
        REFERENCES ACMEINS.POLICIES (POLICY_NUMBER)
);
CREATE SEQUENCE ACMEINS.POLICY_SEQ START WITH 1000000 INCREMENT BY 1;
"""


def col(type_, length=None, scale=None):
    return {"type": type_, "len": length, "scale": scale}


class ParseTests(unittest.TestCase):
    def test_strip_comments_removes_line_comments(self):
        self.assertEqual(strip_comments("A -- note\nB--x\n"), "A \nB\n")

    def test_split_top_ignores_commas_inside_parentheses(self):
        self.assertEqual(
            split_top(" A DECIMAL(11,2), B CHAR(1) ,\n PRIMARY KEY (A, B) "),
            ["A DECIMAL(11,2)", "B CHAR(1)", "PRIMARY KEY (A, B)"],
        )

    def test_parse_columns(self):
        tables, _ = parse(BASE_DDL)
        self.assertEqual(sorted(tables), ["ACMEINS.COVERAGES", "ACMEINS.POLICIES"])
        cols = tables["ACMEINS.POLICIES"]["cols"]
        self.assertEqual(
            list(cols),
            [
                "POLICY_NUMBER",
                "POLICY_TYPE",
                "POLICY_STATUS",
                "AGENT_CODE",
                "TOTAL_PREMIUM",
                "RENEWAL_COUNT",
            ],
        )
        self.assertEqual(
            cols["POLICY_NUMBER"],
            {
                "type": "CHAR",
                "len": 12,
                "scale": None,
                "notnull": True,
                "default": False,
                "raw": "CHAR(12) NOT NULL",
            },
        )
        self.assertEqual(
            (
                cols["TOTAL_PREMIUM"]["type"],
                cols["TOTAL_PREMIUM"]["len"],
                cols["TOTAL_PREMIUM"]["scale"],
            ),
            ("DECIMAL", 11, 2),
        )
        self.assertTrue(
            cols["POLICY_STATUS"]["notnull"] and cols["POLICY_STATUS"]["default"]
        )
        self.assertFalse(cols["AGENT_CODE"]["notnull"])
        self.assertIsNone(cols["RENEWAL_COUNT"]["len"])

    def test_parse_named_constraints_and_sequences(self):
        tables, seqs = parse(BASE_DDL)
        self.assertEqual(
            tables["ACMEINS.POLICIES"]["constraints"], {"PRIMARY KEY:PK_POLICIES"}
        )
        self.assertEqual(
            tables["ACMEINS.COVERAGES"]["constraints"], {"FOREIGN KEY:FK_COV_POLICY"}
        )
        self.assertNotIn("CONSTRAINT", tables["ACMEINS.COVERAGES"]["cols"])
        self.assertEqual(
            seqs, {"ACMEINS.POLICY_SEQ": "START WITH 1000000 INCREMENT BY 1"}
        )

    def test_parse_is_case_insensitive_and_handles_if_not_exists(self):
        tables, seqs = parse(
            "create table if not exists acmeins.t (id integer not null);\n"
            "create sequence acmeins.s start with 5;"
        )
        self.assertEqual(tables["ACMEINS.T"]["cols"]["ID"]["type"], "INTEGER")
        self.assertTrue(tables["ACMEINS.T"]["cols"]["ID"]["notnull"])
        self.assertEqual(seqs, {"ACMEINS.S": "START WITH 5"})

    def test_parse_none_or_empty(self):
        self.assertEqual(parse(None), ({}, {}))
        self.assertEqual(parse("-- only a comment"), ({}, {}))

    def test_repo_ddl_and_h2_schema_describe_the_same_policy_columns(self):
        root = os.path.dirname(COMPAT_DIR)
        with open(os.path.join(root, "sql", "ddl", "create-tables.sql")) as fh:
            db2, _ = parse(fh.read())
        with open(
            os.path.join(root, "java-facade", "src", "main", "resources", "schema.sql")
        ) as fh:
            h2, _ = parse(fh.read())
        for table in ("ACMEINS.POLICIES", "ACMEINS.COVERAGES"):
            self.assertEqual(list(db2[table]["cols"]), list(h2[table]["cols"]), table)
            for name, c in db2[table]["cols"].items():
                self.assertEqual(
                    (c["type"], c["len"], c["scale"]),
                    (
                        h2[table]["cols"][name]["type"],
                        h2[table]["cols"][name]["len"],
                        h2[table]["cols"][name]["scale"],
                    ),
                    f"{table}.{name}",
                )


class NarrowedTests(unittest.TestCase):
    def test_same_length_or_wider_is_not_narrowed(self):
        self.assertFalse(narrowed(col("CHAR", 12), col("CHAR", 12)))
        self.assertFalse(narrowed(col("VARCHAR", 30), col("VARCHAR", 40)))
        self.assertFalse(narrowed(col("DATE"), col("DATE")))

    def test_shorter_string_is_narrowed(self):
        self.assertTrue(narrowed(col("VARCHAR", 40), col("VARCHAR", 30)))

    def test_decimal_compares_scale_and_integer_digits(self):
        self.assertFalse(narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 13, 2)))
        self.assertFalse(narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 12, 3)))
        self.assertTrue(narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 1)))
        self.assertTrue(narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 11, 4)))
        self.assertTrue(narrowed(col("DECIMAL", 11, 2), col("DECIMAL", 10, 2)))

    def test_integer_ranks(self):
        self.assertFalse(narrowed(col("SMALLINT"), col("INTEGER")))
        self.assertFalse(narrowed(col("INT"), col("INTEGER")))
        self.assertFalse(narrowed(col("INTEGER"), col("BIGINT")))
        self.assertTrue(narrowed(col("BIGINT"), col("SMALLINT")))

    def test_char_varchar_switch_only_fails_when_shorter(self):
        self.assertFalse(narrowed(col("CHAR", 10), col("VARCHAR", 10)))
        self.assertTrue(narrowed(col("VARCHAR", 10), col("CHAR", 8)))

    def test_other_type_changes_count_as_narrowing(self):
        self.assertTrue(narrowed(col("DATE"), col("TIMESTAMP")))
        self.assertTrue(narrowed(col("SMALLINT"), col("DECIMAL", 5, 0)))


class SchemaCheckTests(GitRepoTestCase):
    PATH = "sql/ddl/create-tables.sql"

    def run_check(self, new_ddl=None, removed=False, extra_base=None, extra_head=None):
        base = {self.PATH: BASE_DDL, **(extra_base or {})}
        self.commit_base(base)
        head = dict(extra_head or {})
        if new_ddl is not None:
            head[self.PATH] = new_ddl
        self.commit_head(head, removed=[self.PATH] if removed else ())
        return run_quietly(check_schema.main)

    def test_unchanged_schema_passes(self):
        code, out = self.run_check(BASE_DDL)
        self.assertEqual(code, 0)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_nullable_column_added_is_a_note(self):
        code, out = self.run_check(
            BASE_DDL.replace(
                "    RENEWAL_COUNT", "    RISK_SCORE SMALLINT,\n    RENEWAL_COUNT"
            )
        )
        self.assertEqual(code, 0)
        self.assertIn("NOTE      schema:ACMEINS.POLICIES.RISK_SCORE:column-added", out)

    def test_new_not_null_column_with_default_is_a_note(self):
        code, out = self.run_check(
            BASE_DDL.replace(
                "    RENEWAL_COUNT",
                "    API_FLAG CHAR(1) NOT NULL DEFAULT 'N',\n    RENEWAL_COUNT",
            )
        )
        self.assertEqual(code, 0)
        self.assertIn("schema:ACMEINS.POLICIES.API_FLAG:column-added", out)

    def test_new_required_column_fails(self):
        code, out = self.run_check(
            BASE_DDL.replace(
                "    RENEWAL_COUNT", "    API_FLAG CHAR(1) NOT NULL,\n    RENEWAL_COUNT"
            )
        )
        self.assertEqual(code, 1)
        self.assertIn(
            "FAIL      schema:ACMEINS.POLICIES.API_FLAG:new-required-column", out
        )

    def test_dropped_column_fails(self):
        code, out = self.run_check(
            BASE_DDL.replace("    AGENT_CODE      CHAR(6),\n", "")
        )
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.POLICIES.AGENT_CODE:column-dropped", out)

    def test_dropped_table_fails(self):
        ddl = (
            BASE_DDL[: BASE_DDL.index("CREATE TABLE ACMEINS.COVERAGES")]
            + BASE_DDL[BASE_DDL.index("CREATE SEQUENCE") :]
        )
        code, out = self.run_check(ddl)
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.COVERAGES:table-dropped", out)
        self.assertNotIn("FK_COV_POLICY", out)

    def test_narrowed_column_fails_with_before_and_after(self):
        code, out = self.run_check(BASE_DDL.replace("CHAR(6),", "CHAR(4),"))
        self.assertEqual(code, 1)
        self.assertIn(
            "schema:ACMEINS.POLICIES.AGENT_CODE:type-narrowed: CHAR(6) -> CHAR(4)", out
        )

    def test_integer_widening_passes(self):
        code, out = self.run_check(
            BASE_DDL.replace("SEQUENCE_NUM    SMALLINT", "SEQUENCE_NUM    BIGINT")
        )
        self.assertEqual(code, 0)
        self.assertNotIn("SEQUENCE_NUM", out)

    def test_type_change_is_reported_as_type_changed(self):
        code, out = self.run_check(
            BASE_DDL.replace("RENEWAL_COUNT   SMALLINT", "RENEWAL_COUNT   DECIMAL(5,0)")
        )
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.POLICIES.RENEWAL_COUNT:type-changed", out)

    def test_making_column_not_null_without_default_fails(self):
        code, out = self.run_check(
            BASE_DDL.replace(
                "AGENT_CODE      CHAR(6),", "AGENT_CODE      CHAR(6) NOT NULL,"
            )
        )
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.POLICIES.AGENT_CODE:made-not-null", out)

    def test_making_column_not_null_with_default_passes(self):
        code, _ = self.run_check(
            BASE_DDL.replace(
                "AGENT_CODE      CHAR(6),",
                "AGENT_CODE      CHAR(6) NOT NULL DEFAULT 'NONE',",
            )
        )
        self.assertEqual(code, 0)

    def test_removed_constraint_fails(self):
        code, out = self.run_check(
            BASE_DDL.replace(
                ",\n    CONSTRAINT PK_POLICIES PRIMARY KEY (POLICY_NUMBER)", ""
            )
        )
        self.assertEqual(code, 1)
        self.assertIn(
            "schema:ACMEINS.POLICIES:PRIMARY KEY:PK_POLICIES:constraint-removed", out
        )

    def test_sequence_changes_fail(self):
        code, out = self.run_check(
            BASE_DDL.replace("INCREMENT BY 1", "INCREMENT BY 10")
        )
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.POLICY_SEQ:sequence-changed", out)

    def test_sequence_dropped_fails(self):
        code, out = self.run_check(BASE_DDL[: BASE_DDL.index("CREATE SEQUENCE")])
        self.assertEqual(code, 1)
        self.assertIn("schema:ACMEINS.POLICY_SEQ:sequence-dropped", out)

    def test_removed_schema_file_fails(self):
        code, out = self.run_check(removed=True)
        self.assertEqual(code, 1)
        self.assertIn(
            f"schema:{self.PATH}:file-removed: {self.PATH} removed (2 tables)", out
        )

    def test_non_schema_sql_files_are_ignored(self):
        code, out = self.run_check(
            BASE_DDL,
            extra_base={"scripts/report.sql": "CREATE TABLE X (A CHAR(5));"},
            extra_head={"scripts/report.sql": "CREATE TABLE X (A CHAR(1));"},
        )
        self.assertEqual(code, 0)
        self.assertNotIn("scripts/report.sql", out)

    def test_spring_schema_sql_is_checked(self):
        path = "svc/src/main/resources/schema.sql"
        code, out = self.run_check(
            BASE_DDL,
            extra_base={path: "CREATE TABLE T (A CHAR(5));"},
            extra_head={path: "CREATE TABLE T (A CHAR(1));"},
        )
        self.assertEqual(code, 1)
        self.assertIn("schema:T.A:type-narrowed", out)

    def test_editing_applied_flyway_migration_fails(self):
        mig = "svc/src/main/resources/db/migration/V1__init.sql"
        code, out = self.run_check(
            BASE_DDL, extra_base={mig: "SELECT 1;"}, extra_head={mig: "SELECT 2;"}
        )
        self.assertEqual(code, 1)
        self.assertIn(f"schema:{mig}:applied-migration-modified", out)

    def test_adding_new_flyway_migration_passes(self):
        code, _ = self.run_check(
            BASE_DDL,
            extra_head={
                "svc/src/main/resources/db/migration/V2__more.sql": "SELECT 1;"
            },
        )
        self.assertEqual(code, 0)


if __name__ == "__main__":
    unittest.main()
