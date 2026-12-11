plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher.style.tarjetas"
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
        // The screenshot harness (Robolectric, native graphics) renders the real fonts and strings.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("tarjetas.screenshots.dir", rootProject.file("screenshots/tarjetas").absolutePath)
            it.maxHeapSize = "2g"
        }
    }
}

dependencies {
    // :core brings Compose for Wear OS, coroutines and the whole launcher contract.
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    // Screenshot harness, JVM only: nothing of this reaches the APK.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.activity:activity:1.10.1")
}
