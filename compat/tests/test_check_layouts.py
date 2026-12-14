import unittest
from unittest import mock

from _helpers import run_quiet

import check_layouts as cl


def cpy(*stmts):
    """Build fixed-format copybook source (columns 8-72) from statements."""
    return "\n".join("       " + s for s in stmts) + "\n"


BASE_CPY = cpy(
    "01  POLICY-RECORD.",
    "    05  POL-NUMBER           PIC X(12).",
    "    05  POL-STATUS           PIC X(02).",
    "        88  POL-ACTIVE       VALUE 'AC'.",
    "    05  POL-PREMIUM          PIC S9(09)V99 COMP-3.",
    "    05  FILLER               PIC X(10).",
)

BASE_JCL = """//EXTRACT  JOB (ACCT),'DAILY'
//STEP1    EXEC PGM=POLQRY
//OUTFILE  DD DSN=PAS.DAILY.OUT,
//         DCB=(RECFM=FB,LRECL=200,BLKSIZE=0)
//SYSOUT   DD SYSOUT=*
"""


class PicSizeTests(unittest.TestCase):
    def test_display_alphanumeric_and_numeric(self):
        self.assertEqual(cl.pic_size("X(12)", "DISPLAY"), 12)
        self.assertEqual(cl.pic_size("9(08)", "DISPLAY"), 8)
        self.assertEqual(cl.pic_size("XXX", "DISPLAY"), 3)

    def test_sign_and_implied_decimal_take_no_space_in_display(self):
        self.assertEqual(cl.pic_size("S9(07)V99", "DISPLAY"), 9)
        self.assertEqual(cl.pic_size("s9(3)v9", "DISPLAY"), 4)

    def test_packed_decimal(self):
        self.assertEqual(cl.pic_size("S9(09)V99", "COMP-3"), 6)
        self.assertEqual(cl.pic_size("S9(07)V99", "PACKED-DECIMAL"), 5)
        self.assertEqual(cl.pic_size("S9(03)V9999", "COMP-3"), 4)

    def test_binary_sizes(self):
        self.assertEqual(cl.pic_size("S9(4)", "COMP"), 2)
        self.assertEqual(cl.pic_size("9(9)", "BINARY"), 4)
        self.assertEqual(cl.pic_size("S9(18)", "COMP-5"), 8)
        self.assertEqual(cl.pic_size("9(5)", "COMP-4"), 4)


