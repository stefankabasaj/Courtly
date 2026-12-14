#!/usr/bin/env bash
# Restore a synthetic test database into a new, disposable database.
# Never run against production or a database with active writers.
set -euo pipefail
umask 077

if [[ "${1:-}" != "--disposable" ]]; then
    echo "Usage: $0 --disposable [docker compose options]" >&2
    exit 2
fi
shift
compose=(docker compose "$@")
schema="courtly"
scratch="restore_check_$(date +%s)_${RANDOM}_${RANDOM}"
work=$(mktemp -d)
created=false

cleanup() {
    local status=$?
    if [[ "$created" == true ]]; then
        if ! "${compose[@]}" exec -T postgres sh -ec 'dropdb -U "$POSTGRES_USER" "$1"' sh "$scratch"; then
            echo "Could not remove disposable restore database: $scratch" >&2
            status=1
        fi
    fi
    rm -rf -- "$work"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

source_db=$("${compose[@]}" exec -T postgres printenv POSTGRES_DB)
[[ -n "$source_db" && "$source_db" != "$scratch" ]]
[[ "$scratch" =~ ^restore_check_[0-9_]+$ ]]

psql_db() {
    "${compose[@]}" exec -T postgres sh -ec '
        exec psql -X -qAt -v ON_ERROR_STOP=1 -v "schema=$2" -d "$1" -U "$POSTGRES_USER" -f -
    ' sh "$1" "$schema"
}

manifest() {
    # Hash complete rows in stable order for the small CI fixture. Keep
    # row contents and hashes out of CI logs and uploaded artifacts.
    psql_db "$1" <<'SQL'
select format(
    'select %L, count(*), md5(coalesce(string_agg(md5(to_jsonb(t)::text), %L order by md5(to_jsonb(t)::text)), %L)) from %I.%I t;',
    tablename, '', '', schemaname, tablename)
from pg_tables where schemaname = :'schema' order by tablename
\gexec
select 'constraints', count(*),
       md5(coalesce(string_agg(n.nspname || '.' || c.relname || ':' || k.conname || ':' ||
           pg_get_constraintdef(k.oid), chr(10) order by c.relname, k.conname), ''))
from pg_constraint k join pg_class c on c.oid = k.conrelid
join pg_namespace n on n.oid = c.relnamespace where n.nspname = :'schema';
select 'indexes', count(*),
       md5(coalesce(string_agg(indexdef, chr(10) order by indexname), ''))
from pg_indexes where schemaname = :'schema';
SQL
}

fixture_ok=$(psql_db "$source_db" <<'SQL'
select (select count(*) from courtly.users) >= 2 and (select count(*) from courtly.bookings) > 0 and (select count(*) from courtly.payments) > 0;
SQL
)
[[ "$fixture_ok" == t ]] || { echo "Restore check requires populated synthetic fixtures" >&2; exit 1; }

start=$(date +%s)
manifest "$source_db" > "$work/source.manifest"
"${compose[@]}" exec -T postgres sh -ec '
    exec pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom
' > "$work/database.dump"
test -s "$work/database.dump"

# Create only a new database. Never restore into the source.
"${compose[@]}" exec -T postgres sh -ec 'createdb -U "$POSTGRES_USER" -T template0 "$1"' sh "$scratch"
created=true
"${compose[@]}" exec -T postgres sh -ec '
    exec pg_restore -U "$POSTGRES_USER" -d "$1" --exit-on-error --no-owner --no-privileges
' sh "$scratch" < "$work/database.dump"

manifest "$scratch" > "$work/restored.manifest"
if ! cmp -s "$work/source.manifest" "$work/restored.manifest"; then
    echo "Restore verification failed: table data or schema manifest differs" >&2
    exit 1
fi
manifest "$source_db" > "$work/source-after.manifest"
if ! cmp -s "$work/source.manifest" "$work/source-after.manifest"; then
    echo "Source changed during restore verification; stop application writers" >&2
    exit 1
fi

elapsed=$(( $(date +%s) - start ))
tables=$(( $(wc -l < "$work/restored.manifest") - 2 ))
mkdir -p test-results
printf '{"verified":true,"tables":%d,"elapsed_seconds":%d}\n' "$tables" "$elapsed" > test-results/restore-report.json
echo "Restore verified: $tables tables, constraints and indexes in ${elapsed}s"
