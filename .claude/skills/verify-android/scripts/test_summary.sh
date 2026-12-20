#!/bin/bash
# Totals and failing tests from JUnit XML. Usage: test_summary.sh core feature/auth feature/dashboard server
# Run from the repo root after the Gradle test tasks.
[ $# -ge 1 ] || set -- core feature/auth feature/dashboard server
python3 -I - "$@" <<'PY'
import glob, os, sys, xml.etree.ElementTree as ET
grand = [0, 0, 0, 0]
for mod in sys.argv[1:]:
    files = glob.glob(f"{mod}/build/test-results/*/*.xml")
    if not files:
        print(f"{mod}: no test results (task not run?)"); continue
    t = f = e = s = 0; failed = []; newest = 0
    for p in files:
        newest = max(newest, os.path.getmtime(p))
        r = ET.parse(p).getroot()
        t += int(r.get("tests", 0)); f += int(r.get("failures", 0)); e += int(r.get("errors", 0)); s += int(r.get("skipped", 0))
        for tc in r.iter("testcase"):
            bad = tc.find("failure") if tc.find("failure") is not None else tc.find("error")
            if bad is not None:
                msg = (bad.get("message") or "").splitlines()[0][:160] if bad.get("message") else ""
                failed.append(f"  FAIL {tc.get('classname')}.{tc.get('name')}: {msg}")
    import time
    age = int((time.time() - newest) / 60)
    print(f"{mod}: tests {t}, failures {f}, errors {e}, skipped {s} (results {age} min old)")
    print("\n".join(failed)) if failed else None
    for i, v in enumerate((t, f, e, s)): grand[i] += v
print(f"TOTAL: tests {grand[0]}, failures {grand[1]}, errors {grand[2]}, skipped {grand[3]}")
sys.exit(1 if grand[1] or grand[2] else 0)
PY
