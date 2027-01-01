plugins {
    alias(libs.plugins.android.application)
}

// Supply the upload key from the local environment or the CI secret store.
val signingKeys = listOf("ABTISMUS_KEYSTORE", "ABTISMUS_STORE_PASSWORD", "ABTISMUS_KEY_ALIAS", "ABTISMUS_KEY_PASSWORD")
val signingValues = signingKeys.associateWith { providers.environmentVariable(it).orNull }
val hasSigningKey = signingValues.values.all { !it.isNullOrBlank() }
require(hasSigningKey || signingValues.values.all { it.isNullOrBlank() }) {
    "Incomplete release signing configuration. See docs/release.md."
}

android {
    namespace = "com.example.fitnessapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.abtismus.fitness"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasSigningKey) {
            create("upload") {
                storeFile = file(requireNotNull(signingValues["ABTISMUS_KEYSTORE"]))
                storePassword = signingValues["ABTISMUS_STORE_PASSWORD"]
                keyAlias = signingValues["ABTISMUS_KEY_ALIAS"]
                keyPassword = signingValues["ABTISMUS_KEY_PASSWORD"]
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["appAuthRedirectScheme"] = "de.abtismus.fitness.dev"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            if (hasSigningKey) signingConfig = signingConfigs.getByName("upload")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    debugImplementation(libs.appauth)
    debugImplementation(libs.work)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity.ktx)
    implementation(libs.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
