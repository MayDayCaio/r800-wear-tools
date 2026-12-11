plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.caio.watchlauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.caio.watchlauncher"
        minSdk = 30
        targetSdk = 30
        versionCode = 2
        versionName = "0.2.0"
    }

    buildTypes {
        release {
            // The watch is slow (the debug build took 6 s to cold start): ship the smallest,
            // optimized code. No app rules are needed: nothing here is found by reflection.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // A personal build for one watch: the debug key makes the release APK installable
            // with adb, also over a debug build, without keeping a keystore in the repository.
            signingConfig = signingConfigs.getByName("debug")
        }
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
        // SwitcherScreenshotTest renders the real switcher under Robolectric: it needs fonts and strings.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("switcher.screenshots.dir", rootProject.file("screenshots/switcher").absolutePath)
            it.maxHeapSize = "1g"
        }
    }
}

dependencies {
    implementation(project(":core"))
    // Every home style is its own module; register new ones in StyleRegistry.kt as well.
    implementation(project(":style-tarjetas"))
    implementation(project(":style-constelacion"))
    implementation(project(":style-dial"))
    implementation(project(":style-terminal"))
    implementation(project(":style-atlas"))
    implementation(project(":style-companero"))
    implementation("androidx.activity:activity-compose:1.10.1")
    // AmbientLifecycleObserver: the always-on screen.
    implementation("androidx.wear:wear:1.3.0")
    // wear 1.3.0 drags in Fragment 1.2, which breaks registerForActivityResult (lint: InvalidFragmentVersionForActivityResult).
    implementation("androidx.fragment:fragment:1.8.8")
    testImplementation("junit:junit:4.13.2")
    // android.jar only has org.json stubs; SwitcherModelTest reads a pack.json through :core.
    testImplementation("org.json:json:20240303")
    // Screenshot harness, JVM only: see ../SCREENSHOTS.md.
    testImplementation("org.robolectric:robolectric:4.18.1")
    // SwitcherInteractionTest drives the real switcher with the bezel and the finger.
    testImplementation("androidx.compose.ui:ui-test-junit4:1.8.2")
}
