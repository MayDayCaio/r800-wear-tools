plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.core"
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
        unitTests {
            isReturnDefaultValues = true
            // The Robolectric tests (provider reading, mascot sheets) use the real resources.
            isIncludeAndroidResources = true
            all {
                // Robolectric draws with the real Skia pipeline, off screen.
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // Always write the images: they document the mascot, they do not compare.
                it.systemProperty("roborazzi.test.record", "true")
                // Where MascotScreenshotTest writes its PNGs: launcher/screenshots/mascot/.
                it.systemProperty("mascot.screenshots.dir", rootProject.file("screenshots/mascot").absolutePath)
                it.maxHeapSize = "2g"
            }
        }
    }
}

dependencies {
    // Exposed as api so a style module only needs implementation(project(":core")).
    api("androidx.wear.compose:compose-material3:1.5.0")
    api("androidx.wear.compose:compose-foundation:1.5.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    // android.jar only has org.json stubs; the real parser is needed to unit test the weather parsing.
    testImplementation("org.json:json:20240303")
    // Provider and screenshot tests, unit-test classpath only: nothing here reaches the APK.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}
