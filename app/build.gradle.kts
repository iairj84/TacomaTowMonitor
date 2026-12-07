plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.tacomatow.monitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tacomatow.monitor"
        minSdk = 26
        targetSdk = 35
        versionCode = 93
        versionName = "0.9.40"

        // Required by the Car App Library host.
        manifestPlaceholders["carAppMinCarApiLevel"] = "1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        // The update check compares against this build's own version.
        buildConfig = true
    }

    // Opt-in test rig: declaring the Car App Library service makes Android Auto
    // 18.x abort the projection link at connect, so it must never be part of an
    // ordinary build. ./gradlew assembleDebug -PtowTemplate reproduces the
    // measurement; see docs/NOTES.md.
    sourceSets {
        getByName("debug") {
            if (project.hasProperty("towTemplate")) {
                manifest.srcFile("src/towTemplate/AndroidManifest.xml")
                res.srcDir("src/towTemplate/res")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.2")
    // aauto.aar's CarActivityHostImpl is compiled against support-v4 fragments.
    // Jetifier rewrites those references to androidx.fragment, which nothing
    // else in the graph pulls in — without it the host still dies on
    // NoClassDefFoundError, just with the new class name.
    implementation("androidx.fragment:fragment:1.8.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Android for Cars — phone-tuched templates rendered on the head unit.
    // NOTE: this does NOT give us custom gauges on AA. We get List/Pane/Grid
    // rows only. See car/TacomaCarAppService.kt + README "Android Auto" section.
    implementation("androidx.car.app:app:1.7.0")

    // Legacy projection SDK (2018) — the only way to draw our own gauges on the
    // head unit; CarActivityService/CarActivity, see car/projection/. A local
    // file on purpose: JitPack's POM for this artifact pulls pre-AndroidX
    // com.android.support:*:21.0.3 into the build.
    implementation(files("libs/aauto.aar"))

    // Test-only: the write refusal policy is pure and must stay tested. Not shipped.
    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
