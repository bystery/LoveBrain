#!/usr/bin/env bash
#
# scripts/assert_upgrade_state.sh
#
# Post-over-install assertions for the v1.4.x -> v1.5 upgrade gate.
#
# Every check below is an assertion that FAILS the job:
#   1. the installed package now reports the candidate's versionCode/versionName
#      (proof the upgrade install replaced the old app instead of no-oping)
#   2. every fixture file written by scripts/write_upgrade_fixture.sh still
#      exists, is non-empty and still contains the fixture sentinel — the old
#      user data survived the over-install untouched
#   3. the legacy knowledge base was migrated into the v1.5 Room database:
#      the person row LegacyV142Migrator derives from the fixture directory
#      exists, and the fixture's chat lines are present as that person's
#      chat_messages rows. This is the proof that old data is READABLE by the
#      new app, not merely that the files are still on disk.
#   4. the main screen starts cleanly and ends up resumed/foreground
#   5. the app process is alive and the logcat dump carries no fatal evidence
#
# The migration runs on a background coroutine after app start, so check 3 polls
# for up to MIGRATION_TIMEOUT_SECONDS instead of asserting once after a sleep.
#
# Usage:
#   bash scripts/assert_upgrade_state.sh --manifest fixtures/upgrade-fixture-manifest.txt \
#        --expected-version-name 1.5.0 --expected-version-code 12 --database lovebrain_v15.db \
#        [--package com.lovebrain.app] [--logcat fixtures/logcat-upgrade.txt] \
#        [--out-dir fixtures] [--activity com.lovebrain.app/.ui.MainActivity]...
#
# Exit codes: 0 all assertions hold, 1 an assertion failed, 2 usage/tooling.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/gate_lib.sh
. "$SCRIPT_DIR/lib/gate_lib.sh"
# shellcheck source=lib/device_lib.sh
. "$SCRIPT_DIR/lib/device_lib.sh"

MANIFEST=""
EXPECTED_VERSION_NAME=""
EXPECTED_VERSION_CODE=""
DATABASE=""
LOGCAT=""
OUT_DIR="fixtures"
MIGRATION_TIMEOUT_SECONDS="${MIGRATION_TIMEOUT_SECONDS:-60}"
declare -a ACTIVITIES=()

while [ $# -gt 0 ]; do
  case "$1" in
    --package) PKG="$2"; shift 2 ;;
    --manifest) MANIFEST="$2"; shift 2 ;;
    --expected-version-name) EXPECTED_VERSION_NAME="$2"; shift 2 ;;
    --expected-version-code) EXPECTED_VERSION_CODE="$2"; shift 2 ;;
    --database) DATABASE="$2"; shift 2 ;;
    --logcat) LOGCAT="$2"; shift 2 ;;
    --out-dir) OUT_DIR="$2"; shift 2 ;;
    --activity) ACTIVITIES+=("$2"); shift 2 ;;
    -h | --help) die_usage "see header of $0" ;;
    *) die_usage "unknown option: $1" ;;
  esac
done

