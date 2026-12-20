#!/bin/bash
# Creates qa/T<n>_<slug>.md (or appends the next "## Pass k") with the routine parts filled in:
# front matter (issue title + url, branch), commit, device AVD + API, and the unit-test pre-flight totals.
# Usage (repo root, after the Gradle test tasks): qa_init.sh [modules...]   e.g. qa_init.sh core feature/dashboard
# Env: QA_TICKET=<n> to override the ticket taken from the branch name.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
branch=$(git rev-parse --abbrev-ref HEAD)
n="${QA_TICKET:-$(printf '%s' "$branch" | sed -nE 's#^[^/]+/T([0-9]+)_.*#\1#p')}"
[ -n "$n" ] || { echo "No T<n> in branch '$branch'; set QA_TICKET=<n>"; exit 2; }
slug=$(printf '%s' "$branch" | sed -nE 's#^[^/]+/T[0-9]+_(.*)#\1#p'); slug="${slug:-ticket}"
file="qa/T${n}_${slug}.md"
mkdir -p qa

title=$(gh issue view "$n" --json title -q .title 2>/dev/null || echo "<issue title>")
url=$(gh issue view "$n" --json url -q .url 2>/dev/null || echo "<issue url>")
sha=$(git rev-parse --short HEAD)
dirty=$([ -n "$(git status --porcelain -- . ':!qa')" ] && echo yes || echo no)
prop() { adb shell getprop "$1" 2>/dev/null | tr -d '\r' || true; }
api=$(prop ro.build.version.sdk); api="${api:-?}"
avd=$(prop ro.boot.qemu.avd_name)
[ -n "$avd" ] || avd=$(adb emu avd name 2>/dev/null | head -1 | tr -d '\r' || true)
[ -n "$avd" ] || avd=$(prop ro.product.model)
avd="${avd:-?}"
today=$(date +%F)
mods=("$@"); [ ${#mods[@]} -gt 0 ] || mods=(core feature/auth feature/dashboard)
summary=$("$DIR/test_summary.sh" "${mods[@]}" 2>&1 || true)
total=$(printf '%s\n' "$summary" | sed -n 's/^TOTAL: //p')
# On success only the totals go in; failing tests and modules without results are listed below them.
problems=$(printf '%s\n' "$summary" | grep -E 'FAIL |no test results' | sed -E 's/^ +//; s/^/  - /' || true)
mod_list=$(IFS=,; printf '%s' "${mods[*]}" | sed 's/,/, /g')

if [ -f "$file" ]; then
  pass=$(( $(grep -c '^## Pass ' "$file") + 1 ))
else
  pass=1
  python3 -I - "$file" "$n" "$title" "$url" "$branch" <<'PY'
import json, sys
f, n, title, url, branch = sys.argv[1:]
open(f, "w").write(f"""---
ticket: T{n}
issue: {n}
title: {json.dumps(title)}
url: {url}
branch: {branch}
last_pass: TBD
passes: 0
verdict: TBD
modes: []
scenarios: []
findings: []
---
""")
PY
fi

{
  printf '\n## Pass %s (%s): TBD\n\n' "$pass" "$today"
  printf -- '- Commit `%s` (uncommitted changes: %s); device `%s` API %s, debug build; modes TBD\n' "$sha" "$dirty" "$avd" "$api"
  printf -- '- Gate: ticket TBD, modes TBD, permissions TBD, re-entry TBD, smoke TBD, l10n TBD, logcat TBD\n'
  printf -- '- Pre-flight: %s (%s); assembleDebug TBD\n' "${total:-no totals}" "$mod_list"
  [ -z "$problems" ] || printf '%s\n' "$problems"
  printf -- '- Test changes: TBD\n'
  cat <<'EOF'

### Scenarios
- TBD

### Not tested
- TBD (delete section if none)

### Findings
- TBD (delete section if none)

### Test data left behind
- TBD (delete section if none)
EOF
} >> "$file"
echo "$file (pass $pass)"
