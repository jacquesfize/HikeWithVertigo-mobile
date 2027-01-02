plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.jacquesfize.hikewithvertigo"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.jacquesfize.hikewithvertigo"
        minSdk = 26
        targetSdk = 37
        versionCode = 6
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Given by the environment, on GitHub or by hand: the key and its passwords never enter the repository.
    // Without them the release APK is built unsigned, as F-Droid wants it.
    val keyFile = providers.environmentVariable("SIGNING_STORE_FILE").orNull
    if (keyFile != null) signingConfigs.create("release") {
        storeFile = file(keyFile)
        storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
        keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
        keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // As fast as the final app, to try on a phone before there is a signing key. Takes the place of the debug app and keeps its data.
        create("trial") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-trial"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Encrypted list of dependencies for Google only: F-Droid refuses it
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// The same code as the release, whose tests run already
androidComponents { beforeVariants(selector().withBuildType("trial")) { (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = false } }

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":render"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.datastore)
    implementation(libs.work)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.coroutines.test)
}
