# QA report format

`scripts/qa_init.sh` creates the file (or appends the next pass) with the routine parts filled in. You fill in the `TBD`s during the run, then update the front matter at the end. Aim for about 30-40 lines per pass: the steps live in `qa/scenarios.md` and the details of findings live in their GitHub issues.

## Front matter (describes the latest pass, so `grep` across `qa/` answers questions)

- `last_pass`: date of the latest pass. `passes`: number of `## Pass` sections.
- `verdict`: `PASS` | `PASS WITH FINDINGS` | `FAIL` | `PREFLIGHT ONLY` (no app/UI change, device pass n/a).
- `modes`: `[single]`, `[multi]` or both.
- `scenarios`: every ID run in the latest pass, catalogue and ad-hoc (`[FAM-02, PROOF-01, T44-a]`).
- `findings`: issue numbers (`["#52"]`), or `"proposed: <short title>"` until filed.

Example queries: `grep -l "verdict: FAIL" qa/*.md`, `grep -l "PROOF-02" qa/*.md`.

## Pass section rules

- Gate line: one word per area: `ok`, `partial`, `n/a (<reason>)`, `fail`.
- Scenarios: one line each, `ID RESULT`, plus a short note only when the actual result differs from the catalogue's expected, or to name a screenshot. Ad-hoc checks get `T<n>-a`, `T<n>-b` with steps and expected inline.
- Test changes: the new or changed test names, or `gap: <module> has production changes and no test changes`, or `not unit testable: <what> (<why>)`.
- Not tested: each item with its reason.
- Findings: filed ones as `#<n> <title>` only. Unfiled ones as `proposed: <title>` with one line of problem and one line of steps; draft the full issue (Problem / Cause / Steps / Fix direction) in chat or with `gh issue create` after the user agrees, then replace the line with the issue link.

## Example pass

```
## Pass 1 (2026-12-20)

- Commit: `da68c6e` (uncommitted changes: yes); device: `Pixel_10_Pro_XL` API 37, debug build
- Mode(s): single, multi
- Verdict: PASS WITH FINDINGS
- Gate: ticket ok, modes ok, permissions ok, re-entry ok, smoke partial (no REVIEW-01), l10n n/a (no string or layout change), logcat ok

### Pre-flight
TOTAL: tests 274, failures 0, errors 0, skipped 0
- Test changes for this ticket: ChildDashboardViewModelTest (4), ParentDashboardViewModelTest (2), QrScannerViewModelTest (3)

### Scenarios
- FAM-02 PASS (05.png)
- PROOF-02 PASS
- PROOF-03 PASS after clearing USER_FIXED (Android set it after one deny)
- PROOF-01 PASS
- PROOF-04 PASS (14.png)

### Not tested
- Upload spinner: upload took ~80 ms, too fast to see.

### Findings
- #52 Single Device mode cannot submit photo proof

### Test data left behind
- Server: family "Camtest" (Mama, Sami), chore "Dishes"
```
