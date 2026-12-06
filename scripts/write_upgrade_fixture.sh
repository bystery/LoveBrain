#!/usr/bin/env bash
#
# scripts/write_upgrade_fixture.sh
#
# Writes the REAL upgrade fixture into the installed OLD published app
# (the published v1.4.x APK, which shares the current signing pin).
#
# It writes genuine user-visible knowledge-base content into the installed old
# app's private data directory and then reads it back off the device to prove
# the write happened.
#
# What it produces:
#   * markdown content appended to the legacy KB files the v1.5
#     LegacyV142Migrator actually reads (memory/raw_chat.md, moment/recent.md,
#     understand/me.md, understand/warmth.md), so every fixture line has to
#     come back as a row of the v1.5 Room database after the upgrade
#   * a standalone memory/upgrade_fixture.txt marker file
#   * fixtures/upgrade-fixture-manifest.txt — path|sentinel|description,
#     consumed by scripts/assert_upgrade_state.sh after the over-install
#   * fixtures/pre-upgrade-tree.txt — the on-device data listing before upgrade
#
# Usage:
#   bash scripts/write_upgrade_fixture.sh [--package com.lovebrain.app]
#        [--out-dir fixtures] [--sentinel TEXT] [--kb-name default]
#
# Exit codes: 0 fixture written and verified, 1 failure, 2 usage/tooling.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib/gate_lib.sh
. "$SCRIPT_DIR/lib/gate_lib.sh"
# shellcheck source=lib/device_lib.sh
. "$SCRIPT_DIR/lib/device_lib.sh"

OUT_DIR="fixtures"
SENTINEL="LOVEBRAIN-UPGRADE-FIXTURE-2026-09-23"
KB_NAME=""

while [ $# -gt 0 ]; do
  case "$1" in
    --package) PKG="$2"; shift 2 ;;
    --out-dir) OUT_DIR="$2"; shift 2 ;;
    --sentinel) SENTINEL="$2"; shift 2 ;;
    --kb-name) KB_NAME="$2"; shift 2 ;;
    -h | --help) die_usage "see header of $0" ;;
    *) die_usage "unknown option: $1" ;;
  esac
done

case "$SENTINEL" in
  *\"* | *\'* | *" "*) die "the sentinel must not contain quotes or spaces: $SENTINEL" ;;
esac

DATA_ROOT="/data/data/$PKG"
mkdir -p "$OUT_DIR"
MANIFEST="$OUT_DIR/upgrade-fixture-manifest.txt"
TREE="$OUT_DIR/pre-upgrade-tree.txt"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

init_device_mode

# ── the old app must actually have created its data directory ────────────────
if [ "$(device_yes_no "test -d files/knowledge && echo ok")" != "YES" ]; then
  die "files/knowledge does not exist inside $DATA_ROOT — the old app never completed a first run, so there is no old data to upgrade. Start it and wait for it to initialise."
fi

# ── pick (or create) the knowledge base to seed ──────────────────────────────
KB_LIST="$(dev_capture "ls -1 files/knowledge")"
if [ -z "$KB_LIST" ]; then
  die "the old app's files/knowledge directory is empty — first-run seeding did not happen"
fi
if [ -n "$KB_NAME" ]; then
  printf '%s\n' "$KB_LIST" | grep -qxF "$KB_NAME" ||
    die "knowledge base '$KB_NAME' not present in the old app data (found: $(printf '%s' "$KB_LIST" | tr '\n' ' '))"
else
  KB_NAME="$(first_nonempty_line "$KB_LIST")"
  [ -n "$KB_NAME" ] || die "could not determine a knowledge base name from the old app data"
fi
KB_DIR="files/knowledge/$KB_NAME"
log "seeding knowledge base '$KB_NAME' with upgrade fixture data"

# LegacyV142Migrator reads kb.json first and requires its "name" to equal the
# directory name, so a readable kb.json is part of the fixture contract. It
# also reads understand/her.md (or you.md), understand/me.md and
# understand/warmth.md unconditionally — a missing one fails that directory's
# migration, so the fixture makes sure each of them exists.
PRE_SCHEMA="$(dev_capture "cat $KB_DIR/.schema_version")"
PRE_SCHEMA="$(printf '%s' "$PRE_SCHEMA" | tr -d ' \r\n')"
if [ -z "$PRE_SCHEMA" ]; then
  PRE_SCHEMA="absent"
fi
log "pre-upgrade .schema_version of the legacy knowledge base: $PRE_SCHEMA"
if [ "$(device_yes_no "test -s $KB_DIR/kb.json && echo ok")" != "YES" ]; then
  die "$KB_DIR/kb.json is missing or empty in the old app data — LegacyV142Migrator reads it first, so this knowledge base could never be migrated"
fi

# ── snapshot the data tree before upgrading ─────────────────────────────────
dev_capture "find files -type f | sort" >"$TREE"
[ -s "$TREE" ] || die "could not list the old app's files/ tree — no fixture evidence to keep"
log "pre-upgrade tree: $(wc -l <"$TREE" | tr -d ' ') file(s) -> $TREE"

: >"$MANIFEST"

