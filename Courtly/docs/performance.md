# Local performance checks

Use the read-latency script to compare revisions under the same local conditions. It is not a capacity benchmark or a production SLA.

Start the Compose environment using the [local setup guide](local-setup.md). Register and sign in with a synthetic user, then put the short-lived access token in the environment without adding it to Git:

```bash
read -rs COURTLY_ACCESS_TOKEN
export COURTLY_ACCESS_TOKEN
python3 scripts/local_performance.py --requests 120 --workers 4
unset COURTLY_ACCESS_TOKEN
```

Run from `Courtly/`. The script targets only the loopback API on port 8080, refuses redirects and bypasses proxy settings, performs three warmup reads per route, and measures court listing, the current user's bookings and profile. It reports HTTP status counts, successful requests per second, and nearest-rank p50/p95/p99 latency for successful JSON responses. Any measured failure causes a nonzero exit code. No credentials or response bodies are included in the report.

The JSON report is written to `target/local-performance.json`. Record the revision, CPU, RAM, Docker allocation, dataset size, concurrency and repeat count alongside any published result. Use the same synthetic dataset and settings for comparisons. A clean small dataset may substantially understate real workload latency.

Run the aggregation tests independently:

```bash
python3 -m unittest discover -s scripts -p 'test_local_performance.py'
```

The existing [smoke test](review-guide.md) covers booking conflicts and consistency across API replicas. This script measures only reads, not booking writes or concurrent payment throughput. CI runs a smaller 30-request-per-route sample against its throwaway stack and retains the JSON report as an artifact when the benchmark runs. ### Baseline measurement

The [December 10 CI run](https://github.com/stefankabasaj/Courtly/actions/runs/48452334447) at `0d291f0` (Spring Boot 3.5) used four workers, a fresh synthetic dataset and 30 measured reads per endpoint. All 90 requests succeeded. P95 latency was 43.54 ms for `/courts`, 41.62 ms for `/bookings/my` and 40.26 ms for `/users/me`. This is a small smoke-test baseline, not a production throughput claim. Repeat on the current revision before comparing framework versions.

### Spring Boot 4 smoke measurement

The [CI run on December 10](https://github.com/stefankabasaj/Courtly/actions/runs/48562530104) at `8169a95` used the same four-worker, 30-read-per-route configuration. All 90 requests succeeded.

| Route | P50 (ms) | P95 (ms) | P99 (ms) |
| --- | ---: | ---: | ---: |
| `/courts` | 31.34 | 49.85 | 52.76 |
| `/bookings/my` | 19.33 | 32.55 | 38.10 |
| `/users/me` | 20.66 | 38.25 | 43.37 |

These isolated CI samples use different runner instances and a small dataset. They do not establish a framework speedup or production capacity.
