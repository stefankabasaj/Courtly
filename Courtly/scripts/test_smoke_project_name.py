import pathlib
import subprocess
import unittest


class SmokeProjectNameTest(unittest.TestCase):
    def test_generated_name_is_valid_and_process_specific(self):
        script = pathlib.Path(__file__).with_name("smoke-test.sh")
        assignments = [
            line for line in script.read_text(encoding="utf-8").splitlines()
            if line.startswith("PROJECT=")
        ]
        self.assertEqual(len(assignments), 1)
        command = assignments[0] + '\nprintf "%s\\n" "$PROJECT"'
        names = [
            subprocess.check_output(["bash", "-c", command], text=True).strip()
            for _ in range(2)
        ]
        for name in names:
            self.assertRegex(name, r"^courtly-smoke-[0-9]+-[0-9]+$")
        self.assertNotEqual(names[0], names[1])


if __name__ == "__main__":
    unittest.main()
