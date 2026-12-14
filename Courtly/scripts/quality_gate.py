"""Enforce conservative local CI performance budgets, not production SLOs."""
import json
import math
from pathlib import Path

EXPECTED_STAGES = ((4, 24), (12, 72), (4, 24))
BURST_P95_MS = 750
ENDURANCE_P95_MS = 250
MIN_ENDURANCE_RATE = 15


def numeric(value):
    return type(value) in (int, float) and math.isfinite(value) and value >= 0


def check(load, endurance, recovery):
    errors = []
    if not isinstance(load, list) or len(load) != len(EXPECTED_STAGES):
        errors.append("Expected three burst stages")
    else:
        for i, (stage, (workers, count)) in enumerate(zip(load, EXPECTED_STAGES), 1):
            if not isinstance(stage, dict):
                errors.append(f"Invalid burst stage {i}")
                continue
            if (stage.get("concurrency"), stage.get("requests"), stage.get("successful")) != (workers, count, count):
                errors.append(f"Burst stage {i}: incorrect workload or incomplete requests")
            p95 = stage.get("p95_ms")
            if not numeric(p95) or p95 > BURST_P95_MS:
                errors.append(f"Burst stage {i}: p95 exceeds {BURST_P95_MS} ms or is invalid")
    if not isinstance(endurance, dict):
        errors.append("Invalid endurance report")
    else:
        target = endurance.get("target_seconds")
        elapsed = endurance.get("elapsed_seconds")
        count = endurance.get("successful")
        rate = endurance.get("requests_per_second")
        p95 = endurance.get("p95_ms")
        if type(target) is not int or not 15 <= target <= 300 or not numeric(elapsed) or elapsed < target - .5:
            errors.append("Endurance duration missing or too short")
        if not numeric(rate) or rate < MIN_ENDURANCE_RATE or not numeric(count) or count < 15 * (target if type(target) is int and 15 <= target <= 300 else 15):
            errors.append("Endurance workload below minimum throughput")
        if not numeric(p95) or p95 > ENDURANCE_P95_MS:
            errors.append(f"Endurance p95 exceeds {ENDURANCE_P95_MS} ms or is invalid")
        if endurance.get("errors") != [] or endurance.get("containers_stable") is not True:
            errors.append("Endurance request errors or unstable containers")
    if not isinstance(recovery, dict) or recovery.get("verified") is not True or type(recovery.get("tables")) is not int or recovery["tables"] < 4:
        errors.append("Missing or unsuccessful database restore verification")
    return errors


def main():
    directory = Path("test-results")
    paths = ["load-report.json", "endurance-report.json", "restore-report.json"]
    try:
        reports = [json.loads((directory / path).read_text()) for path in paths]
        errors = check(*reports)
    except (OSError, ValueError, TypeError) as exc:
        errors = [f"Report unavailable or invalid: {type(exc).__name__}"]
    result = {"passed": not errors, "failures": errors,
              "budgets": {"burst_p95_ms": BURST_P95_MS, "endurance_p95_ms": ENDURANCE_P95_MS,
                          "minimum_endurance_requests_per_second": MIN_ENDURANCE_RATE}}
    directory.mkdir(exist_ok=True)
    (directory / "quality-gate-report.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result), flush=True)
    if errors:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
