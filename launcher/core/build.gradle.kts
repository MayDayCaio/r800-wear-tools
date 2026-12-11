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
        unitTests.isReturnDefaultValues = true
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
}
