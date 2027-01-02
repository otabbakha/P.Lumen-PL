plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.plumen"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.plumen"
        minSdk = 26
        // Google Play takes new apps only from Android 16 (36) on; the version from GitHub follows later.
        targetSdk = if (findProperty("play") == "true") 36 else 35
        // The version comes from CI (.github/workflows): releases "1.2.3", betas "1.2.4-beta.N".
        // versionCode: (major·10000 + minor·100 + patch)·100 + 99 for a release, + N (1–98) for a
        // beta, so every beta installs over the last release and the next release over its betas.
        val ver = (findProperty("appVersion") as String?) ?: "0.1.0"
        val parts = ver.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
        val pre = ver.substringAfter('-', "")
        val betaN = Regex("""beta\.(\d+)""").find(pre)?.groupValues?.get(1)?.toIntOrNull()
        val step = when { pre.isEmpty() -> 99; betaN != null -> betaN.coerceIn(1, 98); else -> 1 }
        versionName = ver
        versionCode = (parts[0] * 10000 + parts[1] * 100 + parts[2]) * 100 + step
        // The map library is native code; phones need these two, the others are for emulators.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        buildConfigField("String", "UPDATE_REPO", "\"otabbakha/P.Lumen-PL\"")
        // Installed from Google Play: updates come from there (see the "play" build type).
        buildConfigField("boolean", "PLAY", "false")
        // Runs next to the usual P.Lumen on the same phone (see the "navi" build type): it only reads, and only while it is open.
        buildConfigField("boolean", "BESIDE", "false")
        // Donation page (Ko-fi); empty = the "Support the project" row is hidden.
        buildConfigField("String", "DONATE_URL", "\"https://ko-fi.com/omartabbakha\"")
    }

    signingConfigs {
        // The keystore is derived in CI from the SIGNING_SEED secret (tools/derive_keystore.py).
        val store = System.getenv("SIGNING_KEYSTORE")
        if (store != null && file(store).exists()) {
            create("release") {
                storeFile = file(store)
                storeType = "pkcs12"
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "plumen"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // R8 leaves out what the app does not use. Names stay readable, see proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // For Google Play (./gradlew bundlePlay -Pplay=true): the same app without its own updates. Android Auto only
        // shows apps of this kind when Google Play installed them, and an update from elsewhere would undo that.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "PLAY", "true")
            buildConfigField("String", "DONATE_URL", "\"\"")
        }
        // "P.Lumen Navi" (./gradlew bundleNavi -Pplay=true): a second app with its own navigation in Android Auto, see src/navi.
        create("navi") {
            initWith(getByName("play"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".navi"
            buildConfigField("boolean", "BESIDE", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The language is chosen in the app, so every phone needs all of them.
    bundle { language { enableSplit = false } }
    androidResources {
        generateLocaleConfig = true
    }
    testOptions { unitTests.isIncludeAndroidResources = true } // for Robolectric
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Compressed native code: the download is about 20 MB smaller.
        jniLibs.useLegacyPackaging = true
    }
}

// A failed test shows where and why in the log, not only the line of the test.
tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.security.crypto)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.maplibre)
    implementation(libs.paho.mqtt)
    implementation(libs.haze)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.car.app.testing)
}
