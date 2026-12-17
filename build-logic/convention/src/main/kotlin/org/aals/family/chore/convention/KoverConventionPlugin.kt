package org.aals.family.chore.convention

import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * Unit-test coverage via Kover. Applied to every module with unit tests and to the root project,
 * which merges all module reports (`:koverXmlReport`, `:koverHtmlReport`, `:koverVerify`).
 *
 * UI composables are excluded on purpose: they are verified by screenshot tests, not unit tests.
 * Coverage below [MIN_LINE_COVERAGE] only produces a warning; it never fails the build.
 */
class KoverConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.kotlinx.kover")

            extensions.configure<KoverProjectExtension> {
                // Not instrumenting excluded classes keeps the coverage agent's test overhead down.
                currentProject {
                    instrumentation {
                        excludedClasses.addAll(EXCLUDED_CLASSES)
                    }
                }
                reports {
                    filters {
                        excludes {
                            annotatedBy(
                                "androidx.compose.runtime.Composable",
                                "androidx.compose.ui.tooling.preview.Preview",
                                "org.jetbrains.compose.ui.tooling.preview.Preview",
                            )
                            classes(EXCLUDED_CLASSES)
                        }
                    }
                    verify {
                        warningInsteadOfFailure.set(true)
                        rule("Minimum line coverage") {
                            bound {
                                minValue.set(MIN_LINE_COVERAGE)
                                coverageUnits.set(CoverageUnit.LINE)
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val MIN_LINE_COVERAGE = 60

        val EXCLUDED_CLASSES = listOf(
            // Compose compiler output for composable lambdas.
            "*ComposableSingletons*",
            // Pure UI components (no logic, screenshot-tested).
            "*.presentation.components.*",
            // Compose Multiplatform generated resource accessors.
            "*.generated.resources.*",
            // Koin module wiring.
            "*.di.*",
            // Navigation graphs and routes.
            "*.navigation.*",
            "*.BuildConfig",
        )
    }
}
