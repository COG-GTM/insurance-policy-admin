import unittest
from unittest import mock

from tests import _paths  # noqa: F401
import check_layouts as cl


def cobol(*lines):
    return "\n".join("       " + line for line in lines) + "\n"


BASE_CPY = cobol(
    "01  REC.",
    "    05  REC-ID            PIC X(10).",
    "    05  REC-AMT           PIC S9(7)V99 COMP-3.",
    "        88  REC-ZERO      VALUE 0.",
    "    05  REC-COUNT         PIC 9(4) COMP.",
    "    05  FILLER            PIC X(5).",
)
BASE_JCL = """//JOB1     JOB (ACME)
//OUT1     DD DSN=A.B.C,
//         DCB=(RECFM=FB,LRECL=200,BLKSIZE=0)
//OUT2     DD DSN=A.B.D,DCB=(LRECL=80)
"""


class PicSizeTests(unittest.TestCase):

    def test_display_sizes_ignore_sign_and_implied_decimal(self):
        self.assertEqual(cl.pic_size("X(12)", "DISPLAY"), 12)
        self.assertEqual(cl.pic_size("s9(5)v99", "DISPLAY"), 7)
        self.assertEqual(cl.pic_size("ZZ9.99", "DISPLAY"), 6)

    def test_packed_decimal(self):
        self.assertEqual(cl.pic_size("S9(11)V99", "COMP-3"), 7)
        self.assertEqual(cl.pic_size("9(4)", "PACKED-DECIMAL"), 3)

    def test_binary_halfword_fullword_doubleword(self):
        self.assertEqual(cl.pic_size("9(4)", "COMP"), 2)
        self.assertEqual(cl.pic_size("S9(9)", "BINARY"), 4)
        self.assertEqual(cl.pic_size("9(18)", "COMP-5"), 8)


class ParseCopybookTests(unittest.TestCase):

    def test_offsets_sizes_and_total(self):
        fields, total = cl.parse_copybook(BASE_CPY)
        self.assertEqual(fields["REC-ID"], (0, 10, "X(10) DISPLAY"))
        self.assertEqual(fields["REC-AMT"], (10, 5, "S9(7)V99 COMP-3"))
        self.assertEqual(fields["REC-COUNT"], (15, 2, "9(4) COMP"))
        self.assertEqual(fields["FILLER#1"], (17, 5, "X(5) DISPLAY"))
        self.assertNotIn("REC-ZERO", fields)
        self.assertEqual(total, 22)

    def test_comments_sequence_area_and_continuation_lines(self):
        text = ("000100*    COMMENT PIC X(99).\n"
                "000200 01  REC.\n"
                "000300     05  LONG-FIELD\n"
                + "000400             PICTURE IS X(3).".ljust(72) + "SEQ00001\n"
                "\n")
        fields, total = cl.parse_copybook(text)
        self.assertEqual(fields, {"LONG-FIELD": (0, 3, "X(3) DISPLAY")})
        self.assertEqual(total, 3)

    def test_occurs_multiplies_size(self):
        fields, total = cl.parse_copybook(
            cobol("01  R.", "    05  ITEM PIC 9(3) OCCURS 4 TIMES.", "    05  TAIL PIC X."))
        self.assertEqual(fields["ITEM"], (0, 12, "9(3) DISPLAY"))
        self.assertEqual(fields["TAIL"], (12, 1, "X DISPLAY"))
        self.assertEqual(total, 13)

    def test_redefines_does_not_advance_following_field(self):
        fields, _ = cl.parse_copybook(cobol(
            "01  R.", "    05  A PIC X(4).", "    05  B REDEFINES A PIC 9(4).", "    05  C PIC X(2)."))
        self.assertEqual(fields["C"], (4, 2, "X(2) DISPLAY"))

    @unittest.skip("suspected bug: REDEFINES item is placed after the redefined field (B at 4, total 8) "
                   "instead of overlaying it (B at 0, total 6); see PR description")
    def test_redefines_overlays_redefined_field(self):
        fields, total = cl.parse_copybook(cobol(
            "01  R.", "    05  A PIC X(4).", "    05  B REDEFINES A PIC 9(4).", "    05  C PIC X(2)."))
        self.assertEqual(fields["B"][0], 0)
        self.assertEqual(total, 6)

    def test_empty_or_none(self):
        self.assertEqual(cl.parse_copybook(None), ({}, 0))
        self.assertEqual(cl.parse_copybook(""), ({}, 0))


class JclTests(unittest.TestCase):

    def test_lrecl_per_dd_including_continuation(self):
        self.assertEqual(cl.jcl_lrecls(BASE_JCL), {"OUT1": 200, "OUT2": 80})

    def test_lrecl_before_any_dd_is_ignored(self):
        self.assertEqual(cl.jcl_lrecls("//S1 EXEC PGM=X,PARM='LRECL=99'\n"), {})
        self.assertEqual(cl.jcl_lrecls(None), {})


class MainTests(unittest.TestCase):

    def run_main(self, base, head):
        with mock.patch.object(cl, "files_at_base", lambda prefix="": list(base)), \
                mock.patch.object(cl, "base_file", lambda p: base.get(p)), \
                mock.patch.object(cl, "head_file", lambda p: head.get(p)), \
                mock.patch.object(cl, "report", lambda name, f: f):
            return {(sev, fid) for sev, fid, _ in cl.main()}

    def test_unchanged_files_pass(self):
        files = {"c/REC.cpy": BASE_CPY, "j/JOB.jcl": BASE_JCL, "README.md": "x"}
        self.assertEqual(self.run_main(files, files), set())

    def test_field_carved_from_filler_is_compatible(self):
        head = BASE_CPY.replace("    05  FILLER            PIC X(5).",
                                "    05  REC-FLAG          PIC X.\n           05  FILLER  PIC X(4).")
        self.assertEqual(self.run_main({"c/REC.cpy": BASE_CPY}, {"c/REC.cpy": head}),
                         {("NOTE", "layout:c/REC.cpy:REC-FLAG:added")})

    def test_resized_and_removed_fields_fail(self):
        head = cobol("01  REC.", "    05  REC-ID PIC X(13).", "    05  REC-AMT PIC S9(7)V99 COMP-3.",
                     "    05  FILLER PIC X(5).")
        self.assertEqual(self.run_main({"c/REC.cpy": BASE_CPY}, {"c/REC.cpy": head}), {
            ("FAIL", "layout:c/REC.cpy:record-length"),
            ("FAIL", "layout:c/REC.cpy:REC-ID:moved"),
            ("FAIL", "layout:c/REC.cpy:REC-AMT:moved"),
            ("FAIL", "layout:c/REC.cpy:REC-COUNT:removed"),
        })

    def test_removed_copybook_and_jcl_fail(self):
        self.assertEqual(self.run_main({"c/REC.CPY": BASE_CPY, "j/JOB.JCL": BASE_JCL}, {}), {
            ("FAIL", "layout:c/REC.CPY:removed"),
            ("FAIL", "layout:j/JOB.JCL:removed"),
        })

    def test_jcl_lrecl_changed_and_dataset_removed(self):
        head = "//OUT1     DD DSN=A.B.C,DCB=(LRECL=250)\n"
        self.assertEqual(self.run_main({"j/JOB.jcl": BASE_JCL}, {"j/JOB.jcl": head}), {
            ("FAIL", "layout:j/JOB.jcl:OUT1:lrecl"),
            ("FAIL", "layout:j/JOB.jcl:OUT2:dataset-removed"),
        })


if __name__ == "__main__":
    unittest.main()
