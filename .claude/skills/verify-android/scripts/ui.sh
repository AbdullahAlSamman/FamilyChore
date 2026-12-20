#!/bin/bash
# adb UI helper for FamilyChore emulator passes. Usage: ui.sh help
set -u
APP=org.aals.family.chore
OUT="${QA_OUT:-${TMPDIR:-/tmp}/familychore-qa}"
mkdir -p "$OUT/shots"
XML="$OUT/ui.xml"

dump_xml() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$XML"
}

# Prints nodes with text, content-desc or clickable: 'text' 'desc' [click] bounds
list_nodes() {
  python3 -I - "$XML" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read()
for m in re.finditer(r'<node [^>]*>', x):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n).group(1)
    d = re.search(r'content-desc="([^"]*)"', n).group(1)
    c = re.search(r'clickable="(\w+)"', n).group(1) == "true"
    b = re.search(r'bounds="([^"]*)"', n).group(1)
    if t or d or c:
        print(repr(t), repr(d), "click" if c else "", b)
PY
}

# Centre of the Nth node whose text or content-desc matches. Exact matches win over substring matches,
# so "Family" finds the tab label, not "Family Overview".
find_xy() {
  python3 -I - "$XML" "$1" "$2" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read(); q = sys.argv[2]; idx = int(sys.argv[3])
exact, partial = [], []
for m in re.finditer(r'<node [^>]*>', x):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n).group(1); d = re.search(r'content-desc="([^"]*)"', n).group(1)
    a = list(map(int, re.findall(r'\d+', re.search(r'bounds="([^"]*)"', n).group(1))))
    xy = ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)
    if q in (t, d): exact.append(xy)
    elif q in t or q in d: partial.append(xy)
hits = exact + partial
if len(hits) > idx: print(*hits[idx])
PY
}

case "${1:-help}" in
  dump)
    dump_xml; list_nodes ;;
  tap)
    [ $# -ge 2 ] || { echo "usage: ui.sh tap \"<text>\" [index]"; exit 2; }
    dump_xml; xy=$(find_xy "$2" "${3:-0}")
    [ -n "$xy" ] || { echo "NOT FOUND: $2"; exit 1; }
    adb shell input tap $xy; echo "tapped '$2' at $xy" ;;
  tapxy)
    adb shell input tap "$2" "$3"; echo "tapped $2,$3" ;;
  type)
    # Types into the focused field, hides the keyboard, then prints the field values to check for autocorrect.
    adb shell input text "$(printf '%s' "$2" | sed 's/ /%s/g')"; sleep 1
    adb shell input keyevent KEYCODE_BACK; sleep 1
    dump_xml; list_nodes | grep "click" | grep -v "^'' ''" || true ;;
  shot)
    f="$OUT/shots/${2:-shot}.png"; adb exec-out screencap -p > "$f"; echo "$f" ;;
  logcat)
    # Crashes plus the app's own error lines since the last 'logcat clear'.
    adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: (FATAL|Process)| E FC-" | tail -n "${2:-20}"
    n=$(adb logcat -d | grep -c "FATAL EXCEPTION"); echo "FATAL EXCEPTION count: $n" ;;
  logcat-clear)
    adb logcat -c; echo "logcat cleared" ;;
  perm)
    adb shell dumpsys package "$APP" | grep "android.permission.${2:-CAMERA}:" ;;
  boot-wait)
    timeout "${2:-240}" sh -c 'adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 3; done' \
      && echo booted || { echo "boot timeout"; exit 1; } ;;
  launch)
    adb shell am force-stop "$APP"; adb shell am start -n "$APP/.MainActivity" >/dev/null; sleep "${2:-4}"; echo launched ;;
  help|*)
    cat <<EOF
ui.sh dump                  list text/desc/clickable nodes with bounds
ui.sh tap "<text>" [i]      tap the i-th match (exact match first, then substring)
ui.sh tapxy X Y             tap coordinates (from dump bounds)
ui.sh type "<text>"         type into focused field, hide keyboard, show field values
ui.sh shot <name>           screenshot to \$QA_OUT/shots/<name>.png
ui.sh logcat [n]            crashes + app error lines (E FC-*), FATAL count
ui.sh logcat-clear          clear logcat before a scenario
ui.sh perm [PERMISSION]     show grant state + flags (default CAMERA)
ui.sh boot-wait [secs]      wait for emulator boot
ui.sh launch [secs]         force-stop and start the app
Output dir: \$QA_OUT (default \${TMPDIR}/familychore-qa); set it to the session scratchpad.
EOF
    ;;
esac
