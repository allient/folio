#!/usr/bin/env bash
# Picks the device tests that matter for a change, so a small tweak does not wait for the whole suite.
#
#   scripts/affected-tests.sh [base-ref]      list the test classes to run (default base: origin/development)
#   scripts/affected-tests.sh --run [base]    build, lint, host tests, then those classes on $ANDROID_SERIAL (default emulator-5554)
#   scripts/affected-tests.sh --full          always the whole suite (before a release or a new full build)
#
# Rules: the whole suite runs when the change touches stored data, backup, the reader database, the build setup
# or more than FULL_AFTER files (default 25). Otherwise the classes that mention a changed file's name run,
# plus every changed test class. Look-only changes (strings, drawing, layout) run only those classes.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
MODE=list; BASE=origin/development; FULL=0
for arg in "$@"; do case "$arg" in
  --run) MODE=run ;; --full) FULL=1; MODE=run ;; *) BASE="$arg" ;;
esac; done
MOBILE=apps/mobile
TESTS=$MOBILE/androidApp/src/androidTest/kotlin/com/allient/folio
CHANGED=()
while IFS= read -r line; do [ -n "$line" ] && CHANGED+=("$line"); done < <({ git diff --name-only "$BASE"..."${TIP:-HEAD}" 2>/dev/null; git diff --name-only; git ls-files --others --exclude-standard; } | sort -u)
RISKY='NotebookStorage|NotebookFiles|NotebookViewModel|PageJson|LocalBackup|ReaderStore|ReaderExport|libs\.versions|build\.gradle|AndroidManifest|proguard|Migration|InkCanvasView|JetpackInkEngine'
reason=""
if [ "$FULL" = 1 ]; then reason="--full"
elif [ "${#CHANGED[@]}" -gt "${FULL_AFTER:-25}" ]; then reason="more than ${FULL_AFTER:-25} files changed"
elif printf '%s\n' "${CHANGED[@]}" | grep -Eq "$RISKY"; then reason="touches data, backup, input or build files"
fi
classes=(); smoke=0
if [ -z "$reason" ]; then
  for f in "${CHANGED[@]}"; do
    case "$f" in
      *.kt) name=$(basename "$f" .kt)
            for t in $TESTS/*Test.kt; do
              tc=$(basename "$t" .kt)
              if [ "$tc" = "$name" ] || grep -qw "$name" "$t"; then classes+=("com.allient.folio.$tc"); fi
            done ;;
    esac
  done
  # a changed test file always runs
  for f in "${CHANGED[@]}"; do case "$f" in "$TESTS"/*Test.kt) classes+=("com.allient.folio.$(basename "$f" .kt)") ;; esac; done
  if [ "${#classes[@]}" -eq 0 ]; then
    # Look-only changes (shared UI, strings, drawables) with no device test of their own: build, lint, host tests and a smoke test.
    if ! printf '%s\n' "${CHANGED[@]}" | grep -Ev "^$MOBILE/(shared/src/|androidApp/src/main/res/)|^docs/|\.md$|^scripts/|^justfile$" | grep -q .; then
      classes+=("com.allient.folio.PagesToolTest"); smoke=1
    else reason="no matching test class found"; fi
  fi
fi
if [ -n "$reason" ]; then echo "FULL SUITE ($reason)"; SEL=""; else
  SEL=$(printf '%s\n' "${classes[@]}" | sort -u | paste -sd, -); if [ "$smoke" = 1 ]; then echo "LOOK-ONLY: build, lint, host tests and smoke test $SEL"; else echo "FOCUSED: $SEL"; fi; fi
if [ "$MODE" = list ]; then exit 0; fi
cd $MOBILE
./gradlew :androidApp:assembleDebug :androidApp:lintDebug :shared:testAndroidHostTest -q
ARGS=(-PversionCode=99)
if [ -n "$SEL" ]; then ARGS+=("-Pandroid.testInstrumentationRunnerArguments.class=$SEL"); fi
# The gesture tests (scroll, pen, reader) are written for a tablet held in portrait and fail in landscape. Which rotation is
# portrait depends on the device: 0 when its screen is taller than wide (Knotes_Tablet), 1 when it is wider (Tab_API33).
SERIAL="${ANDROID_SERIAL:-emulator-5554}"
PORTRAIT=$(adb -s "$SERIAL" shell wm size | tr -d '\r' | awk -F'[: x]+' '/Physical/ { print ($3 > $4) ? 1 : 0 }')
adb -s "$SERIAL" shell "settings put system accelerometer_rotation 0; settings put system user_rotation ${PORTRAIT:-0}" >/dev/null 2>&1 || true
ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}" ./gradlew :androidApp:connectedDebugAndroidTest "${ARGS[@]}"
