"""Unit tests for latency aggregation; no running application required."""
import unittest
from local_performance import percentile, summarize


class PerformanceReportTest(unittest.TestCase):
    def test_nearest_rank(self):
        self.assertEqual(percentile([40, 10, 20, 30], 50), 20)
        self.assertEqual(percentile([40, 10, 20, 30], 95), 40)

    def test_failures_are_counted_and_excluded_from_latency(self):
        report = summarize([(200, 10), (200, 20), (500, 1), (0, 100)])
        self.assertEqual(report["successful"], 2)
        self.assertEqual(report["requests"], 4)
        self.assertEqual(report["status_counts"], {"200": 2, "500": 1, "transport_or_json_error": 1})
        self.assertEqual(report["p95_ms"], 20)

    def test_no_successful_samples(self):
        report = summarize([(401, 1)])
        self.assertIsNone(report["p50_ms"])
        self.assertIsNone(report["p95_ms"])
        self.assertIsNone(report["p99_ms"])


if __name__ == "__main__":
    unittest.main()
