plugins {
    id("com.android.application")
}

android {
    namespace = "dev.caio.cartaceleste"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.caio.cartaceleste"
        minSdk = 30
        targetSdk = 30
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.wear.watchface:watchface:1.2.1")
    implementation("androidx.wear.watchface:watchface-complications-data:1.2.1")
    testImplementation("junit:junit:4.13.2")
}