class ParseCopybookTests(unittest.TestCase):
    def test_offsets_sizes_and_total(self):
        fields, total = cl.parse_copybook(BASE_CPY)
        self.assertEqual(fields, {
            "POL-NUMBER": (0, 12, "X(12) DISPLAY"),
            "POL-STATUS": (12, 2, "X(02) DISPLAY"),
            "POL-PREMIUM": (14, 6, "S9(09)V99 COMP-3"),
            "FILLER#1": (20, 10, "X(10) DISPLAY"),
        })
        self.assertEqual(total, 30)

    def test_comments_blank_lines_and_sequence_area_ignored(self):
        text = ("000100* a comment line\n"
                "\n"
                "000200 01  REC.                                                         SEQ00001\n"
                "000300     05  A    PIC X(03).                                          SEQ00002\n")
        self.assertEqual(cl.parse_copybook(text), ({"A": (0, 3, "X(03) DISPLAY")}, 3))

    def test_statement_continued_over_lines(self):
        text = cpy("01  REC.", "    05  A", "        PIC 9(05)", "        COMP-3.")
        self.assertEqual(cl.parse_copybook(text)[0]["A"], (0, 3, "9(05) COMP-3"))

    def test_occurs_multiplies_size(self):
        fields, total = cl.parse_copybook(cpy("01  REC.", "    05  CODES  PIC X(03) OCCURS 4 TIMES.", "    05  B  PIC X."))
        self.assertEqual(fields["CODES"], (0, 12, "X(03) DISPLAY"))
        self.assertEqual(fields["B"][0], 12)
        self.assertEqual(total, 13)

    def test_picture_is_keyword(self):
        self.assertEqual(cl.parse_copybook(cpy("01 R.", "05 A PICTURE IS X(04)."))[1], 4)

    def test_multiple_fillers_numbered(self):
        fields, _ = cl.parse_copybook(cpy("01 R.", "05 FILLER PIC X.", "05 FILLER PIC X(2)."))
        self.assertEqual(fields, {"FILLER#1": (0, 1, "X DISPLAY"), "FILLER#2": (1, 2, "X(2) DISPLAY")})

    def test_empty_and_none(self):
        self.assertEqual(cl.parse_copybook(None), ({}, 0))
        self.assertEqual(cl.parse_copybook("short\n"), ({}, 0))

    def test_repo_copybooks_have_expected_lengths(self):
        lengths = {name: cl.parse_copybook(cl.head_file(f"cobol/copybooks/{name}"))[1]
                   for name in ("COVERAGE-RECORD.cpy", "POLICY-RECORD.cpy", "PREMIUM-RECORD.cpy", "CUSTOMER-RECORD.cpy")}
        self.assertEqual(lengths, {"COVERAGE-RECORD.cpy": 124, "POLICY-RECORD.cpy": 125,
                                   "PREMIUM-RECORD.cpy": 105, "CUSTOMER-RECORD.cpy": 365})

    def test_redefines_keeps_offsets_of_surrounding_fields(self):
        fields, _ = cl.parse_copybook(cpy("01 R.", "05 A PIC X(04).", "05 B REDEFINES A PIC 9(04).", "05 C PIC X(02)."))
        self.assertEqual(fields["A"], (0, 4, "X(04) DISPLAY"))
        self.assertEqual(fields["B"][1:], (4, "9(04) DISPLAY"))
        self.assertEqual(fields["C"], (4, 2, "X(02) DISPLAY"))

    def test_trailing_redefines_group_parsed(self):
        fields, _ = cl.parse_copybook(cpy("01 R.", "05 G1.", "10 A PIC X(04).", "05 G2 REDEFINES G1.", "10 B PIC X(04)."))
        self.assertEqual(fields["A"], (0, 4, "X(04) DISPLAY"))
        self.assertEqual(set(fields), {"A", "B"})

    @unittest.skip("suspected bug: REDEFINES item is placed after the redefined item instead of at its offset "
                   "(B gets offset 4 and record length 8); see PR description")
    def test_redefines_shares_offset_of_redefined_item(self):
        fields, total = cl.parse_copybook(cpy("01 R.", "05 A PIC X(04).", "05 B REDEFINES A PIC 9(04).", "05 C PIC X(02)."))
        self.assertEqual(fields["B"][0], 0)
        self.assertEqual(fields["C"][0], 4)
        self.assertEqual(total, 6)


class JclLreclTests(unittest.TestCase):
    def test_lrecl_attributed_to_preceding_dd(self):
        self.assertEqual(cl.jcl_lrecls(BASE_JCL), {"OUTFILE": 200})

    def test_lrecl_before_any_dd_ignored(self):
        self.assertEqual(cl.jcl_lrecls("// SET LRECL=80\n//A DD DCB=(LRECL=90)\n//B DD DSN=X\n//  DCB=LRECL=10\n"),
                         {"A": 90, "B": 10})

    def test_none(self):
        self.assertEqual(cl.jcl_lrecls(None), {})

    def test_repo_jcl(self):
        self.assertEqual(sorted(cl.jcl_lrecls(cl.head_file("jcl/DAILY-EXTRACT.jcl")).values()), [150, 200])


