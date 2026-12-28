import os  # noqa: I001
import unittest

from support import COMPAT_DIR, GitRepoTestCase, run_quietly
import check_layouts
from check_layouts import jcl_lrecls, parse_copybook, pic_size


def cobol(*stmts):
    """Lay statements out in fixed format: 6-char sequence area, code from column 8."""
    return "\n".join("000100 " + s for s in stmts) + "\n"


def comment(text):
    return "000100*" + text


BASE_CPY = cobol(
    "01  REC.",
    "    05  REC-ID         PIC X(10).",
    "    05  REC-STATUS     PIC X(02).",
    "        88  REC-ACTIVE VALUE 'AC'.",
    "    05  REC-AMOUNT     PIC S9(07)V99 COMP-3.",
    "    05  FILLER         PIC X(08).",
)

BASE_JCL = """\
//PASDAILY JOB (ACCT),'DAILY'
//STEP010  EXEC PGM=IKJEFT01
//SYSPRINT DD SYSOUT=*
//POLOUT   DD DSN=ACME.PAS.EXTRACT.POLICY.DAILY,
//         DISP=(NEW,CATLG,DELETE),
//         DCB=(RECFM=FB,LRECL=200,BLKSIZE=0)
//COVOUT   DD DSN=ACME.PAS.EXTRACT.COVERAGE.DAILY,
//         DCB=(RECFM=FB,LRECL=150,BLKSIZE=0)
"""


class PicSizeTests(unittest.TestCase):
    def test_display_sizes(self):
        self.assertEqual(pic_size("X(12)", "DISPLAY"), 12)
        self.assertEqual(pic_size("9(08)", "DISPLAY"), 8)
        self.assertEqual(pic_size("XXX", "DISPLAY"), 3)
        self.assertEqual(pic_size("9(3)V99", "DISPLAY"), 5)

    def test_sign_and_implied_decimal_take_no_space_in_display(self):
        self.assertEqual(pic_size("S9(07)V99", "DISPLAY"), 9)

    def test_packed_decimal_sizes(self):
        self.assertEqual(pic_size("S9(09)V99", "COMP-3"), 6)
        self.assertEqual(pic_size("S9(07)V99", "COMP-3"), 5)
        self.assertEqual(pic_size("S9(11)V99", "PACKED-DECIMAL"), 7)
        self.assertEqual(pic_size("9", "COMP-3"), 1)

    def test_binary_sizes_by_digit_count(self):
        self.assertEqual(pic_size("S9(4)", "COMP"), 2)
        self.assertEqual(pic_size("9(5)", "BINARY"), 4)
        self.assertEqual(pic_size("S9(9)", "COMP-4"), 4)
        self.assertEqual(pic_size("S9(10)", "COMP-5"), 8)
        self.assertEqual(pic_size("S9(18)", "COMP"), 8)

    def test_lowercase_picture(self):
        self.assertEqual(pic_size("x(4)", "DISPLAY"), 4)


