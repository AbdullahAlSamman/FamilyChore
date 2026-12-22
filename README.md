# FamilyChore

A Kotlin Multiplatform project for managing family chores, targeting Android, iOS, Desktop (JVM), and a local Server.

## Project Structure

* **[:app:androidApp](./app/androidApp)**: Android-specific entry point and configuration.
* **[:app:desktopApp](./app/desktopApp)**: Desktop (JVM) entry point using Compose for Desktop.
* **[:app:shared](./app/shared)**: Shared UI and navigation orchestration for all client platforms.
* **[:core](./core)**: Shared domain models, infrastructure, and common utilities used by both client and server.
* **[:feature:auth](./feature/auth)**: Authentication and onboarding feature module (QR pairing, PIN entry).
* **[:feature:dashboard](./feature/dashboard)**: Post-auth role-based dashboard for parents and children.
* **[:server](./server)**: Ktor-based backend serving as the local family hub.
* **[:build-logic](./build-logic)**: Gradle Convention Plugins for centralized build configuration.

### Shared Code Strategy

The project maximizes code sharing across all targets:
- **Business Logic**: Common in `:core` and feature modules.
- **UI**: Shared using Compose Multiplatform in `:app:shared` and features.
- **Platform Specifics**: Handled via `expect`/`actual` (e.g., QR scanning in `:feature:auth`).

### Documentation
See `CLAUDE.md` for architecture and conventions.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :app:androidApp:assembleDebug`
- Desktop app:
  - Hot reload: `./gradlew :app:desktopApp:hotRun --auto`
  - Standard run: `./gradlew :app:desktopApp:run`
- Server: `./gradlew :server:run`
- iOS app: open the [/app/iosApp](./app/iosApp) directory in Xcode and run it from there.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :feature:auth:testAndroidHostTest`
- Desktop tests: `./gradlew :app:shared:jvmTest`
- Server tests: `./gradlew :server:test`
- iOS tests: `./gradlew :app:shared:iosSimulatorArm64Test`

### Unit test coverage

Kover measures unit-test coverage and merges it across `:core`, `:feature:auth`, `:feature:dashboard`, `:server` and `:app:shared`:

```shell
./gradlew :koverHtmlReport :koverVerify
```

- The report is in `build/reports/kover/html/index.html` (XML: `build/reports/kover/report.xml`).
- The target is 60% line coverage. It is report-only: below 60%, `koverVerify` and CI show a warning but do not fail.
- UI composables are excluded. Screenshot tests will cover them instead (issue #48).
- Baseline on 2026-12-17, after exclusions: 57.9% line, 38.1% branch.
- Coverage comes from the JVM tests (`jvmTest`, `:server:test`) and the Android host tests of `:feature:auth` (`testAndroidHostTest`, also run by CI). The other KMP library targets have no Android host tests, so their androidMain classes (e.g. `ChoreSyncWorker`, `AndroidServerDiscovery`) count as uncovered.
- CI (`.github/workflows/unit_tests.yml`) runs coverage in the same job as the unit tests. It writes the numbers to the job summary and uploads the `coverage-report` artifact.

Exclusion rules live in `familychore.kover`; see `build-logic/README.md`.

### CI

`.github/workflows/unit_tests.yml` runs on pull requests to `main`/`develop` and on pushes to `develop`.

- Only `develop` pushes write the Gradle cache (`setup-gradle` keeps PR runs read-only), so PR runs reuse what `develop` saved.
- A new push to the same PR cancels its running build.
- Changes touching only `**.md`, `.claude/**` or `artifacts/**` skip CI.
- The job times out after 20 minutes.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…