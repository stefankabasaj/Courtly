"""Bounded concurrent read test for the disposable Courtly smoke stack."""
import json
import math
import os
import statistics
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from endurance import run as run_endurance

BASE = "http://localhost:8080/api/v1"
STAGES = ((4, 24), (12, 72), (4, 24))


def request(path, token):
    headers = {"Accept": "application/json", "Authorization": f"Bearer {token}"}
    with urlopen(Request(BASE + path, headers=headers), timeout=15) as response:
        return json.load(response)


def main():
    token = os.environ["COURTLY_LOAD_TOKEN"]
    court_id = os.environ["COURTLY_LOAD_COURT_ID"]
    day = os.environ["COURTLY_LOAD_DAY"]
    identity = request("/users/me", token)["id"]
    endpoints = [
        "/courts",
        f"/courts/{court_id}/availability?" + urlencode({"date": day}),
        "/bookings/my/history?size=2",
    ]

    def read(index):
        path = endpoints[index % len(endpoints)]
        start = time.perf_counter()
        result = request(path, token)
        if path == "/courts":
            assert any(court["id"] == court_id for court in result)
        elif "/availability" in path:
            assert isinstance(result, dict)
        else:
            assert len(result["content"]) <= 2
            assert all(row["userId"] == identity for row in result["content"])
        return (time.perf_counter() - start) * 1000

    report = []
    for workers, count in STAGES:
        start = time.perf_counter()
        with ThreadPoolExecutor(max_workers=workers) as executor:
            durations = sorted(executor.map(read, range(count)))
        elapsed = time.perf_counter() - start
        stage = {
            "concurrency": workers, "requests": count, "successful": len(durations),
            "median_ms": round(statistics.median(durations), 2),
            "p95_ms": round(durations[math.ceil(.95 * count) - 1], 2),
            "max_ms": round(durations[-1], 2),
            "requests_per_second": round(count / elapsed, 2),
        }
        report.append(stage)
        print(json.dumps(stage), flush=True)
    Path("test-results").mkdir(exist_ok=True)
    Path("test-results/load-report.json").write_text(json.dumps(report, indent=2) + "\n")
    run_endurance(read, ["-p", "courtly-smoke"], ["app", "postgres", "redis", "kafka", "nginx", "notifications"])


if __name__ == "__main__":
    main()
