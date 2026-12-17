# Build Logic Module (:build-logic)

## Purpose
This module contains Gradle Convention Plugins used to centralize and standardize build configurations across all project modules. It prevents version drift and reduces boilerplate in `build.gradle.kts` files.

## Available Plugins
- `familychore.android.application`: Configures Android app modules (e.g., `:app:androidApp`).
- `familychore.android.library`: Configures standard Android library modules.
- `familychore.android.feature`: Combines Android library, Compose, and Koin for feature modules.
- `familychore.kmp.library`: Configures shared Kotlin Multiplatform library modules (e.g., `:core`).
- `familychore.compose`: Standardized Compose Multiplatform and Compiler configuration.
- `familychore.room`: Centralized Room KMP and KSP configuration.
- `familychore.ktor`: Standardized Ktor Client and Serialization configuration.
- `familychore.koin`: Standardized Koin configuration.
- `familychore.kover`: Kover unit-test coverage. `familychore.kmp.library` applies it automatically. `:server` and the root project apply it directly; the root merges all module reports.

## Coverage (`familychore.kover`)
- Rule: minimum 60% LINE coverage with `warningInsteadOfFailure = true`, so it reports and never fails the build.
- Excluded from coverage (UI and wiring, verified by screenshot tests or not unit-testable):
  - functions annotated `@Composable` / `@Preview`
  - `*ComposableSingletons*`
  - `*.presentation.components.*`
  - `*.generated.resources.*`
  - `*.di.*`
  - `*.navigation.*`
  - `*.BuildConfig`
- ViewModels, State/Action/Event, mappers and `UiText` stay included.
- The same class patterns are also excluded from instrumentation (`currentProject.instrumentation.excludedClasses`), so the coverage agent doesn't slow tests on classes that never appear in the report.
- New module: apply `familychore.kover` (automatic with `familychore.kmp.library`), then add `kover(projects.<module>)` to the root `build.gradle.kts` `dependencies` so it appears in the merged report.
- Kover 0.9.3 fails with the AGP 9 KMP library plugin ("Kover requires extension with name 'android'"); use 0.9.11 or later.

## Dependencies
- **Gradle Kotlin DSL**: Core scripting.
- **Android Gradle Plugin (AGP) 9.0**: Platform management.
- **Kotlin Gradle Plugin**: Language management.
- **Compose Multiplatform Plugin**: UI framework management.
- **Kover Gradle Plugin**: Unit-test coverage.

## Consumers
- All project modules via `id("familychore.*")` plugin applications.

## Testing
- Currently, build logic does not have automated unit tests.
