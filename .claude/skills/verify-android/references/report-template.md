# QA report format

`scripts/qa_init.sh` creates the file (or appends the next pass) with the routine parts filled in. Fill the `TBD`s during the run, then update the front matter at the end. Target: about 20-30 lines per pass. Steps live in `qa/scenarios.md`, finding details in their GitHub issues; write each fact once.

## Front matter (latest pass; `grep` across `qa/` answers questions)

- `ticket`, `issue`, `title`, `url`, `branch`: set once by `qa_init.sh`. The file has no H1; the front matter is the header.
- `last_pass`: date of the latest pass. `passes`: number of `## Pass` sections.
- `verdict`: `PASS` | `PASS WITH FINDINGS` | `FAIL` | `PREFLIGHT ONLY` (no app/UI change, device pass n/a).
- `modes`: `[single]`, `[multi]` or both.
- `scenarios`: every ID run in the latest pass, catalogue and ad-hoc (`[FAM-02, PROOF-01, T44-a]`).
- `findings`: issue numbers (`["#52"]`), or `"proposed: <short title>"` until filed.

Example queries: `grep -l "verdict: FAIL" qa/*.md`, `grep -l "PROOF-02" qa/*.md`.

## Pass section rules

- Heading: `## Pass <k> (<date>): <verdict>`, so older passes keep their verdict.
- First bullet: commit, device, modes. Gate: one word per area: `ok`, `partial`, `n/a (<reason>)`, `fail`.
- Pre-flight: the totals line only; failing tests as sub-bullets. Note a rebuild/reinstall during the pass here.
- Test changes: new or changed test names, or `gap: <module> has production changes and no test changes`, or `not unit testable: <what> (<why>)`.
- Scenarios: one line each, `ID RESULT`; add a short note only when the actual result differs from the catalogue's expected, or to name a screenshot. Ad-hoc checks get `T<n>-a`, `T<n>-b` with steps and expected inline.
- Not tested: each item with its reason.
- Findings: filed as `#<n> <title>`. Unfiled as `proposed: <title>` with one line of problem and one of steps, until the user agrees to file.
- Delete `Not tested`, `Findings`, `Test data left behind` when empty. No empty sections, no `none` lines.

## Example pass

```
## Pass 1 (2026-12-20): PASS WITH FINDINGS

- Commit `da68c6e` (uncommitted changes: yes); device `Pixel_10_Pro_XL` API 37, debug build; modes single, multi
- Gate: ticket ok, modes ok, permissions ok, re-entry ok, smoke partial (no REVIEW-01), l10n n/a (no string or layout change), logcat ok
- Pre-flight: tests 274, failures 0, errors 0, skipped 0 (core, feature/auth, feature/dashboard); assembleDebug ok
- Test changes: ChildDashboardViewModelTest (4), ParentDashboardViewModelTest (2), QrScannerViewModelTest (3)

### Scenarios
- FAM-02 PASS (05.png)
- PROOF-02, PROOF-01 PASS
- PROOF-03 PASS after clearing USER_FIXED (Android set it after one deny)

### Not tested
- Upload spinner: upload took ~80 ms, too fast to see.

### Findings
- #52 Single Device mode cannot submit photo proof
```
