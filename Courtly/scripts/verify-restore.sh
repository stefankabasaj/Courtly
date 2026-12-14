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

mkdir -p test-results
rm -f -- test-results/restore-report.json

source_db=$("${compose[@]}" exec -T postgres printenv POSTGRES_DB)
[[ -n "$source_db" && "$source_db" != "$scratch" ]]
[[ "$scratch" =~ ^restore_check_[0-9_]+$ ]]

psql_db() {
    "${compose[@]}" exec -T postgres sh -ec '
        exec psql -X -qAt -v ON_ERROR_STOP=1 -v "schema=$2" -d "$1" -U "$POSTGRES_USER" -f -
    ' sh "$1" "$schema"
}

manifest() {
    # Use identical formatting and object visibility in both databases.
    # Compare individual objects, not a single opaque aggregate. Hashes
    # and row contents stay in private temporary files.
    psql_db "$1" <<'SQL' | LC_ALL=C sort
set search_path = pg_catalog;
set timezone = 'UTC';
set datestyle = 'ISO, YMD';
set extra_float_digits = 3;
set bytea_output = 'hex';
select format(
    'select %L, count(*), md5(coalesce(string_agg(md5(to_jsonb(t)::text), %L order by md5(to_jsonb(t)::text) collate "C"), %L)) from %I.%I t;',
    'table:' || schemaname || '.' || tablename, '', '', schemaname, tablename)
from pg_tables where schemaname = :'schema' order by tablename
\gexec
select 'constraint:' || n.nspname || '.' || c.relname || '.' || k.conname,
       md5(pg_get_constraintdef(k.oid, false) || ':validated=' || k.convalidated::text)
from pg_constraint k join pg_class c on c.oid = k.conrelid
join pg_namespace n on n.oid = c.relnamespace where n.nspname = :'schema';
select 'index:' || n.nspname || '.' || c.relname,
       md5(pg_get_indexdef(c.oid, 0, false) || ':valid=' || i.indisvalid::text)
from pg_index i join pg_class c on c.oid = i.indexrelid
join pg_namespace n on n.oid = c.relnamespace where n.nspname = :'schema';
select 'column:' || n.nspname || '.' || c.relname || '.' || a.attname,
       md5(format_type(a.atttypid, a.atttypmod) || ':' || a.attnotnull::text || ':' ||
           coalesce(pg_get_expr(d.adbin, d.adrelid), '') || ':' || a.attidentity::text || ':' || a.attgenerated::text)
from pg_attribute a join pg_class c on c.oid = a.attrelid
join pg_namespace n on n.oid = c.relnamespace
left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum
where n.nspname = :'schema' and c.relkind in ('r', 'p')
  and a.attnum > 0 and not a.attisdropped;
SQL
}

# Emit only the names of missing, extra or changed objects, never hashes or data.
report_differences() {
    awk -F '|' '
        NR == FNR { expected[$1] = $0; next }
        {
            if (!($1 in expected)) print "Unexpected object: " $1
            else if (expected[$1] != $0) print "Changed object: " $1
            delete expected[$1]
        }
        END { for (key in expected) print "Missing object: " key }
    ' "$1" "$2" | LC_ALL=C sort >&2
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
    report_differences "$work/source.manifest" "$work/restored.manifest"
    exit 1
fi
manifest "$source_db" > "$work/source-after.manifest"
if ! cmp -s "$work/source.manifest" "$work/source-after.manifest"; then
    echo "Source changed during restore verification; stop application writers" >&2
    report_differences "$work/source.manifest" "$work/source-after.manifest"
    exit 1
fi

elapsed=$(( $(date +%s) - start ))
tables=$(grep -c '^table:' "$work/restored.manifest")
mkdir -p test-results
printf '{"verified":true,"tables":%d,"elapsed_seconds":%d}\n' "$tables" "$elapsed" > test-results/restore-report.json
echo "Restore verified: $tables tables, constraints and indexes in ${elapsed}s"
