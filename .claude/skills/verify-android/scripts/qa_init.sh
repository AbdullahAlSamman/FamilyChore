#!/bin/bash
# Creates qa/T<n>_<slug>.md (or appends the next "## Pass k") with the routine parts filled in:
# front matter, issue title + link, branch, commit, device API, and the unit-test pre-flight totals.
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
api=$(adb shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r' || true); api="${api:-?}"
today=$(date +%F)
mods=("$@"); [ ${#mods[@]} -gt 0 ] || mods=(core feature/auth feature/dashboard)
tests=$("$DIR/test_summary.sh" "${mods[@]}" 2>&1 || true)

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
branch: {branch}
last_pass: TBD
passes: 0
verdict: TBD
modes: []
scenarios: []
findings: []
---

# QA report: T{n} {title}

- Issue: #{n} {url}
- Scenario IDs: see `qa/scenarios.md`
""")
PY
fi

cat >> "$file" <<EOF

## Pass $pass ($today)

- Commit: \`$sha\` (uncommitted changes: $dirty); device: \`Pixel_10_Pro_XL\` API $api, debug build
- Mode(s): TBD
- Verdict: TBD
- Gate: ticket TBD, modes TBD, permissions TBD, re-entry TBD, smoke TBD, l10n TBD, logcat TBD

### Pre-flight
\`\`\`
$tests
\`\`\`
- Test changes for this ticket: TBD

### Scenarios
- TBD

### Not tested
- none

### Findings
- none

### Test data left behind
- none
EOF
echo "$file (pass $pass)"
