import unittest
from quality_gate import check, EXPECTED_STAGES


class QualityGateTest(unittest.TestCase):
    def setUp(self):
        self.load = [
            {"concurrency": workers, "requests": count, "successful": count, "p95_ms": 100}
            for workers, count in EXPECTED_STAGES
        ]
        self.endurance = {"target_seconds": 30, "elapsed_seconds": 30,
                          "successful": 600, "requests_per_second": 20,
                          "p95_ms": 15, "errors": [], "containers_stable": True}
        self.recovery = {"verified": True, "tables": 7}

    def errors(self):
        return check(self.load, self.endurance, self.recovery)

    def test_pass(self):
        self.assertEqual(self.errors(), [])

    def test_reject_slow_burst(self):
        self.load[1]["p95_ms"] = 751
        self.assertTrue(self.errors())

    def test_reject_nonfinite_latency(self):
        self.endurance["p95_ms"] = float("nan")
        self.assertTrue(self.errors())

    def test_reject_incomplete_load(self):
        self.load[0]["successful"] = 23
        self.assertTrue(self.errors())

    def test_reject_endurance_regressions(self):
        for changes in ({"elapsed_seconds": 2}, {"successful": 2},
                        {"requests_per_second": 1}, {"containers_stable": False},
                        {"errors": ["TimeoutError"]}, {"p95_ms": 251}):
            with self.subTest(changes=changes):
                self.assertTrue(check(self.load, {**self.endurance, **changes}, self.recovery))

    def test_reject_missing_restore(self):
        self.recovery = {}
        self.assertTrue(self.errors())

    def test_reject_malformed_reports(self):
        self.assertTrue(check(None, [], None))


if __name__ == "__main__":
    unittest.main()
