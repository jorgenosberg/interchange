plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystore: String? = System.getenv("INTERCHANGE_KEYSTORE")?.takeIf { it.isNotEmpty() }

android {
    namespace = "io.github.jorgenosberg.interchange"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "io.github.jorgenosberg.interchange"
        minSdk = 29
        targetSdk = 37
        versionCode = System.getenv("BUILD_NUMBER")?.toInt() ?: 1
        versionName = "0.1.0" // x-release-please-version
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("INTERCHANGE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("INTERCHANGE_KEY_ALIAS")
            keyPassword = System.getenv("INTERCHANGE_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".dev" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.browser:browser:1.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    testImplementation("junit:junit:4.13.2")
}
