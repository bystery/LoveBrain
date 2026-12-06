#!/usr/bin/env bash
#
# scripts/run_upgrade_test.sh
#
# The published-fixture -> candidate over-install gate (the fixture is the
# published v1.4.x APK and shares the CURRENT pin, so the pair is REAL), driven
# from one repo-local script so the workflow YAML contains no inline shell.
#
# What it does, in order, failing hard at any step:
#   1. verifies BOTH APKs' metadata and signing certificates (candidate must be
#      the final signed/R8 release build signed with the current pinned key;
#      the old fixture must share the CURRENT pin — a historical-pin (v1.3.x)
#      fixture exits 3 with the migration warning before any device work)
#   2. installs the published v1.4.0 APK for real (no `|| true`)
#   3. starts it and waits for it to be in the foreground
#   4. writes real fixture data through scripts/write_upgrade_fixture.sh
#   5. clears logcat, then upgrade-installs the candidate with -r (data kept)
#   6. asserts the legacy knowledge base was migrated into the v1.5 Room
#      database, the screens work, and logcat carries no FATAL EXCEPTION
#
# The post-upgrade assertions live in scripts/assert_upgrade_state.sh; the
# activity list below is the v1.5 entry points (the old single-Activity app
# and its SetupActivity / KnowledgeBaseActivity are gone).
# Usage:
#   bash scripts/run_upgrade_test.sh --old-apk fixtures/app-release.apk \
#        --candidate-apk app/build/outputs/apk/release/app-release.apk \
#        [--package com.lovebrain.app] [--out-dir fixtures]
#
# Exit codes: 0 verified upgrade, 1 any failure, 2 usage/tooling,
#             3 cross-key pair — the over-install is physically impossible
#             (old fixture carries the historical v1.3.x certificate, the
#             candidate the current pin; see scripts/signing-baseline.txt).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/gate_lib.sh
. "$SCRIPT_DIR/lib/gate_lib.sh"
# shellcheck source=lib/device_lib.sh
. "$SCRIPT_DIR/lib/device_lib.sh"

OLD_APK=""
CANDIDATE_APK=""
OUT_DIR="fixtures"

while [ $# -gt 0 ]; do
  case "$1" in
    --package) PKG="$2"; shift 2 ;;
    --old-apk) OLD_APK="$2"; shift 2 ;;
    --candidate-apk) CANDIDATE_APK="$2"; shift 2 ;;
    --out-dir) OUT_DIR="$2"; shift 2 ;;
    -h | --help) die_usage "see header of $0" ;;
    *) die_usage "unknown option: $1" ;;
  esac
done

DATA_ROOT="/data/data/$PKG"
[ -n "$OLD_APK" ] || die_usage "--old-apk is required"
[ -n "$CANDIDATE_APK" ] || die_usage "--candidate-apk is required"
require_file "$OLD_APK" "old (published fixture) APK"
# An upgrade gate that installs a file that is not there proves nothing, so the
# failure message has to say what the release build actually produced.
if [ ! -f "$CANDIDATE_APK" ]; then
  printf '%s  FAIL candidate APK does not exist: %s\n' "$GATE_LOG_PREFIX" "$CANDIDATE_APK" >&2
  printf '%s       what ./gradlew :app:assembleRelease actually produced:\n' "$GATE_LOG_PREFIX" >&2
  ls -1 app/build/outputs/apk/release/ >&2 || printf '%s         (no release output directory at all)\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       A release build WITHOUT a keystore produces app-release-unsigned.apk;\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       the upgrade gate must run against the signed candidate, so export the\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       release keystore (scripts/prepare_release_keystore.sh) and rebuild.\n' "$GATE_LOG_PREFIX" >&2
  exit 1
fi
MAPPING="${LOVEBRAIN_R8_MAPPING:-app/build/outputs/mapping/release/mapping.txt}"
mkdir -p "$OUT_DIR"
BASELINE="$SCRIPT_DIR/signing-baseline.txt"

