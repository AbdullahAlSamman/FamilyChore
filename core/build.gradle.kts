plugins {
    alias(libs.plugins.familychore.kmp.library)
    alias(libs.plugins.familychore.compose)
    alias(libs.plugins.familychore.room)
    alias(libs.plugins.familychore.ktor)
    alias(libs.plugins.familychore.koin)
}

compose.resources {
    publicResClass = true
    packageOfResClass = "familychore.core.generated.resources"
}

val isMac = System.getProperty("os.name").contains("Mac")

kotlin {
    android {
        namespace = "org.aals.family.chore.core"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.material3)
            api(libs.compose.components.resources)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.ktor.client.logging)
            implementation(libs.datastore.preferences)
            implementation(libs.kermit)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.coil.compose)
            implementation(libs.coil.compose.core)
            implementation(libs.okio)
            implementation(libs.filekit.compose)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.koin.android)
            implementation(libs.androidx.camera.core)
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.lifecycle)
            implementation(libs.androidx.camera.view)
            implementation(libs.androidx.work.runtime.ktx)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.jmdns)
        }
        if (isMac) {
            iosMain.dependencies {
                implementation(libs.ktor.client.darwin)
            }
            iosTest.dependencies {
                implementation(libs.ktor.serverCio)
                implementation(libs.ktor.serverWebsocketsMultiplatform)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.assertk)
            implementation(libs.turbine)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.okio.fakefilesystem)
        }
    }
}
