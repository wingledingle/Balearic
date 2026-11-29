plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.balearic"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.balearic"
        minSdk = 30          // Android 11+: wireless debugging, a11y screenshots
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.0"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    signingConfigs {
        // PUBLIC key, committed on purpose: it only makes every build (CI or local)
        // install as an update over the previous one, keeping Shizuku/a11y grants.
        // It is not a secret and proves nothing about who built the APK.
        create("shared") {
            storeFile = file("public-signing.jks")
            storePassword = "balearic"
            keyAlias = "balearic"
            keyPassword = "balearic"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("shared") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

dependencies {
    // Shizuku: API is MIT, Shizuku app is Apache-2.0
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Ktor: Apache-2.0
    implementation("io.ktor:ktor-server-core:2.3.12")
    implementation("io.ktor:ktor-server-cio:2.3.12")
    implementation("org.slf4j:slf4j-nop:2.0.13")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
