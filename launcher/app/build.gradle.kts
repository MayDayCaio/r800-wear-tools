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

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
    implementation("androidx.activity:activity-compose:1.10.1")
    testImplementation("junit:junit:4.13.2")
}
