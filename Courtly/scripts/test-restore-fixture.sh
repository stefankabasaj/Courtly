#!/usr/bin/env bash
# Small, isolated regression fixture for the same restore verifier used by full CI.
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
work=$(mktemp -d)
project="restore-fixture-$(date +%s)-${RANDOM}"
compose=(docker compose -f "$work/compose.yml" -p "$project")
cleanup() {
    local status=$?
    "${compose[@]}" down -v --remove-orphans >/dev/null 2>&1 || status=1
    rm -rf -- "$work"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
cat > "$work/compose.yml" <<'YAML'
services:
  postgres:
    image: postgres:16-alpine
    environment:
      POSTGRES_USER: fixture_owner
      POSTGRES_PASSWORD: disposable-fixture-only
      POSTGRES_DB: restore_fixture
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U fixture_owner -d restore_fixture"]
      interval: 2s
      timeout: 3s
      retries: 30
YAML
"${compose[@]}" up -d --wait --wait-timeout 90
"${compose[@]}" exec -T postgres psql -X -v ON_ERROR_STOP=1 -U fixture_owner -d restore_fixture < scripts/restore-fixture.sql
bash scripts/verify-restore.sh --disposable -f "$work/compose.yml" -p "$project"
python3 - <<'PY'
import json
from pathlib import Path
report = json.loads(Path("test-results/restore-report.json").read_text())
assert report["verified"] is True
assert report["tables"] == 4, report
PY
