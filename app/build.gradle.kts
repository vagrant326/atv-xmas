plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.vagrant326.atvxmas"
    compileSdk = 35

    // Pinned to what the dev image installs; AGP 8.7.3 would otherwise fetch 34.0.0 on every run.
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "io.github.vagrant326.atvxmas"
        minSdk = 23
        targetSdk = 35
        versionCode = (providers.gradleProperty("versionCode").orNull ?: "1").toInt()
        versionName = providers.gradleProperty("versionName").orNull ?: "0.0.0-dev"
    }

    // Same two channels as the keyboards: develop publishes a dev app that installs alongside
    // the production one, and each channel updates only from its own releases.
    flavorDimensions += "channel"
    productFlavors {
        create("prod") {
            dimension = "channel"
            buildConfigField("String", "RELEASE_TAG_PREFIX", "\"v\"")
            buildConfigField("String", "RELEASE_ALIAS", "\"latest\"")
            buildConfigField("String", "RELEASE_ASSET", "\"atv-xmas.apk\"")
        }
        create("dev") {
            dimension = "channel"
            applicationIdSuffix = ".dev"
            buildConfigField("String", "RELEASE_TAG_PREFIX", "\"dev-\"")
            buildConfigField("String", "RELEASE_ALIAS", "\"latest-dev\"")
            buildConfigField("String", "RELEASE_ASSET", "\"atv-xmas-dev.apk\"")
        }
    }

    val keystoreFile = System.getenv("KEYSTORE_FILE")
    signingConfigs {
        if (!keystoreFile.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core)
}
