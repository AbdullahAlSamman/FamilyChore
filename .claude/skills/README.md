# Android / KMP Skills for Claude Code

Project skills that teach Claude Code how to write this repo's Android and Kotlin Multiplatform code. Claude applies them automatically when a request matches a skill's description. They live in `.claude/skills/` and are checked in, so every contributor gets the same patterns.

Two groups:
- **Project skills** (`android-*`, `material-design-3`, `caveman`, `verify-android`): our conventions. These win when a skill conflicts with another.
- **Google skills** (`jetpack-compose-performance`, `edge-to-edge`, `r8-analyzer`): installed from Google's catalog, see [Google Android Skills](#google-android-skills).

## Prerequisites: Installing Claude Code

If you don't have Claude Code yet, install it first.

### macOS / Linux

```bash
curl -fsSL https://claude.ai/install.sh | bash
```

Then run `claude` to launch Claude Code and complete the authentication flow.

### Windows

Open **PowerShell** and run:

```powershell
irm https://claude.ai/install.ps1 | iex
```

Then run `claude` to launch Claude Code and complete the authentication flow.

> [Git for Windows](https://git-scm.com/downloads/win) is required. See the [official docs](https://docs.claude.com/en/docs/claude-code/quickstart) for detailed setup instructions.

## Layout

Each skill is a folder with a `SKILL.md` (Google skills may also have `references/` or `scripts/`):

```
.claude/skills/
├── README.md
├── android-compose-ui/
├── android-data-layer/
├── android-di-koin/
├── android-error-handling/
├── android-module-structure/
├── android-navigation/
├── android-presentation-mvi/
├── android-testing/
├── android-validation/
├── material-design-3/
├── caveman/
├── verify-android/                (scripts/, references/)
├── jetpack-compose-performance/   (Google)
├── edge-to-edge/                  (Google)
└── r8-analyzer/                   (Google)
```

Skills in this folder are picked up the next time a Claude Code session starts in this repo. To reuse them in another project, copy the folders into that project's `.claude/skills/`, or into `~/.claude/skills/` for every project.

## Project Skills

### android-module-structure

Project-level blueprint: feature-layered modularization, Gradle convention plugins (`familychore.*`), version catalogs, and dependency rules. Used when creating a module, setting up a project, or deciding where code should live.

### android-data-layer

Everything below the domain boundary: repository implementations, DTOs, Room entities and DAOs, Ktor `HttpClient` setup, safe-call helpers, token storage, mappers, and offline-first patterns.

### android-error-handling

The generic `Result<T, E>` wrapper, `DataError` and other error types, `EmptyResult`, and the `map` / `onSuccess` / `onFailure` helpers. Applies to auth and domain logic too, not only the data layer. Input validators are the exception: they return a nullable error, see `android-validation`.

### android-presentation-mvi

The MVI presentation layer: sealed `State`, sealed `Action` interface, one-time `Event` side effects via `Channel`, ViewModel wiring, the `<Screen>Root` / `<Screen>Screen` split, UI models, `UiText` error mapping, and process-death handling with `SavedStateHandle`. Project rule: state is a sealed interface or class, not a data class.

### android-compose-ui

Compose UI patterns beyond the ViewModel layer: stability and recomposition (including the `@Stable` / `@Immutable` guidance), state ownership, side effects, lazy layouts, animations, modifier extensions, design system and slot APIs, previews, accessibility, and text fields. For deeper performance reviews use `jetpack-compose-performance`.

### material-design-3

Material Design 3 guidelines: theming principles, component selection rules, and color, typography, and elevation tokens. Used when designing UI or choosing Compose Material 3 components.

### android-navigation

Type-safe Compose Navigation using `@Serializable` route objects, one nav graph per feature, cross-feature navigation through callbacks, and assembly in the `:app` module.

### android-di-koin

Koin conventions: one module per feature layer, `singleOf(::Impl) { bind<Interface>() }`, `viewModel` / `factory` scoping, per-platform `platformModule` for context-dependent bindings, assembling modules in `:app`, and `koinViewModel()` in composables.

### android-validation

The validation single source of truth: domain validators in `core:domain/validation` that return a nullable error (`null` = valid), `ValidationMappers` to `UiText`, form wiring with single-line text fields, and the same checks on the server. Used whenever a new input field or form is added. New fields also need a row in the `CLAUDE.md` validation table.

### android-testing

Testing stack and patterns: JUnit 5, AssertK, Turbine, `UnconfinedTestDispatcher`, fake repositories over mocks, `SavedStateHandle` testing, the robot pattern for UI and end-to-end tests, and Compose UI tests with `ComposeTestRule`.

### caveman

Ultra-compressed reply style that cuts output tokens while keeping technical accuracy. Levels: lite, full (default), ultra, and wenyan variants. Turned on with `/caveman` or phrases like "caveman mode" and "be brief"; turned off with "stop caveman" or "normal mode". Code, commits, and PRs are written normally.

### verify-android

Quality gate for every emulator pass. It runs a unit-test pre-flight (scoped `jvmTest` / `:server:test` + `assembleDebug`, results read from the JUnit XML, and a check that changed modules also changed tests). Then it drives the app with adb (`scripts/ui.sh`: dump, tap by text, type, screenshot, logcat), runs a fixed checklist (ticket scenarios, both modes, permissions, re-entry, regression smoke, Arabic, logcat), and writes `qa/T<n>_<slug>.md` (created by `scripts/qa_init.sh` with front matter, issue, commit, device and test totals filled in). Reports list scenario IDs from the catalogue `qa/scenarios.md` with their results, keep findings as GitHub issue links, and the PR body gets a short `## QA` section. Android only. `references/adb-tips.md` collects emulator quirks (Gboard autocorrect, `USER_FIXED` permissions, Studio Canary AVDs).

## Google Android Skills

Installed from Google's `android/skills` catalog with `android skills add --agent=claude-code --project=. <name>`. Run `android skills list` for all names. Re-running `add` updates a skill and overwrites local edits; rename a skill first if you customize it. These are Android-focused, so check each against shared KMP code before trusting it. Our own `android-*` skills win on project conventions.

### jetpack-compose-performance

Deep Compose performance audit: state and stability, layout and measurement, lazy layouts, animation, effects and threading, graphics, and `Modifier.Node`. Each category has a `references/*.md` file that must be read before flagging or editing. Mostly applies to `commonMain` UI. Its release-build, R8, and baseline-profile prerequisites are Android-only, and `computedStateOf` needs Compose 1.13+ (check the Compose Multiplatform version first). Complements `android-compose-ui`, which holds the basic rules.

### edge-to-edge

Audit and fix edge-to-edge handling: insets, IME with and without Scaffold, system bar contrast, lists, and dialogs. Android only (`:app:androidApp`). `MainActivity` already calls `enableEdgeToEdge`, so use it to review screens, not to migrate.

### r8-analyzer

Analyzes R8 keep rules for redundant, overly broad, or subsumed rules. With AGP 9.3+ it runs `./gradlew :<module>:analyze<Variant>R8Config` (needs Python and `protobuf>=6.33.4`). Android release builds only; use it before shipping. Research only, it does not change project files.

## How Skills Work

When you give Claude Code a task, for example *"create a new notes feature with a list and detail screen"*, it checks whether any installed skills match the request. If they do, Claude reads the corresponding `SKILL.md` files and follows the patterns described in them. Multiple skills can activate at once, so a feature-scaffolding request might pull in module-structure, data-layer, presentation-mvi, navigation, DI, validation, and testing together.

You don't need to reference skills by name. Describe what you want to build and Claude applies the right patterns. You can also invoke one directly with `/<skill-name>`.
