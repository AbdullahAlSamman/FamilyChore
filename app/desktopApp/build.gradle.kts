import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(projects.app.shared)

    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutinesSwing)
    implementation(libs.kermit)

    implementation(libs.compose.uiToolingPreview)
}

// Dev runs (`run`, `hotRun`) are debug builds: enables HTTP body logging (see core AppBuildInfo).
tasks.withType<JavaExec>().configureEach {
    systemProperty("familychore.debug", "true")
}

compose.desktop {
    application {
        mainClass = "org.aals.family.chore.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "org.aals.family.chore"
            packageVersion = "1.0.0"
            // From `suggestRuntimeModules`; without jdk.unsupported the packaged app fails at startup.
            modules("java.instrument", "java.management", "jdk.security.auth", "jdk.unsupported")
        }
    }
}