class ParseCopybookTests(unittest.TestCase):
    def test_offsets_sizes_and_total(self):
        fields, total = parse_copybook(BASE_CPY)
        self.assertEqual(fields["REC-ID"], (0, 10, "X(10) DISPLAY"))
        self.assertEqual(fields["REC-STATUS"], (10, 2, "X(02) DISPLAY"))
        self.assertEqual(fields["REC-AMOUNT"], (12, 5, "S9(07)V99 COMP-3"))
        self.assertEqual(fields["FILLER#1"], (17, 8, "X(08) DISPLAY"))
        self.assertNotIn("REC", fields)
        self.assertNotIn("REC-ACTIVE", fields)
        self.assertEqual(total, 25)

    def test_comments_blank_lines_and_sequence_area_are_ignored(self):
        text = "\n".join(
            [
                comment(" header comment PIC X(99)."),
                "",
                "000100 01  REC.",
                "000200     05  A  PIC X(03).".ljust(72) + "SEQ00001",
                "",
            ]
        )
        fields, total = parse_copybook(text)
        self.assertEqual(fields, {"A": (0, 3, "X(03) DISPLAY")})
        self.assertEqual(total, 3)

    def test_statement_spanning_lines(self):
        fields, total = parse_copybook(
            cobol(
                "01  REC.",
                "    05  LONG-FIELD",
                "        PIC X(07).",
                "    05  NEXT  PIC 9(2).",
            )
        )
        self.assertEqual(fields["LONG-FIELD"], (0, 7, "X(07) DISPLAY"))
        self.assertEqual(fields["NEXT"], (7, 2, "9(2) DISPLAY"))
        self.assertEqual(total, 9)

    def test_occurs_multiplies_size(self):
        fields, total = parse_copybook(
            cobol(
                "01  REC.",
                "    05  CODES PIC X(3) OCCURS 4 TIMES.",
                "    05  TAIL PIC X.",
            )
        )
        self.assertEqual(fields["CODES"], (0, 12, "X(3) DISPLAY"))
        self.assertEqual(fields["TAIL"], (12, 1, "X DISPLAY"))
        self.assertEqual(total, 13)

    def test_picture_is_keyword_and_usage_clauses(self):
        fields, _ = parse_copybook(
            cobol(
                "01  REC.",
                "    05  A  PICTURE IS S9(4) USAGE COMP.",
                "    05  B  PIC 9(5) BINARY.",
            )
        )
        self.assertEqual(fields["A"], (0, 2, "S9(4) COMP"))
        self.assertEqual(fields["B"], (2, 4, "9(5) BINARY"))

    def test_fillers_are_numbered_in_order(self):
        fields, _ = parse_copybook(
            cobol(
                "01  REC.",
                "    05  FILLER PIC X(2).",
                "    05  A PIC X.",
                "    05  FILLER PIC X(3).",
            )
        )
        self.assertEqual(fields["FILLER#1"], (0, 2, "X(2) DISPLAY"))
        self.assertEqual(fields["FILLER#2"], (3, 3, "X(3) DISPLAY"))

    def test_fields_after_a_redefines_resume_after_the_redefined_area(self):
        fields, _ = parse_copybook(
            cobol(
                "01  REC.",
                "    05  EFF-DATE      PIC 9(08).",
                "    05  EFF-DATE-R    REDEFINES EFF-DATE.",
                "        10  EFF-YYYY  PIC 9(04).",
                "        10  EFF-MMDD  PIC 9(04).",
                "    05  STATUS        PIC X(02).",
            )
        )
        self.assertEqual(fields["EFF-DATE"], (0, 8, "9(08) DISPLAY"))
        self.assertEqual(fields["STATUS"], (8, 2, "X(02) DISPLAY"))

    def test_empty_input(self):
        self.assertEqual(parse_copybook(None), ({}, 0))
        self.assertEqual(parse_copybook(""), ({}, 0))

    def test_repo_policy_record_layout(self):
        path = os.path.join(
            os.path.dirname(COMPAT_DIR), "cobol", "copybooks", "POLICY-RECORD.cpy"
        )
        with open(path) as fh:
            fields, total = parse_copybook(fh.read())
        self.assertEqual(fields["POLICY-NUMBER"], (0, 12, "X(12) DISPLAY"))
        self.assertEqual(fields["POLICY-TOTAL-PREMIUM"][1:], (6, "S9(09)V99 COMP-3"))
        self.assertEqual(fields["FILLER#1"][1], 20)
        self.assertEqual(total, sum(size for _, size, _ in fields.values()))


class JclLreclTests(unittest.TestCase):
    def test_lrecl_on_continuation_line_belongs_to_preceding_dd(self):
        self.assertEqual(jcl_lrecls(BASE_JCL), {"POLOUT": 200, "COVOUT": 150})

    def test_lrecl_before_any_dd_is_ignored(self):
        self.assertEqual(
            jcl_lrecls("//JOB1 JOB LRECL=80\n//OUT DD DCB=(LRECL=90)\n"), {"OUT": 90}
        )

    def test_empty_input(self):
        self.assertEqual(jcl_lrecls(None), {})
        self.assertEqual(jcl_lrecls("//STEP EXEC PGM=X\n"), {})