# The v1.5 Room database the legacy knowledge base is migrated into. The name
# is owned by LoveBrainDatabase; read it from the source so a rename fails here
# instead of silently asserting against a file that no longer exists.
DB_SRC="$SCRIPT_DIR/../app/src/main/java/com/lovebrain/app/data/db/LoveBrainDatabase.kt"
DB_NAME="$(grep -m1 'const val DB_NAME' "$DB_SRC" | sed 's/.*= *//; s/[";]//g')"
[ -n "$DB_NAME" ] || die "cannot read LoveBrainDatabase.DB_NAME from $DB_SRC — the migration assertion would target a guessed file"
log "v1.5 Room database: $DB_NAME (from LoveBrainDatabase.kt)"

require_cmd adb
export PATH="$(sdk_root)/platform-tools:$PATH"
require_device

# ── 1. both artifacts are what they claim to be ─────────────────────────────
bash "$SCRIPT_DIR/check_apk_metadata.sh" "$OLD_APK" \
  --expected-package "$PKG" --properties "$OUT_DIR/old-apk-metadata.txt" \
  --report "$OUT_DIR/old-apk-metadata.md"
# The audited job used an assembleDebug APK as the candidate. Prove this one is a
# non-debug R8 release build before installing it.
bash "$SCRIPT_DIR/check_apk_metadata.sh" "$CANDIDATE_APK" \
  --expected-package "$PKG" --expect-release --r8-mapping "$MAPPING" \
  --properties "$OUT_DIR/candidate-metadata.txt" \
  --report "$OUT_DIR/candidate-metadata.md"

OLD_NAME="$(sed -n 's/^version_name=//p' "$OUT_DIR/old-apk-metadata.txt")"
OLD_CODE="$(sed -n 's/^version_code=//p' "$OUT_DIR/old-apk-metadata.txt")"
CAND_NAME="$(sed -n 's/^version_name=//p' "$OUT_DIR/candidate-metadata.txt")"
CAND_CODE="$(sed -n 's/^version_code=//p' "$OUT_DIR/candidate-metadata.txt")"
CAND_SHA="$(sed -n 's/^sha256=//p' "$OUT_DIR/candidate-metadata.txt")"

[ -n "$OLD_CODE" ] && [ -n "$CAND_CODE" ] || die "could not read versionCode from the generated metadata files"
if [ "$CAND_CODE" -le "$OLD_CODE" ]; then
  die "candidate versionCode ($CAND_CODE) is not greater than the installed $OLD_NAME versionCode ($OLD_CODE) — Android would reject this as an upgrade and the test would prove nothing"
fi
if [ "$OLD_NAME" = "$CAND_NAME" ]; then
  die "candidate versionName equals the published old version ($OLD_NAME) — this is not an upgrade pair"
fi
log "upgrade pair: $OLD_NAME($OLD_CODE) -> $CAND_NAME($CAND_CODE)"

# The candidate must be the signed release build matching the CURRENT pin.
# The upgrade fixture is a published v1.4.x build, which carries that SAME
# current pin — so old fixture and candidate share one key, and the
# over-install is a meaningful test.
# A fixture carrying the HISTORICAL (v1.3.x) certificate stays a loud, dedicated
# exit 3 with the migration warning: Android refuses that over-install
# (INSTALL_FAILED_UPDATE_INCOMPATIBLE) no matter what this script does, and the
# only path from v1.3.x installs is uninstall + fresh install, which takes the
# in-app data with it. That warning is user-facing policy, kept on purpose.
bash "$SCRIPT_DIR/verify_signing_continuity.sh" "$CANDIDATE_APK" --baseline "$BASELINE" \
  --properties "$OUT_DIR/candidate-signing.txt" --report "$OUT_DIR/candidate-signing.md"

