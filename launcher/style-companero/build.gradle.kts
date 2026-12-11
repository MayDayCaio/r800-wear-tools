plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.companero"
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
        // The screenshot tests (CompaneroScreenshotTest) render real Compose under Robolectric.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("companero.screenshots.dir", rootProject.file("screenshots/style-companero").absolutePath)
            it.maxHeapSize = "2g"
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    // ComponentActivity hosts the composable in the screenshot test. Same version as :app.
    testImplementation("androidx.activity:activity-compose:1.10.1")
    // Screenshot harness, JVM only: renders the style off-device, see SCREENSHOTS.md.
    testImplementation("org.robolectric:robolectric:4.18.1")
    // CompaneroInteractionTest drives the real screen with the bezel and the finger.
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}
