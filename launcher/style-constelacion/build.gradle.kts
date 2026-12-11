plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.constelacion"
    compileSdk = 36

    defaultConfig {
        minSdk = 30
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // The screenshot tests render the real composables with Robolectric, fonts and strings included.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("constelacion.screenshots", rootProject.file("screenshots/constelacion").absolutePath)
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    // Screenshot harness (JVM only, nothing of this ships): see ScreenshotTest.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
    testImplementation("androidx.activity:activity-compose:1.10.1")
}
