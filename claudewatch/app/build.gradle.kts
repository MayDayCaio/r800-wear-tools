import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing reads ../private/signing/release.properties, which is not in the repo.
// Without it, release builds come out unsigned.
val signingDir = rootProject.file("../private/signing")
val signingProps = Properties().apply {
    val f = signingDir.resolve("release.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.caio.claudewatch"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.caio.claudewatch"
        minSdk = 30
        targetSdk = 30
        versionCode = 2
        versionName = "0.3.0"
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        if (!signingProps.isEmpty) {
            create("release") {
                storeFile = signingDir.resolve(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // The screenshot test draws the real screens with Robolectric: it needs fonts and strings.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Roborazzi only writes PNGs in record mode.
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("claudewatch.screenshots.dir", rootProject.file("screenshots").absolutePath)
            it.maxHeapSize = "1g"
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.wear.compose:compose-material3:1.5.0")
    implementation("androidx.wear.compose:compose-foundation:1.5.0")
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    // android.jar only has org.json stubs; the real parser is needed to unit test the protocol parsing.
    testImplementation("org.json:json:20240303")
    // Screenshot harness (JVM only, never shipped): see ScreenshotTest.
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}
