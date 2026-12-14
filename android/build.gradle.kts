plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "edu.gdut.schedule"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "edu.gdut.schedule"
        minSdk = 31
        targetSdk = 36
        versionCode = 56
        versionName = "4.0.0"

        buildConfigField("String", "UPDATE_REPO", "\"Qiudoumd/gdut-schedule\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // Exclude Glasmio's 72 MB bundled SF Symbols .sfc shards; FastIconResolver supplies
        // synchronous in-memory vector icons for all symbols, cutting APK size ~90% & mmap RAM ~30 MB.
        ignoreAssetsPattern = "!*.sfc:!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        val ksPath = System.getenv("GDUT_RELEASE_KEYSTORE")
        if (!ksPath.isNullOrBlank() && file(ksPath).isFile) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("GDUT_RELEASE_STOREPASS")
                    ?: error("GDUT_RELEASE_STOREPASS is required when GDUT_RELEASE_KEYSTORE is set")
                keyAlias = System.getenv("GDUT_RELEASE_ALIAS") ?: "release"
                keyPassword = System.getenv("GDUT_RELEASE_KEYPASS") ?: storePassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.findByName("release")
            val requireReleaseSigning =
                System.getenv("GDUT_REQUIRE_RELEASE_SIGNING").equals("true", ignoreCase = true)
            if (releaseSigning != null) {
                signingConfig = releaseSigning
            } else if (requireReleaseSigning) {
                error("GDUT_RELEASE_KEYSTORE is required when GDUT_REQUIRE_RELEASE_SIGNING=true")
            } else {
                // Local / PR test builds fall back to debug keystore so the APK is directly installable.
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("io.github.neoruaa.glasmio:glasmio-scaffold:0.1.6")
    implementation("io.github.neoruaa.glasmio:glasmio-preference:0.1.6")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