CUR_FP="$(baseline_value cert_sha256 "$BASELINE" | tr 'A-Z' 'a-f')"
HIST_FP="$(baseline_value historical_cert_sha256_v131 "$BASELINE" | tr 'A-Z' 'a-f')"
[ -n "$CUR_FP" ] || die "baseline has no cert_sha256 — cannot vouch for the candidate"
[ -n "$HIST_FP" ] || die "baseline has no historical_cert_sha256_v131 — cannot vouch for the old fixture"

APKSIGNER="$(find_build_tool apksigner)"
OLD_VERIFY_OUT="$("$APKSIGNER" verify --print-certs "$(to_native_path "$OLD_APK")" 2>&1)" || {
  printf '%s\n' "$OLD_VERIFY_OUT" >&2
  die "old fixture APK failed signature verification — it is not a real release artifact"
}
OLD_LINE="$(first_match "[Cc]ertificate SHA-256 (digest|fingerprint):[[:space:]]*[0-9A-Fa-f:]+" "$OLD_VERIFY_OUT")"
[ -n "$OLD_LINE" ] || die "could not read the old fixture's certificate SHA-256 from apksigner output"
OLD_FP="$(normalize_fingerprint "$(printf '%s\n' "$OLD_LINE" | sed -E 's/.*(digest|fingerprint):[[:space:]]*//')")"
log "old fixture signer : $OLD_FP"
if [ "$OLD_FP" = "$HIST_FP" ] && [ "$OLD_FP" != "$CUR_FP" ]; then
  printf '%s  SKIP-IMPOSSIBLE 跨钥匙覆盖安装物理不存在（exit 3，v1.3.x 迁移警示，故意保留）\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       old fixture %s carries the HISTORICAL v1.3.x certificate,\n' "$GATE_LOG_PREFIX" "$OLD_APK" >&2
  printf '%s       candidate is signed with the current pin. Android rejects the\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       over-install (INSTALL_FAILED_UPDATE_INCOMPATIBLE): the only path\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       is uninstall + fresh install, which takes the in-app data with it.\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       This gate covers same-key upgrades (fixture: published v1.4.0); a\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       v1.3.x cross-key migration needs a different test (fresh install\n' "$GATE_LOG_PREFIX" >&2
  printf '%s       + re-import), to be registered separately.\n' "$GATE_LOG_PREFIX" >&2
  exit 3
fi
[ "$OLD_FP" = "$CUR_FP" ] ||
  die "old APK signer $OLD_FP is not the current release pin — the fixture is unvouched (the upgrade fixture is a published v1.4.x build, same key as the candidate)"
ok "old fixture and candidate share one release key — over-install is a meaningful test"

# ── 2. install the old version for real ─────────────────────────────────────
# The audited workflow did `adb install … || true`. Here: a leftover install must
# actually go away (otherwise "upgrade" would be tested against an unknown state),
# and the old APK must come back with the published version we expect.
if [ "$(adb shell "pm list packages $PKG" | tr -d '\r' | grep -c "^package:$PKG\$")" != "0" ]; then
  log "a previous $PKG install exists — removing it so the test starts from the published old version"
  if ! adb uninstall "$PKG"; then
    die "adb uninstall $PKG failed — the old version could not be installed from a clean state, so any 'upgrade' result would be meaningless"
  fi
fi
device_install "$OLD_APK"
[ "$(adb shell "pm list packages $PKG" | tr -d '\r' | grep -c "^package:$PKG\$")" = "1" ] ||
  die "$PKG is not installed after installing $OLD_APK"

# ── 3. first launch of the old version ──────────────────────────────────────
adb logcat -c || die "could not clear logcat before the first launch"
device_start_activity "$PKG/.ui.SetupActivity" >/dev/null
sleep 8
if ! adb shell "pidof $PKG" | tr -d '\r' | grep -q '[0-9]'; then
  die "$PKG died during its first launch — the old version cannot even be started on this image"
fi
adb shell "appops set --uid $PKG SYSTEM_ALERT_WINDOW allow" >/dev/null 2>&1 ||
  log "SYSTEM_ALERT_WINDOW appop could not be set; the overlay permission prompt may block UI (recorded, not asserted)"
