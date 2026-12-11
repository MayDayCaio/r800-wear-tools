plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.dial"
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
        // The screenshot tests draw the real composables with Robolectric: they need fonts and strings.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Roborazzi only writes PNGs in record mode.
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("dial.screenshots.dir", rootProject.file("screenshots/dial").absolutePath)
            it.maxHeapSize = "1g"
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    // Screenshot harness (JVM only, never shipped): see DialScreenshotTest.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
    testImplementation("androidx.activity:activity-compose:1.10.1")
}
