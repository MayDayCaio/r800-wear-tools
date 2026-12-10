import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing reads ../private/signing/release.properties, which is not in the repo.
// Without it, release builds come out unsigned.
val signingDir = rootProject.file("../private/signing")
val signingProps = Properties().apply {
    val f = signingDir.resolve("release.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.caio.cartaceleste"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.caio.cartaceleste"
        minSdk = 30
        targetSdk = 30
        versionCode = 2
        versionName = "0.2.0"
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
}

dependencies {
    implementation("androidx.wear.watchface:watchface:1.2.1")
    implementation("androidx.wear.watchface:watchface-complications-data:1.2.1")
    testImplementation("junit:junit:4.13.2")
}