write_fixture_file() {
  # write_fixture_file <rel-path> <generated-local-file> <description>
  local rel="$1" local_file="$2" desc="$3"
  assert_safe_path "$rel"
  # NOTE: no quotes around $rel inside the device command — dev_capture wraps the
  # whole command in single quotes for `run-as … sh -c`, so an inner quote would
  # break the command apart (that is what silently zeroed the pre-upgrade content).
  if [ "$(device_yes_no "test -f $rel && echo ok")" = "YES" ]; then
    if ! dev_capture "cat $rel" >"$WORK/existing.txt"; then
      die "could not read the existing $DATA_ROOT/$rel — appending to it would destroy old user data"
    fi
  else
    : >"$WORK/existing.txt"
  fi
  # Old content first, fixture second: the fixture must never replace the old data.
  cat "$WORK/existing.txt" "$local_file" >"$WORK/combined.txt"
  [ "$(wc -c <"$WORK/combined.txt" | tr -d ' ')" -ge "$(wc -c <"$WORK/existing.txt" | tr -d ' ')" ] ||
    die "the fixture append produced a smaller file than the pre-existing $rel — old data would be lost"
  device_push_mode "$WORK/combined.txt" "$rel"
  # Prove it landed: read it back from the device, not from the local copy.
  if [ "$(device_yes_no "grep -q $SENTINEL $rel && echo ok")" != "YES" ]; then
    die "fixture write could not be verified on the device: $SENTINEL is not present in $rel"
  fi
  # …and that the pre-existing content is still there, not just the new lines.
  if [ -s "$WORK/existing.txt" ]; then
    local keep
    keep="$(dev_capture "wc -c < $rel")"
    keep="$(printf '%s' "$keep" | tr -d ' \r\n')"
    case "$keep" in
      '' | *[!0-9]*) die "could not read back the size of $rel on the device" ;;
    esac
    [ "$keep" -ge "$(wc -c <"$WORK/existing.txt" | tr -d ' ')" ] ||
      die "$rel shrank on the device ($keep < pre-existing $(wc -c <"$WORK/existing.txt" | tr -d ' ') bytes) — the old user data was overwritten, not preserved"
  fi
  printf '%s|%s|%s\n' "$rel" "$SENTINEL" "$desc" >>"$MANIFEST"
  ok "fixture written and read back: $rel ($desc)"
}

# CHAT_MARKER ends up INSIDE the migrated chat_messages.text rows (the sentinel
# only lives in the markdown headings, which the migrator drops), so it is what
# assert_upgrade_state.sh looks for when it proves the old chat is readable by
# the v1.5 app.
CHAT_MARKER="fixture-marker"

cat >"$WORK/chat.md" <<EOF

## $SENTINEL (written by the pre-upgrade fixture, must survive the over-install)
- [2026-09-23 21:00] 她:  ${CHAT_MARKER}-A1 我们上次说到哪儿了
- [2026-09-23 21:01] 我:  ${CHAT_MARKER}-B2 在整理知识库里的旧对话
EOF

cat >"$WORK/recent.md" <<EOF

## $SENTINEL (recent moments, written by the pre-upgrade fixture)
- [2026-09-23 21:05] 她:  ${CHAT_MARKER}-E5 这家店的拿铁还不错
EOF

cat >"$WORK/her.md" <<EOF

## 对方画像（$SENTINEL）
- 称呼：小鹿
- 城市：杭州
EOF

cat >"$WORK/me.md" <<EOF

- 说话风格：直接、爱用反问（${CHAT_MARKER}-C3 $SENTINEL）
EOF

cat >"$WORK/warmth.md" <<EOF

## 关系状态（$SENTINEL）
- 阶段标签：暧昧期
## 关键事件
1. 2026-09-23 一起逛了书店 / ${CHAT_MARKER}-D4 第一次线下见面
EOF

cat >"$WORK/fixture.txt" <<EOF
sentinel=$SENTINEL
chat_marker=$CHAT_MARKER
written_by=scripts/write_upgrade_fixture.sh
package=$PKG
knowledge_base=$KB_NAME
pre_schema_version=$PRE_SCHEMA
EOF

write_fixture_file "$KB_DIR/memory/raw_chat.md" "$WORK/chat.md" "old chat archive"
write_fixture_file "$KB_DIR/moment/recent.md" "$WORK/recent.md" "recent moments chat archive"
write_fixture_file "$KB_DIR/understand/her.md" "$WORK/her.md" "profile of the partner"
write_fixture_file "$KB_DIR/understand/me.md" "$WORK/me.md" "profile of the user"
write_fixture_file "$KB_DIR/understand/warmth.md" "$WORK/warmth.md" "relationship state and key events"
write_fixture_file "$KB_DIR/memory/upgrade_fixture.txt" "$WORK/fixture.txt" "standalone fixture marker"

printf 'pre_schema_version|%s|\n' "$PRE_SCHEMA" >>"$MANIFEST"
printf 'kb_name|%s|\n' "$KB_NAME" >>"$MANIFEST"
printf 'chat_marker|%s|\n' "$CHAT_MARKER" >>"$MANIFEST"

FIXTURE_COUNT="$(awk -F'|' '$1 ~ /^files\// { n++ } END { print n + 0 }' "$MANIFEST")"
[ "$FIXTURE_COUNT" -ge 6 ] || die "the fixture manifest has fewer than 6 seeded files ($FIXTURE_COUNT): $MANIFEST"

dev_capture "find files -type f | sort" >"$OUT_DIR/post-fixture-tree.txt"
log "fixture manifest: $MANIFEST"
ok "upgrade fixture written to the old app data and verified on-device"
