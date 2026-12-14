import unittest
from endurance import stable_containers, summarize


class EnduranceTest(unittest.TestCase):
    def test_latency_summary(self):
        self.assertEqual(summarize([4, 1, 2, 3]), {"median_ms": 2.5, "p95_ms": 4, "max_ms": 4})
        self.assertEqual(summarize([]), {})

    def test_detects_restart_replacement_and_oom(self):
        healthy = {"restarts": 0, "oom_killed": False, "running": True}
        before = {"a": healthy}
        self.assertTrue(stable_containers(before, {"a": dict(healthy)}))
        self.assertFalse(stable_containers(before, {"b": healthy}))
        self.assertFalse(stable_containers(before, {"a": dict(healthy, restarts=1)}))
        self.assertFalse(stable_containers(before, {"a": dict(healthy, oom_killed=True)}))
        self.assertFalse(stable_containers(before, {"a": dict(healthy, running=False)}))


if __name__ == "__main__":
    unittest.main()
