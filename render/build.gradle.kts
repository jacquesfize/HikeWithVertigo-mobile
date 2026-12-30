plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.jacquesfize.hikewithvertigo.render"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // android.util.Log does nothing in JVM tests, instead of throwing
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(project(":core"))
    implementation(libs.coroutines.android)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
