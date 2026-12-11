plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.terminal"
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
            // The screenshot tests render the real composables with the real fonts and strings.
            isIncludeAndroidResources = true
            all {
                // Robolectric draws with the real Skia pipeline, off screen.
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // Always write the images: these tests document the style, they do not compare.
                it.systemProperty("roborazzi.test.record", "true")
                // Where TerminalScreenshotTest writes its PNGs: launcher/screenshots/style-terminal/.
                it.systemProperty("terminal.screenshots.dir", rootProject.file("screenshots/style-terminal").absolutePath)
                it.maxHeapSize = "2g"
            }
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    // BackHandler only ("botón atrás: volver"); same version the app already ships.
    implementation("androidx.activity:activity-compose:1.10.1")
    testImplementation("junit:junit:4.13.2")
    // Screenshot harness, unit-test classpath only: nothing here reaches the APK.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}
