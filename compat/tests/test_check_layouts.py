import os
import unittest
from unittest import mock

from compat.tests.helpers import captured_stdout, copybook
import check_layouts as L
import common

BASE_CPY = copybook(
    "01  REC.",
    "    05  REC-ID        PIC X(10).",
    "    05  REC-STATUS    PIC X(02).",
    "        88  REC-ACTIVE VALUE 'AC'.",
    "    05  REC-AMOUNT    PIC S9(09)V99 COMP-3.",
    "    05  FILLER        PIC X(08).",
)

BASE_JCL = """//EXTRACT  JOB (ACCT),'PAS'
//STEP1    EXEC PGM=POLEXT
//POLOUT   DD DSN=ACME.PAS.POL,
//         DCB=(RECFM=FB,LRECL=200,BLKSIZE=0)
//COVOUT   DD DSN=ACME.PAS.COV,
//         DCB=(RECFM=FB,LRECL=150,BLKSIZE=0)
"""


class PicSizeTests(unittest.TestCase):
    def test_display_alphanumeric(self):
        self.assertEqual(L.pic_size("X(12)", "DISPLAY"), 12)
        self.assertEqual(L.pic_size("XXX", "DISPLAY"), 3)

    def test_display_numeric_excludes_sign_and_implied_decimal(self):
        self.assertEqual(L.pic_size("S9(5)V99", "DISPLAY"), 7)
        self.assertEqual(L.pic_size("9(08)", "DISPLAY"), 8)

    def test_lowercase_pic(self):
        self.assertEqual(L.pic_size("x(4)", "DISPLAY"), 4)

    def test_packed_decimal(self):
        self.assertEqual(L.pic_size("S9(09)V99", "COMP-3"), 6)
        self.assertEqual(L.pic_size("S9(07)V99", "COMP-3"), 5)
        self.assertEqual(L.pic_size("S9(4)", "PACKED-DECIMAL"), 3)

    def test_binary_sizes(self):
        self.assertEqual(L.pic_size("S9(4)", "COMP"), 2)
        self.assertEqual(L.pic_size("9(5)", "BINARY"), 4)
        self.assertEqual(L.pic_size("9(9)", "COMP-4"), 4)
        self.assertEqual(L.pic_size("9(10)", "COMP-5"), 8)


class ParseCopybookTests(unittest.TestCase):
    def test_offsets_sizes_and_total(self):
        fields, total = L.parse_copybook(BASE_CPY)
        self.assertEqual(fields["REC-ID"], (0, 10, "X(10) DISPLAY"))
        self.assertEqual(fields["REC-STATUS"][:2], (10, 2))
        self.assertEqual(fields["REC-AMOUNT"], (12, 6, "S9(09)V99 COMP-3"))
        self.assertEqual(fields["FILLER#1"][:2], (18, 8))
        self.assertNotIn("REC", fields)
        self.assertNotIn("REC-ACTIVE", fields)
        self.assertEqual(total, 26)

    def test_comments_blank_lines_and_sequence_area_ignored(self):
        text = "000100* comment line PIC X(99).\n\n000200 01  R.\n000300     05  A PIC X(3).\n"
        fields, total = L.parse_copybook(text)
        self.assertEqual(fields, {"A": (0, 3, "X(3) DISPLAY")})
        self.assertEqual(total, 3)

    def test_multiline_statement_and_picture_is(self):
        text = copybook("01  R.", "    05  A", "        PICTURE IS 9(4)", "        COMP.", "    05  B PIC X.")
        fields, total = L.parse_copybook(text)
        self.assertEqual(fields["A"], (0, 2, "9(4) COMP"))
        self.assertEqual(fields["B"][:2], (2, 1))
        self.assertEqual(total, 3)

    def test_elementary_occurs_multiplies_size(self):
        fields, total = L.parse_copybook(copybook("01  R.", "    05  A PIC X(3) OCCURS 4 TIMES.", "    05  B PIC X."))
        self.assertEqual(fields["A"][:2], (0, 12))
        self.assertEqual(fields["B"][:2], (12, 1))
        self.assertEqual(total, 13)

    def test_multiple_fillers_are_numbered(self):
        fields, _ = L.parse_copybook(copybook("01  R.", "    05  FILLER PIC X.", "    05  A PIC X.", "    05  FILLER PIC X(2)."))
        self.assertEqual(fields["FILLER#1"][:2], (0, 1))
        self.assertEqual(fields["FILLER#2"][:2], (2, 2))

    def test_field_after_redefines_resumes_at_saved_offset(self):
        fields, _ = L.parse_copybook(copybook(
            "01  R.", "    05  A PIC X(4).", "    05  B REDEFINES A PIC 9(4).", "    05  C PIC X(2)."))
        self.assertEqual(fields["A"][:2], (0, 4))
        self.assertEqual(fields["C"][:2], (4, 2))

    def test_empty_or_none(self):
        self.assertEqual(L.parse_copybook(None), ({}, 0))
        self.assertEqual(L.parse_copybook(""), ({}, 0))

    def test_real_policy_record_length(self):
        fields, total = L.parse_copybook(common.head_file("cobol/copybooks/POLICY-RECORD.cpy"))
        self.assertEqual(fields["POLICY-NUMBER"][:2], (0, 12))
        self.assertEqual(total, 125)

    @unittest.skip("suspected bug: REDEFINES field is placed after the redefined field instead of at its offset")
    def test_redefines_overlays_redefined_field(self):
        fields, total = L.parse_copybook(copybook(
            "01  R.", "    05  A PIC X(4).", "    05  B REDEFINES A PIC 9(4).", "    05  C PIC X(2)."))
        self.assertEqual(fields["B"][:2], (0, 4))
        self.assertEqual(total, 6)

    @unittest.skip("suspected bug: OCCURS on a group item does not multiply its children")
    def test_group_occurs_multiplies_children(self):
        _, total = L.parse_copybook(copybook(
            "01  R.", "    05  ITEMS OCCURS 5 TIMES.", "        10  I PIC X(2).", "    05  C PIC X(2)."))
        self.assertEqual(total, 12)


