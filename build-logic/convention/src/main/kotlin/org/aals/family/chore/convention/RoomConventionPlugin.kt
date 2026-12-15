package org.aals.family.chore.convention

import com.google.devtools.ksp.gradle.KspExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

class RoomConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.google.devtools.ksp")

            val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

            extensions.configure<KspExtension> {
                arg("room.schemaLocation", "$projectDir/schemas")
            }

            val roomCompiler = libs.findLibrary("room.compiler").get()
            // Configurations may be absent (e.g. iOS targets on Linux CI), so add only if present.
            listOf("kspAndroid", "kspJvm", "kspIosArm64", "kspIosSimulatorArm64").forEach { name ->
                if (configurations.findByName(name) != null) {
                    dependencies.add(name, roomCompiler)
                }
            }

            extensions.findByType(KotlinMultiplatformExtension::class.java)?.let { kmpExtension ->
                kmpExtension.sourceSets.getByName("commonMain").dependencies {
                    api(libs.findLibrary("room.runtime").get())
                    api(libs.findLibrary("sqlite.bundled").get())
                }
            }
        }
    }
}
