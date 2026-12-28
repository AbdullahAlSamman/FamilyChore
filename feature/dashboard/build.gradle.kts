plugins {
    alias(libs.plugins.familychore.kmp.library)
    alias(libs.plugins.familychore.compose)
    alias(libs.plugins.familychore.koin)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "org.aals.family.chore.feature.dashboard"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core)
            implementation(libs.coil.compose)
            implementation(libs.filekit.compose)
            implementation(libs.filekit.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.navigation.compose)
            implementation(libs.compose.material3)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.qrose)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kermit)
        }
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
        }
        jvmMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.assertk)
            implementation(libs.turbine)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.koin.test)
        }
        jvmTest.dependencies {
            implementation(libs.compose.uiTest)
            implementation(compose.desktop.currentOs)
        }
    }
}
