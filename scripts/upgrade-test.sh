#!/usr/bin/env bash
# Checks that updating from released versions to the current checkout keeps the
# database: no crash on launch, the schema at the latest version, and every row kept.
#
# For each path it installs the first version on a wiped app, seeds 2 categories and
# 2 transactions straight into its database, then installs each later version over it
# (no uninstall), launching after every step.
#
# Usage:
#   scripts/upgrade-test.sh                    every v* tag (bar SKIPPED_TAGS) -> current
#   scripts/upgrade-test.sh v1.0.0 v2.1.0      just these tags -> current
#   scripts/upgrade-test.sh v1.0.0,v2.1.0      a chain: v1.0.0 -> v2.1.0 -> current
#   scripts/upgrade-test.sh --yes ...          don't ask before wiping the app
#
# Needs: one device or emulator on adb, and sqlite3 on this machine. Builds are debug
# builds (one shared debug key), cached in build/upgrade-test/apks/<tag>.apk.
# WIPES com.expenser.app's data on the device and leaves the current build installed, empty.
set -euo pipefail

# Left out of the default run; still tested when named on the command line.
# v2.0.0 crashes on launch when updating from v1.0.0 (Room identity check, fixed in
# v2.1.0), so a chain through it always shows that crash before current recovers.
SKIPPED_TAGS=(v2.0.0)

PKG=com.expenser.app
ROOT="$(git rev-parse --show-toplevel)"
WORK="$ROOT/build/upgrade-test"
APKS="$WORK/apks"
DB="$WORK/db"
SCHEMAS="$ROOT/app/schemas/com.expenser.app.data.db.ExpenserDatabase"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
export PATH="$PATH:$SDK/platform-tools"

ASSUME_YES=false
PATHS=()
for arg in "$@"; do
  case "$arg" in
    --yes|-y) ASSUME_YES=true ;;
    -h|--help) sed -n '2,17p' "$0"; echo "# Skipped by default: ${SKIPPED_TAGS[*]}"; exit 0 ;;
    *) PATHS+=("$arg") ;;
  esac