adb shell "pm grant $PKG android.permission.POST_NOTIFICATIONS" >/dev/null 2>&1 ||
  log "POST_NOTIFICATIONS grant skipped (not grantable on this API level)"
RESUMED="$(device_resumed_component)"
log "old version foreground component: $RESUMED"
case "$RESUMED" in
  *"$PKG"*) ok "old version is in the foreground" ;;
  *)
    printf '%s  expected our package in the foreground, got: %s\n' "$GATE_LOG_PREFIX" "$RESUMED" >&2
    die "the old version did not stay in the foreground on first launch"
    ;;
esac

# ── 4. write the upgrade fixture ────────────────────────────────────────────
bash "$SCRIPT_DIR/write_upgrade_fixture.sh" --package "$PKG" --out-dir "$OUT_DIR"

# ── 5. over-install the candidate ──────────────────────────────────────────
adb logcat -c || die "could not clear logcat before the upgrade install"
device_upgrade_install "$CANDIDATE_APK"

# ── 6. assertions + crash scan ──────────────────────────────────────────────
# The legacy -> Room migration runs on a background coroutine after the app
# starts, so the candidate has to be launched before anything can assert on it.
# assert_upgrade_state.sh waits for the migration to land instead of sleeping.
adb logcat -c || die "could not clear logcat before the first candidate launch"
device_start_activity "$PKG/.ui.MainActivity" >/dev/null
LOGCAT="$OUT_DIR/logcat-upgrade.txt"
sleep 5
if ! adb logcat -d -v time >"$LOGCAT"; then
  die "adb logcat -d failed — the crash scan cannot run without the dump"
fi
[ -s "$LOGCAT" ] || die "the logcat dump is empty: $LOGCAT — nothing was observed"
log "logcat captured: $LOGCAT ($(wc -l <"$LOGCAT" | tr -d ' ') lines)"

bash "$SCRIPT_DIR/assert_upgrade_state.sh" \
  --package "$PKG" \
  --manifest "$OUT_DIR/upgrade-fixture-manifest.txt" \
  --expected-version-name "$CAND_NAME" \
  --expected-version-code "$CAND_CODE" \
  --database "$DB_NAME" \
  --logcat "$LOGCAT" \
  --out-dir "$OUT_DIR" \
  --activity "$PKG/.ui.MainActivity"

CAND_DEBUGGABLE="$(sed -n 's/^debuggable=//p' "$OUT_DIR/candidate-metadata.txt")"
{
  printf '# Upgrade test evidence\n\n'
  printf '| item | value |\n|---|---|\n'
  printf '| old (installed first) | `%s` versionCode %s |\n' "$OLD_NAME" "$OLD_CODE"
  printf '| candidate (over-installed) | `%s` versionCode %s |\n' "$CAND_NAME" "$CAND_CODE"
  printf '| candidate SHA-256 | `%s` |\n' "$CAND_SHA"
  printf '| candidate build kind | android:debuggable=%s (release must be absent/false), R8 mapping `%s` |\n' "${CAND_DEBUGGABLE:-unknown}" "$MAPPING"
  printf '| post-upgrade data | legacy knowledge base migrated into Room database `%s` |\n' "$DB_NAME"
  printf '| package | `%s` |\n' "$PKG"
  printf '\nThe candidate is the final signed/R8 release APK, over-installed on top of the\n'
  printf 'published old version with `-r` so /data survived. The assertions in\n'
  printf 'scripts/assert_upgrade_state.sh prove the legacy knowledge base was migrated\n'
  printf 'into the v1.5 Room database, the migrated rows are readable, the screen comes\n'
  printf 'up, and logcat carries no FATAL EXCEPTION.\n'
} >"$OUT_DIR/upgrade-evidence.md"

ok "upgrade test complete: $OLD_NAME -> $CAND_NAME verified (evidence in $OUT_DIR)"
