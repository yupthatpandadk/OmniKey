plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Values come from GitHub secrets in CI (see README). Empty when building locally.
fun env(name: String) = (System.getenv(name) ?: "").replace("\\", "").replace("\"", "")

android {
    namespace = "com.omnikey.keyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.omnikey.keyboard"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        buildConfigField("String", "GIPHY_KEY", "\"${env("GIPHY_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_AI_URL", "\"${env("OLLAMA_URL")}\"")
        buildConfigField("String", "DEFAULT_AI_KEY", "\"${env("OLLAMA_API_KEY")}\"")
    }

    val keystorePath = System.getenv("OMNIKEY_KEYSTORE_FILE")
    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")?.ifEmpty { null } ?: "omnikey"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.ifEmpty { null } ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Same key every build, so updates install over the old app.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    androidResources { noCompress += listOf("txt") }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
}
