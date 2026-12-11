plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.atlas"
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
        // The screenshot tests (AtlasScreenshotTest) render real Compose under Robolectric.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("atlas.screenshots.dir", rootProject.file("screenshots/atlas").absolutePath)
            it.maxHeapSize = "2g"
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    // BackHandler: back closes the full-screen app list. Same version as :app.
    implementation("androidx.activity:activity-compose:1.10.1")
    testImplementation("junit:junit:4.13.2")
    // Screenshot harness, JVM only: renders the style off-device, see SCREENSHOTS.md.
    testImplementation("org.robolectric:robolectric:4.18.1")
}
