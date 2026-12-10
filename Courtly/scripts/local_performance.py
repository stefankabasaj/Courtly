#!/usr/bin/env python3
"""Measure read latency against a locally running Courtly stack."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
import math
import os
from pathlib import Path
import time
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener

BASE_URL = "http://127.0.0.1:8080/api/v1"
ROUTES = ("/courts", "/bookings/my", "/users/me")


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def percentile(values, percent):
    ordered = sorted(values)
    return ordered[max(0, math.ceil(len(ordered) * percent / 100) - 1)]


def measure(route, token):
    start = time.perf_counter()
    status = 0
    try:
        req = Request(BASE_URL + route, headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/json",
        })
        with build_opener(ProxyHandler({}), NoRedirect()).open(req, timeout=10) as response:
            status = response.status
            json.load(response)
    except HTTPError as exc:
        status = exc.code
        exc.close()
    except (OSError, URLError, ValueError):
        status = 0
    return status, (time.perf_counter() - start) * 1000


def summarize(samples):
    successes = [ms for status, ms in samples if status == 200]
    statuses = {}
    for status, _ in samples:
        key = str(status) if status else "transport_or_json_error"
        statuses[key] = statuses.get(key, 0) + 1
    return {
        "requests": len(samples),
        "successful": len(successes),
        "status_counts": statuses,
        "p50_ms": round(percentile(successes, 50), 2) if successes else None,
        "p95_ms": round(percentile(successes, 95), 2) if successes else None,
        "p99_ms": round(percentile(successes, 99), 2) if successes else None,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--requests", type=int, default=120, help="Measured requests per route")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--output", type=Path, default=Path("target/local-performance.json"))
    args = parser.parse_args()
    if not 1 <= args.requests <= 500 or not 1 <= args.workers <= 16:
        parser.error("Use 1–500 requests per route and 1–16 workers.")
    token = os.environ.get("COURTLY_ACCESS_TOKEN")
    if not token:
        parser.error("Set COURTLY_ACCESS_TOKEN to a synthetic local user's access token.")

    report = {"base_url": BASE_URL, "workers": args.workers, "requests_per_route": args.requests,
              "warmup_per_route": 3, "routes": {}}
    failed = False
    for route in ROUTES:
        for _ in range(3):
            if measure(route, token)[0] != 200:
                parser.error(f"Warmup failed for {route}; check the local stack and token.")
        start = time.perf_counter()
        with ThreadPoolExecutor(max_workers=args.workers) as pool:
            samples = list(pool.map(lambda _: measure(route, token), range(args.requests)))
        elapsed = time.perf_counter() - start
        result = summarize(samples)
        result["elapsed_seconds"] = round(elapsed, 3)
        result["successful_requests_per_second"] = round(result["successful"] / elapsed, 2)
        report["routes"][route] = result
        failed |= result["successful"] != args.requests

    args.output.parent.mkdir(parents=True, exist_ok=True)
    content = json.dumps(report, indent=2) + "\n"
    args.output.write_text(content, encoding="utf-8")
    print(content, end="")
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
