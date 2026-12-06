#!/usr/bin/env bash
#
# scripts/run_ui_tests.sh
#
# Runs instrumentation tests on an online adb device. A passing run requires
# both a successful Gradle attempt and non-empty XML and HTML test reports.
# This gate requires sources under app/src/androidTest, which v1.5 lacks.
#
# Usage:
#   bash scripts/run_ui_tests.sh [--attempts N] [--task connectedDebugAndroidTest]
#        [--artifacts-dir DIR] [--min-tests N|auto] [-- <extra gradle args>]
#
# Exit codes: the last Gradle attempt's exit code, 1 for missing prerequisites
# or failed evidence checks, or 2 for invalid usage.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/gate_lib.sh
. "$SCRIPT_DIR/lib/gate_lib.sh"
ATTEMPTS=2
TASK="connectedDebugAndroidTest"
ARTIFACTS="build/gate-artifacts/ui-test"
MIN_TESTS="auto"
GRADLE_ARGS=()
PASSED_THROUGH=0

while [ $# -gt 0 ]; do
  if [ "$PASSED_THROUGH" -eq 1 ]; then
    GRADLE_ARGS+=("$1")
    shift
    continue
  fi
  case "$1" in
    --attempts) ATTEMPTS="$2"; shift 2 ;;
    --task) TASK="$2"; shift 2 ;;
    --artifacts-dir) ARTIFACTS="$2"; shift 2 ;;
    --min-tests) MIN_TESTS="$2"; shift 2 ;;
    --) PASSED_THROUGH=1; shift ;;
    -h | --help) die_usage "see header of $0" ;;
    *) die_usage "unknown option: $1 (use -- to pass extra gradle args)" ;;
  esac
done

case "$ATTEMPTS" in
  '' | *[!0-9]*) die_usage "--attempts must be a positive integer" ;;
esac
[ "$ATTEMPTS" -ge 1 ] || die_usage "--attempts must be >= 1"

cd "$(repo_root)"
mkdir -p "$ARTIFACTS"
VISUAL_STATEMENT="$ARTIFACTS/visual-evidence.md"
{
  printf '# 视觉证据口径\n\n'
  printf 'v1.5 的入口 `MainActivity` 设置 `FLAG_SECURE`，以防聊天和画像内容通过系统截图泄露。\n'
  printf '本门禁核验 instrumentation 的 XML 和 HTML 报告，设备侧视觉效果待真机验证。\n'
} >"$VISUAL_STATEMENT"

TEST_SOURCE_DIR="app/src/androidTest"
[ -d "$TEST_SOURCE_DIR" ] || die "missing $TEST_SOURCE_DIR: no instrumentation sources; device UI coverage remains unverified"

if [ "$MIN_TESTS" = "auto" ]; then
  # A source-derived floor catches a suite that silently stops running.
  SRC_TESTS="$(count_annotations "$TEST_SOURCE_DIR" '^\s*@Test')"
  IGNORED="$(count_annotations "$TEST_SOURCE_DIR" '^\s*@Ignore')"
  [ "$SRC_TESTS" -gt 0 ] || die "no @Test annotations found under $TEST_SOURCE_DIR"
  MIN_TESTS=$((SRC_TESTS - IGNORED))
  [ "$MIN_TESTS" -ge 1 ] || MIN_TESTS=1
  log "expected instrumentation tests derived from sources: $SRC_TESTS declared - $IGNORED @Ignore = $MIN_TESTS"
fi

[ -x "./gradlew" ] || die "gradlew is not executable — run: chmod +x gradlew"
if ! command -v adb >/dev/null 2>&1; then
  export PATH="$(sdk_root)/platform-tools:$PATH"
fi
require_cmd adb
require_device

XML_DIR="app/build/outputs/androidTest-results/connected"
HTML_DIR="app/build/reports/androidTests/connected"

log "UI test task: :app:$TASK (attempts=$ATTEMPTS, min-tests=$MIN_TESTS)"

rc=0
attempt=1
while [ "$attempt" -le "$ATTEMPTS" ]; do
  log "attempt $attempt/$ATTEMPTS: ./gradlew :app:$TASK ${GRADLE_ARGS[*]+${GRADLE_ARGS[*]}}"
  rc=0
  set +e
  # tee keeps the console output the same as before the extraction while the
  # pipeline exit status (pipefail) remains Gradle's own.
  ./gradlew ":app:$TASK" --no-daemon ${GRADLE_ARGS[@]+"${GRADLE_ARGS[@]}"} 2>&1 |
    tee "$ARTIFACTS/gradle-attempt-$attempt.log"
  rc=${PIPESTATUS[0]}
  set -e
  if [ "$rc" -eq 0 ]; then
    log "attempt $attempt succeeded"
    break
  fi
  log "attempt $attempt FAILED with exit code $rc"
  if [ "$attempt" -lt "$ATTEMPTS" ]; then
    # Give the emulator a moment to settle, then retry. The failure itself is
    # never forgiven here — only the final attempt decides the exit code.
    adb logcat -d -v time >"$ARTIFACTS/logcat-attempt-$attempt.txt" ||
      log "could not capture logcat for attempt $attempt (the retry will still run)"
    log "retrying :app:$TASK"
    sleep 10
    if ! adb wait-for-device; then
      log "the device never came back — reporting the original failure"
      break
    fi
  fi
  attempt=$((attempt + 1))
done

# ── evidence capture (required, not optional) ────────────────────────────────
if ! adb logcat -d -v time >"$ARTIFACTS/logcat-final.txt"; then
  die "could not capture the final logcat dump into $ARTIFACTS/logcat-final.txt"
fi
[ -s "$ARTIFACTS/logcat-final.txt" ] || die "the captured logcat dump is empty: $ARTIFACTS/logcat-final.txt"

evidence_rc=0
bash "$SCRIPT_DIR/assert_artifacts.sh" \
  --label "ui-test" \
  --xml-dir "$XML_DIR" \
  --html-dir "$HTML_DIR" \
  --min-tests "$MIN_TESTS" || evidence_rc=$?

if [ "$rc" -ne 0 ]; then
  log "Gradle reported failure (exit $rc); evidence gate reported $evidence_rc"
  exit "$rc"
fi
if [ "$evidence_rc" -ne 0 ]; then
  die "Gradle exited 0 but the instrumentation evidence gate failed"
fi

ok "UI tests green with real evidence (exit code 0)"