[ -n "$MANIFEST" ] || die_usage "--manifest is required (written by write_upgrade_fixture.sh)"
require_file "$MANIFEST" "fixture manifest"
[ -n "$EXPECTED_VERSION_NAME" ] || die_usage "--expected-version-name is required"
[ -n "$EXPECTED_VERSION_CODE" ] || die_usage "--expected-version-code is required"
[ -n "$DATABASE" ] || die_usage "--database is required (the v1.5 Room database file name)"
case "$DATABASE" in
  */* | *.*) ;;
  *) die_usage "--database must be a plain file name such as lovebrain_v15.db" ;;
esac
require_cmd python
[ "${#ACTIVITIES[@]}" -gt 0 ] || ACTIVITIES=("$PKG/.ui.MainActivity")

DATA_ROOT="/data/data/$PKG"
mkdir -p "$OUT_DIR"
PULLED="$OUT_DIR/upgraded-data"
mkdir -p "$PULLED"

init_device_mode

CHECKS=0
FAILURES=0

check() {
  # check <description> <0-or-nonzero-status> — one assertion, always counted.
  local desc="$1" rc="$2"
  CHECKS=$((CHECKS + 1))
  if [ "$rc" -eq 0 ]; then
    ok "$desc"
  else
    FAILURES=$((FAILURES + 1))
    printf '%s  FAIL %s\n' "$GATE_LOG_PREFIX" "$desc" >&2
  fi
}

# ── 1. the candidate is actually installed ──────────────────────────────────
INSTALLED_NAME="$(device_current_version_name)"
INSTALLED_CODE="$(device_current_version_code)"
log "installed package reports versionName=$INSTALLED_NAME versionCode=$INSTALLED_CODE"
[ "$INSTALLED_NAME" = "$EXPECTED_VERSION_NAME" ] ||
  die "the installed versionName is '$INSTALLED_NAME', not the candidate '$EXPECTED_VERSION_NAME' — the upgrade install did not take effect"
[ "$INSTALLED_CODE" = "$EXPECTED_VERSION_CODE" ] ||
  die "the installed versionCode is '$INSTALLED_CODE', not the candidate '$EXPECTED_VERSION_CODE' — the upgrade install did not take effect"

# ── 2. old data survived and is still readable ──────────────────────────────
FIXTURE_ROWS=0
KB_DIR=""
while IFS='|' read -r rel sentinel desc; do
  [ -n "$rel" ] || continue
  case "$rel" in
    files/*) ;;
    *)
      if [ "$rel" = "kb_name" ]; then
        KB_DIR="files/knowledge/$sentinel"
      fi
      continue
      ;;
  esac
  FIXTURE_ROWS=$((FIXTURE_ROWS + 1))
  assert_safe_path "$rel"
  rc=0
  dev_run "test -s $rel" || rc=1
  check "fixture file still exists and is non-empty: $rel ($desc)" "$rc"
  rc=0
  if [ "$DEVICE_MODE" = "run-as" ]; then
    dev_capture "grep -q $sentinel $rel && echo YES" | grep -q '^YES$' || rc=1
  else
    adb shell "grep -q $sentinel $DATA_ROOT/$rel && echo YES" | tr -d '\r' | grep -q '^YES$' || rc=1
  fi
  check "old user data is still readable after the upgrade: $rel carries '$sentinel'" "$rc"
  # keep a copy of the evidence off the device
  local_dest="$PULLED/$(basename "$rel")"
  rc=0
  device_pull_file "$rel" "$local_dest" || rc=1
  check "upgrade evidence extracted: $local_dest" "$rc"
done <"$MANIFEST"

if [ "$FIXTURE_ROWS" -gt 0 ]; then
  check "the fixture manifest listed at least one data file" 0
else
  check "the fixture manifest listed at least one data file" 1
fi
[ "$FIXTURE_ROWS" -gt 0 ] ||
  die "no fixture files were listed in $MANIFEST — nothing was verified, so the upgrade gate cannot pass"

[ -n "$KB_DIR" ] || die "the manifest does not record kb_name; the migrated person row cannot be located"
KB_NAME="$(basename "$KB_DIR")"
# The marker the fixture put INSIDE the chat lines (the sentinel only lives in
# markdown headings, which the migrator does not carry into Room).
CHAT_MARKER="$(grep -m1 '^chat_marker|' "$MANIFEST" | cut -d'|' -f2)"
[ -n "$CHAT_MARKER" ] || die "the manifest does not record chat_marker; the migrated chat rows cannot be located"

# ── 3. legacy knowledge base migrated into the v1.5 Room database ───────────
# LegacyV142Migrator derives the person row id from the legacy directory name,
# so the row the fixture should become is known without reading the app's mind.
PERSON_ID="legacy_$KB_NAME"
DB_DIR="databases"
DB_WORK="$OUT_DIR/migrated-db"
rm -rf "$DB_WORK"
mkdir -p "$DB_WORK"

# Read the pulled database with the host's python (no sqlite3 binary is assumed
# on the device or on PATH). The -wal/-shm sidecars must sit next to the main
# file for SQLite to replay the write-ahead log, which is where freshly inserted
# rows live right after the migration.
PROBE="$(mktemp)"
trap 'rm -f "$PROBE"' EXIT
cat >"$PROBE" <<'PY'
import sqlite3, sys

db, person_id, marker = sys.argv[1], sys.argv[2], sys.argv[3]
state = sqlite3.connect(db)
try:
    tables = {r[0] for r in state.execute("select name from sqlite_master where type='table'")}
    if "persons" not in tables or "chat_messages" not in tables:
        print("NOTABLES")
        sys.exit(0)
    person = state.execute("select count(*) from persons where id = ?", (person_id,)).fetchone()[0]
    if person == 0:
        print("NOPERSON")
        sys.exit(0)
    rows = state.execute(
        "select count(*) from chat_messages where personId = ? and text like ?", (person_id, "%" + marker + "%")
    ).fetchone()[0]
    print("OK rows=%d" % rows)
except sqlite3.DatabaseError as error:
    print("ERROR %s" % type(error).__name__)
    sys.exit(0)
PY

# The migration is launched from Application.onCreate on a background coroutine,
# so right after the over-install the database may not exist yet or may still be
# empty. Poll instead of asserting on the first observation.
VERDICT=""
for _ in $(seq 1 "$MIGRATION_TIMEOUT_SECONDS"); do
  rm -f "$DB_WORK"/"$DATABASE" "$DB_WORK"/"$DATABASE"-wal "$DB_WORK"/"$DATABASE"-shm
  if device_yes_no "test -s $DB_DIR/$DATABASE && echo ok" = "YES"; then
    device_pull_file "$DB_DIR/$DATABASE" "$DB_WORK/$DATABASE" || true
    for sidecar in wal shm; do
      if device_yes_no "test -f $DB_DIR/$DATABASE-$sidecar && echo ok" = "YES"; then
        device_pull_file "$DB_DIR/$DATABASE-$sidecar" "$DB_WORK/$DATABASE-$sidecar" || true
      fi
    done
    if [ -s "$DB_WORK/$DATABASE" ]; then
      VERDICT="$(python "$PROBE" "$DB_WORK/$DATABASE" "$PERSON_ID" "$CHAT_MARKER" 2>&1 | tr -d '\r')"
      case "$VERDICT" in
        OK*) break ;;
        *) log "migration not visible yet: $VERDICT" ;;
      esac
    fi
  else
    log "Room database $DATABASE not created yet"
  fi
  sleep 2
done
log "legacy person '$PERSON_ID': $VERDICT"

case "$VERDICT" in
  OK*)
    check "legacy knowledge base migrated into Room: person '$PERSON_ID' exists" 0
    check "fixture chat lines migrated as that person's chat_messages rows ($VERDICT)" 0
    ;;
  NOTABLES) check "Room database has the persons and chat_messages tables" 1 ;;
  NOPERSON) check "legacy knowledge base migrated into Room: person '$PERSON_ID' exists" 1 ;;
  ERROR*) check "pulled Room database can be read ($VERDICT)" 1 ;;
  *) check "legacy knowledge base was migrated within ${MIGRATION_TIMEOUT_SECONDS}s (last: '${VERDICT:-nothing observed}')" 1 ;;
esac
if [ -s "$DB_WORK/$DATABASE" ]; then
  cp "$DB_WORK/$DATABASE" "$PULLED/$DATABASE"
else
  log "no Room database was pulled off the device; nothing to keep as evidence"
fi

# ── 4. main screen ───────────────────────────────────────────────────────────
for act in "${ACTIVITIES[@]}"; do
  rc=0
  OUT="$(device_start_activity "$act")" || rc=1
  if [ "$rc" -eq 0 ]; then
    sleep 3
    RESUMED="$(device_resumed_component)"
    log "resumed component after starting $act: $RESUMED"
    case "$RESUMED" in
      *"$PKG"*) : ;;
      *)
        rc=1
        printf '%s  our package is not in the foreground: %s\n' "$GATE_LOG_PREFIX" "$RESUMED" >&2
        ;;
    esac
  fi
  check "screen works after the upgrade: $act" "$rc"
done

# ── 5. process alive + no fatal evidence ────────────────────────────────────
PID="$(adb shell "pidof $PKG" | tr -d '\r')" || PID=""
PID="$(first_nonempty_line "$PID")"
if [ -n "$PID" ]; then
  check "the app process is alive after the upgrade (pid '$PID')" 0
else
  check "the app process is alive after the upgrade (pid 'none')" 1
fi

if [ -n "$LOGCAT" ]; then
  require_file "$LOGCAT" "logcat dump"
  if ! bash "$SCRIPT_DIR/check_logcat_fatal.sh" "$LOGCAT" --package "$PKG" --label "upgrade-test"; then
    FAILURES=$((FAILURES + 1))
    CHECKS=$((CHECKS + 1))
  else
    CHECKS=$((CHECKS + 1))
  fi
else
  die "--logcat is required: the upgrade gate must prove the logcat dump carries no FATAL EXCEPTION"
fi

# ── verdict ─────────────────────────────────────────────────────────────────
log "assertions run: $CHECKS, failures: $FAILURES"
if [ "$FAILURES" -ne 0 ]; then
  die "upgrade assertions FAILED ($FAILURES of $CHECKS) — see the evidence in $OUT_DIR"
fi
ok "upgrade state verified: version replaced, old files intact, legacy knowledge base migrated into Room, screen working, no crash"
