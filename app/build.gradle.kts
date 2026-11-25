import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.jey.studydroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.jey.studydroid"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "0.1.7"
    }

    // Release key: from CI secrets (env), or locally from ~/.android/keys/studydroid-release.properties.
    // Without either, release falls back to the debug key.
    val keyProps = Properties().apply {
        val f = File(System.getProperty("user.home"), ".android/keys/studydroid-release.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val storePath = System.getenv("SIGNING_STORE_FILE") ?: keyProps.getProperty("storeFile")
    val storePass = System.getenv("SIGNING_PASSWORD") ?: keyProps.getProperty("storePassword")
    signingConfigs {
        if (storePath != null && storePass != null) create("release") {
            storeFile = file(storePath)
            storePassword = storePass
            keyAlias = "studydroid"
            keyPassword = storePass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/**" }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    testImplementation("junit:junit:4.13.2")
}