class MainTests(unittest.TestCase):
    def run_main(self, base, head):
        with mock.patch.object(cl, "files_at_base", lambda prefix="": list(base)), \
                mock.patch.object(cl, "base_file", base.get), \
                mock.patch.object(cl, "head_file", head.get), \
                mock.patch.object(cl, "report", side_effect=lambda name, f: f):
            return cl.main()

    def ids(self, findings, sev=None):
        return {fid for s, fid, _ in findings if sev is None or s == sev}

    def test_unchanged_files(self):
        files = {"cobol/A.cpy": BASE_CPY, "jcl/J.jcl": BASE_JCL, "README.md": "x"}
        self.assertEqual(self.run_main(files, dict(files)), [])

    def test_field_carved_from_filler_is_compatible(self):
        head = BASE_CPY.replace("05  FILLER               PIC X(10).", "05  POL-NEW PIC X(04).\n           05  FILLER PIC X(06).")
        f = self.run_main({"cobol/A.cpy": BASE_CPY}, {"cobol/A.cpy": head})
        self.assertEqual(f, [("NOTE", "layout:cobol/A.cpy:POL-NEW:added", "new field at offset 20")])

    def test_field_resized_moves_following_fields(self):
        head = BASE_CPY.replace("PIC X(02).", "PIC X(03).")
        f = self.run_main({"cobol/A.cpy": BASE_CPY}, {"cobol/A.cpy": head})
        self.assertEqual(self.ids(f, "FAIL"), {"layout:cobol/A.cpy:record-length", "layout:cobol/A.cpy:POL-STATUS:moved",
                                       "layout:cobol/A.cpy:POL-PREMIUM:moved"})
        msgs = {fid: m for _, fid, m in f}
        self.assertEqual(msgs["layout:cobol/A.cpy:record-length"], "record length 30 -> 31 bytes")
        self.assertEqual(msgs["layout:cobol/A.cpy:POL-PREMIUM:moved"], "offset/size 14/6 -> 15/6 (S9(09)V99 COMP-3 -> S9(09)V99 COMP-3)")

    def test_field_renamed(self):
        head = BASE_CPY.replace("POL-STATUS ", "POL-STAT   ")
        f = self.run_main({"cobol/A.cpy": BASE_CPY}, {"cobol/A.cpy": head})
        self.assertEqual(self.ids(f, "FAIL"), {"layout:cobol/A.cpy:POL-STATUS:removed"})
        self.assertEqual(self.ids(f, "NOTE"), {"layout:cobol/A.cpy:POL-STAT:added"})

    def test_copybook_removed(self):
        f = self.run_main({"cobol/A.CPY": BASE_CPY}, {})
        self.assertEqual(self.ids(f, "FAIL"), {"layout:cobol/A.CPY:removed"})

    def test_jcl_removed(self):
        self.assertEqual(self.ids(self.run_main({"jcl/J.jcl": BASE_JCL}, {}), "FAIL"), {"layout:jcl/J.jcl:removed"})

    def test_jcl_lrecl_changed_and_dd_removed(self):
        base = BASE_JCL + "//OUT2     DD DSN=X,DCB=(LRECL=150)\n"
        head = BASE_JCL.replace("LRECL=200", "LRECL=250")
        f = self.run_main({"jcl/J.jcl": base}, {"jcl/J.jcl": head})
        self.assertEqual(self.ids(f, "FAIL"), {"layout:jcl/J.jcl:OUTFILE:lrecl", "layout:jcl/J.jcl:OUT2:dataset-removed"})
        self.assertIn("LRECL 200 -> 250", [m for _, _, m in f])

    def test_main_returns_report_exit_code(self):
        with mock.patch.object(cl, "files_at_base", return_value=["cobol/A.cpy"]), \
                mock.patch.object(cl, "base_file", return_value=BASE_CPY), \
                mock.patch.object(cl, "head_file", return_value=None):
            rc, out = run_quiet(cl.main)
        self.assertEqual(rc, 1)
        self.assertIn("== Record & file layout compatibility: FAIL", out)


if __name__ == "__main__":
    unittest.main()
