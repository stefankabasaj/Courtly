import subprocess
import tempfile
import unittest
from pathlib import Path

HELPER = Path(__file__).with_name("restore-diff.awk")


class RestoreDiffTest(unittest.TestCase):
    def compare(self, source, restored):
        with tempfile.TemporaryDirectory() as directory:
            expected = Path(directory) / "source"
            actual = Path(directory) / "restored"
            expected.write_text(source)
            actual.write_text(restored)
            return sorted(subprocess.check_output(
                ["awk", "-f", str(HELPER), str(expected), str(actual)],
                text=True, timeout=5).splitlines())

    def test_equal_manifests(self):
        rows = "table:public.users|2|private-hash\nindex:public.users_pkey|other-hash\n"
        self.assertEqual(self.compare(rows, rows), [])

    def test_changed_missing_extra_without_hashes(self):
        original = "table:public.users|2|source-secret\nindex:public.users_pkey|index-secret\n"
        restored = "table:public.users|1|restored-secret\ncolumn:public.users.id|column-secret\n"
        self.assertEqual(self.compare(original, restored), [
            "Changed object: table:public.users",
            "Missing object: index:public.users_pkey",
            "Unexpected object: column:public.users.id",
        ])

    def test_empty_manifests(self):
        row = "table:public.users|1|private-hash\n"
        self.assertEqual(self.compare("", row), ["Unexpected object: table:public.users"])
        self.assertEqual(self.compare(row, ""), ["Missing object: table:public.users"])
        self.assertEqual(self.compare("", ""), [])


if __name__ == "__main__":
    unittest.main()