class LayoutCheckTests(GitRepoTestCase):
    CPY = "cobol/copybooks/REC.cpy"
    JCL = "jcl/DAILY.jcl"

    def run_check(self, head=None, removed=()):
        self.commit_base({self.CPY: BASE_CPY, self.JCL: BASE_JCL})
        self.commit_head(head, removed=removed)
        return run_quietly(check_layouts.main)

    def test_unchanged_layouts_pass(self):
        code, out = self.run_check()
        self.assertEqual(code, 0)
        self.assertIn("no compatibility-relevant changes found", out)

    def test_new_field_carved_from_filler_is_a_note(self):
        cpy = BASE_CPY.replace(
            "FILLER         PIC X(08).",
            "REC-API-FLAG   PIC X(01).\n000100     05  FILLER         PIC X(07).",
        )
        code, out = self.run_check({self.CPY: cpy})
        self.assertEqual(code, 0)
        self.assertIn(
            f"NOTE      layout:{self.CPY}:REC-API-FLAG:added: new field at offset 17",
            out,
        )

    def test_widened_field_fails_on_offsets_and_record_length(self):
        code, out = self.run_check(
            {
                self.CPY: BASE_CPY.replace(
                    "REC-ID         PIC X(10)", "REC-ID         PIC X(12)"
                )
            }
        )
        self.assertEqual(code, 1)
        self.assertIn(
            f"layout:{self.CPY}:record-length: record length 25 -> 27 bytes", out
        )
        self.assertIn(f"layout:{self.CPY}:REC-ID:moved: offset/size 0/10 -> 0/12", out)
        self.assertIn(
            f"layout:{self.CPY}:REC-STATUS:moved: offset/size 10/2 -> 12/2", out
        )

    def test_usage_change_that_resizes_field_fails(self):
        code, out = self.run_check(
            {self.CPY: BASE_CPY.replace("S9(07)V99 COMP-3", "S9(07)V99")}
        )
        self.assertEqual(code, 1)
        self.assertIn(
            "REC-AMOUNT:moved: offset/size 12/5 -> 12/9 (S9(07)V99 COMP-3 -> S9(07)V99 DISPLAY)",
            out,
        )

    def test_renamed_field_fails_as_removed(self):
        code, out = self.run_check(
            {self.CPY: BASE_CPY.replace("REC-STATUS ", "REC-STATE  ")}
        )
        self.assertEqual(code, 1)
        self.assertIn(
            f"layout:{self.CPY}:REC-STATUS:removed: field removed/renamed (was offset 10, X(02) DISPLAY)",
            out,
        )
        self.assertIn(f"layout:{self.CPY}:REC-STATE:added", out)

    def test_removed_copybook_fails(self):
        code, out = self.run_check(removed=[self.CPY])
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.CPY}:removed: copybook removed", out)

    def test_changed_lrecl_fails(self):
        code, out = self.run_check(
            {self.JCL: BASE_JCL.replace("LRECL=200", "LRECL=250")}
        )
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.JCL}:POLOUT:lrecl: LRECL 200 -> 250", out)
        self.assertNotIn("COVOUT", out)

    def test_removed_output_dataset_fails(self):
        jcl = BASE_JCL[: BASE_JCL.index("//COVOUT")]
        code, out = self.run_check({self.JCL: jcl})
        self.assertEqual(code, 1)
        self.assertIn(
            f"layout:{self.JCL}:COVOUT:dataset-removed: output DD COVOUT (LRECL=150) removed",
            out,
        )

    def test_removed_jcl_fails(self):
        code, out = self.run_check(removed=[self.JCL])
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.JCL}:removed: JCL job removed", out)

    def test_new_copybook_and_jcl_are_not_flagged(self):
        code, out = self.run_check(
            {"cobol/copybooks/NEW.cpy": BASE_CPY, "jcl/NEW.jcl": BASE_JCL}
        )
        self.assertEqual(code, 0)
        self.assertNotIn("NEW", out)


if __name__ == "__main__":
    unittest.main()