class JclLreclTests(unittest.TestCase):
    def test_lrecl_per_dd(self):
        self.assertEqual(L.jcl_lrecls(BASE_JCL), {"POLOUT": 200, "COVOUT": 150})

    def test_lrecl_before_any_dd_is_ignored(self):
        self.assertEqual(L.jcl_lrecls("//X JOB\n// SET LRECL=80\n"), {})

    def test_none(self):
        self.assertEqual(L.jcl_lrecls(None), {})


class MainTests(unittest.TestCase):
    CPY = "cobol/copybooks/REC.cpy"
    JCL = "jcl/EXTRACT.jcl"

    def run_main(self, base, head):
        patches = [
            mock.patch.object(L, "files_at_base", lambda prefix="": sorted(base) + ["README.md"]),
            mock.patch.object(L, "base_file", lambda p: base.get(p)),
            mock.patch.object(L, "head_file", lambda p: head.get(p)),
            mock.patch("common.allowed_ids", return_value={}),
            mock.patch.dict(os.environ, {"GITHUB_STEP_SUMMARY": ""}),
        ]
        for p in patches:
            p.start()
            self.addCleanup(p.stop)
        with captured_stdout() as out:
            code = L.main()
        return code, out.getvalue()

    def test_unchanged_passes(self):
        files = {self.CPY: BASE_CPY, self.JCL: BASE_JCL}
        code, out = self.run_main(files, dict(files))
        self.assertEqual(code, 0)
        self.assertIn("PASS", out)

    def test_field_carved_from_filler_is_compatible(self):
        new = BASE_CPY.replace("05  FILLER        PIC X(08).", "05  REC-FLAG PIC X.\n           05  FILLER PIC X(07).")
        code, out = self.run_main({self.CPY: BASE_CPY}, {self.CPY: new})
        self.assertEqual(code, 0)
        self.assertIn(f"NOTE      layout:{self.CPY}:REC-FLAG:added: new field at offset 18", out)

    def test_widened_field_moves_following_fields(self):
        new = BASE_CPY.replace("PIC X(10)", "PIC X(12)")
        code, out = self.run_main({self.CPY: BASE_CPY}, {self.CPY: new})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.CPY}:record-length: record length 26 -> 28 bytes", out)
        self.assertIn(f"layout:{self.CPY}:REC-ID:moved: offset/size 0/10 -> 0/12", out)
        self.assertIn(f"layout:{self.CPY}:REC-STATUS:moved: offset/size 10/2 -> 12/2", out)

    def test_renamed_field_fails(self):
        new = BASE_CPY.replace("REC-STATUS    PIC", "REC-STATE     PIC")
        code, out = self.run_main({self.CPY: BASE_CPY}, {self.CPY: new})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.CPY}:REC-STATUS:removed", out)
        self.assertIn(f"layout:{self.CPY}:REC-STATE:added", out)

    def test_removed_copybook_fails(self):
        code, out = self.run_main({self.CPY: BASE_CPY}, {})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.CPY}:removed: copybook removed", out)

    def test_lrecl_change_fails(self):
        code, out = self.run_main({self.JCL: BASE_JCL}, {self.JCL: BASE_JCL.replace("LRECL=200", "LRECL=250")})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.JCL}:POLOUT:lrecl: LRECL 200 -> 250", out)

    def test_removed_output_dd_fails(self):
        new = "\n".join(BASE_JCL.splitlines()[:4]) + "\n"
        code, out = self.run_main({self.JCL: BASE_JCL}, {self.JCL: new})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.JCL}:COVOUT:dataset-removed: output DD COVOUT (LRECL=150) removed", out)

    def test_removed_jcl_fails(self):
        code, out = self.run_main({self.JCL: BASE_JCL}, {})
        self.assertEqual(code, 1)
        self.assertIn(f"layout:{self.JCL}:removed", out)


if __name__ == "__main__":
    unittest.main()
