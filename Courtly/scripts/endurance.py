"""Bounded sustained reads and container resource snapshots for local CI."""
import json
import math
import os
import statistics
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


def command(args):
    return subprocess.check_output(args, text=True, timeout=20).strip()


def snapshot(compose_args, services):
    ids = command(["docker", "compose", *compose_args, "ps", "-q", *services]).splitlines()
    if not ids:
        raise RuntimeError("No running application containers")
    states = {}
    for line in command([
        "docker", "inspect", "--format",
        "{{.Id}} {{.RestartCount}} {{.State.OOMKilled}} {{.State.Running}}", *ids
    ]).splitlines():
        identifier, restarts, oom, running = line.split()
        states[identifier] = {"restarts": int(restarts), "oom_killed": oom == "true",
                              "running": running == "true"}
    stats = [
        json.loads(line) for line in command([
            "docker", "stats", "--no-stream", "--format", "{{json .}}", *ids
        ]).splitlines()
    ]
    return {"states": states, "resources": [
        {"container": row["Name"], "cpu": row["CPUPerc"], "memory": row["MemUsage"],
         "memory_percent": row["MemPerc"], "pids": row["PIDs"]} for row in stats
    ]}


def stable_containers(before, after):
    if before.keys() != after.keys():
        return False
    return all(
        before[key]["restarts"] == state["restarts"]
        and not before[key]["oom_killed"] and not state["oom_killed"]
        and before[key]["running"] and state["running"]
        for key, state in after.items()
    )


def summarize(durations):
    ordered = sorted(durations)
    if not ordered:
        return {}
    return {
        "median_ms": round(statistics.median(ordered), 2),
        "p95_ms": round(ordered[math.ceil(.95 * len(ordered)) - 1], 2),
        "max_ms": round(ordered[-1], 2),
    }


def run(read, compose_args, services):
    seconds = int(os.environ.get("ENDURANCE_SECONDS", "30"))
    if not 15 <= seconds <= 300:
        raise ValueError("ENDURANCE_SECONDS must be between 15 and 300")
    workers = 4
    interval = .2  # at most 20 requests/s across four workers
    before = snapshot(compose_args, services)
    start = time.monotonic()
    deadline = start + seconds

    def worker(index):
        durations = []
        errors = []
        sequence = index
        # Offset starts so all workers do not send at exactly the same moment.
        time.sleep(index * interval / workers)
        while time.monotonic() < deadline:
            tick = time.monotonic()
            try:
                durations.append(read(sequence))
            except Exception as exc:
                # Do not expose request headers, credentials, or response bodies.
                errors.append(type(exc).__name__)
                break
            sequence += workers
            time.sleep(max(0, min(interval - (time.monotonic() - tick), deadline - time.monotonic())))
        return durations, errors

    with ThreadPoolExecutor(max_workers=workers) as executor:
        results = list(executor.map(worker, range(workers)))
    elapsed = time.monotonic() - start
    durations = [value for values, _ in results for value in values]
    errors = [error for _, failures in results for error in failures]
    after = snapshot(compose_args, services)
    stable = stable_containers(before["states"], after["states"])
    report = {
        "target_seconds": seconds,
        "elapsed_seconds": round(elapsed, 2),
        "workers": workers,
        "max_target_requests_per_second": workers / interval,
        "successful": len(durations),
        "errors": errors,
        "requests_per_second": round(len(durations) / elapsed, 2),
        **summarize(durations),
        "containers_stable": stable,
        "before": before,
        "after": after,
    }
    Path("test-results").mkdir(exist_ok=True)
    Path("test-results/endurance-report.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps({key: value for key, value in report.items() if key not in ("before", "after")}),
          flush=True)
    if errors or not durations or not stable:
        raise RuntimeError("Endurance smoke failed: request error or container instability")