done
if [ ${#PATHS[@]} -eq 0 ]; then
  while IFS= read -r tag; do
    [[ " ${SKIPPED_TAGS[*]} " == *" $tag "* ]] || PATHS+=("$tag")
  done < <(git -C "$ROOT" tag -l 'v*' --sort=version:refname)
fi

command -v adb >/dev/null || { echo "adb not found (set ANDROID_HOME)"; exit 2; }
command -v sqlite3 >/dev/null || { echo "sqlite3 not found"; exit 2; }
[ "$(adb devices | grep -cw device)" -eq 1 ] || { echo "connect exactly one device or emulator"; exit 2; }
if ! $ASSUME_YES; then
  read -r -p "This wipes $PKG's data on $(adb get-serialno). Continue? [y/N] " answer
  [[ "$answer" =~ ^[Yy]$ ]] || exit 1
fi

EXPECTED_VERSION=$(ls "$SCHEMAS" | sed -n 's/^\([0-9]*\)\.json$/\1/p' | sort -n | tail -1)
mkdir -p "$APKS"

# Build the debug APK for a tag in a throwaway worktree, unless already cached.
build_tag() {
  local tag=$1 src="$WORK/src/$1"
  [ -f "$APKS/$tag.apk" ] && return
  echo "Building $tag..."
  git -C "$ROOT" worktree add -q --detach "$src" "$tag"
  [ -f "$ROOT/local.properties" ] && cp "$ROOT/local.properties" "$src/"
  (cd "$src" && ./gradlew -q :app:assembleDebug) && cp "$src/app/build/outputs/apk/debug/app-debug.apk" "$APKS/$tag.apk"
  git -C "$ROOT" worktree remove --force "$src"
}

pull_db() {
  rm -rf "$DB"; mkdir -p "$DB"
  for f in expenser.db expenser.db-wal expenser.db-shm; do
    adb exec-out run-as $PKG cat "databases/$f" > "$DB/$f" 2>/dev/null || true
    [ -s "$DB/$f" ] || rm -f "$DB/$f"
  done
}

# Launch, then print "alive" or the crash. Reads the crash buffer for this package
# only, so another app crashing on the device isn't counted.
launch() {
  adb logcat -c -b crash
  adb shell am start -W -n $PKG/.MainActivity >/dev/null
  sleep 4
  local crash
  crash=$(adb logcat -d -b crash | grep -A2 "Process: $PKG" | grep -E "Exception|Error" | head -1 || true)
  if [ -n "$crash" ]; then echo "crash: ${crash#*: }"
  elif [ -n "$(adb shell pidof $PKG)" ]; then echo "alive"
  else echo "not running"; fi
  adb shell am force-stop $PKG
}

# "version|categories|transactions|amount total" of the pulled database.
db_state() {
  sqlite3 "$DB/expenser.db" "SELECT (SELECT user_version FROM pragma_user_version) || '|' ||
    (SELECT count(*) FROM categories) || '|' || (SELECT count(*) FROM transactions) || '|' ||
    (SELECT total(amountMinor) FROM transactions);"
}

seed() {
  pull_db
  sqlite3 "$DB/expenser.db" "PRAGMA wal_checkpoint(TRUNCATE);" >/dev/null
  local user month
  user=$(sqlite3 "$DB/expenser.db" "SELECT id FROM users LIMIT 1")
  if [ -z "$user" ]; then
    user=upgrade-test-user
    sqlite3 "$DB/expenser.db" "INSERT INTO users(id, name, username, image) VALUES('$user', 'Me', 'local', NULL)"
  fi
  month=$(date +%Y-%m-01)
  sqlite3 "$DB/expenser.db" "
    INSERT INTO categories VALUES ('c1', 'Food', 'Expense', NULL, '$user'), ('c2', 'Salary', 'Income', NULL, '$user');
    INSERT INTO transactions VALUES
      ('t1', 'Lunch', 45000, 'c1', '$month', 'with team', 'Expense', '$user'),
      ('t2', 'Pay', 10000000, 'c2', '$month', NULL, 'Income', '$user');
    PRAGMA journal_mode = DELETE;" >/dev/null
  adb push "$DB/expenser.db" /data/local/tmp/upgrade-test.db >/dev/null 2>&1
  adb shell chmod 644 /data/local/tmp/upgrade-test.db
  adb shell "run-as $PKG sh -c 'rm -f databases/expenser.db-wal databases/expenser.db-shm; cp /data/local/tmp/upgrade-test.db databases/expenser.db'"
  adb shell rm /data/local/tmp/upgrade-test.db
}

SEEDED_ROWS="2|2|10045000.0"
FAILED=0

run_path() {
  local -a steps
  IFS=',' read -r -a steps <<< "$1"
  steps+=(current)
  printf '\n== %s\n' "$(printf '%s -> ' "${steps[@]}" | sed 's/ -> $//')"
  adb uninstall $PKG >/dev/null 2>&1 || true
  adb install "$APKS/${steps[0]}.apk" >/dev/null
  launch >/dev/null
  seed
  echo "  ${steps[0]} seeded: $(launch)"

  local step result state ok=true
  for step in "${steps[@]:1}"; do
    adb install -r "$APKS/$step.apk" >/dev/null
    result=$(launch)
    pull_db
    state=$(db_state)
    echo "  -> $step: $result, db version|categories|transactions|total = $state"
  done
  # Intermediate steps may crash (v2.0.0 does after v1.0.0); only the final one counts.
  [ "$result" = "alive" ] || ok=false
  [ "$state" = "$EXPECTED_VERSION|$SEEDED_ROWS" ] || ok=false
  if $ok; then echo "  PASS"; else echo "  FAIL (expected alive and $EXPECTED_VERSION|$SEEDED_ROWS)"; FAILED=$((FAILED + 1)); fi
}

for p in "${PATHS[@]}"; do
  IFS=',' read -r -a tags <<< "$p"
  for tag in "${tags[@]}"; do build_tag "$tag"; done
done
echo "Building the current checkout..."
(cd "$ROOT" && ./gradlew -q :app:assembleDebug)
cp "$ROOT/app/build/outputs/apk/debug/app-debug.apk" "$APKS/current.apk"

for p in "${PATHS[@]}"; do run_path "$p"; done

# Leave the current build installed, without the seeded data.
adb shell pm clear $PKG >/dev/null
echo
if [ $FAILED -eq 0 ]; then echo "All ${#PATHS[@]} upgrade paths passed."; else echo "$FAILED of ${#PATHS[@]} upgrade paths FAILED."; exit 1; fi
