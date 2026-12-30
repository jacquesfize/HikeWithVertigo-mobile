plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.jacquesfize.hikewithvertigo.data"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

// `-Dlive=true` lets LiveTest ask the real services, a few requests only
tasks.withType<Test>().configureEach {
    providers.systemProperty("live").orNull?.let { systemProperty("live", it) }
    val example = rootProject.layout.projectDirectory.file("web/public/examples/dent-de-crolles.gpx")
    inputs.file(example).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("exampleGpx", example.asFile.path)
}

dependencies {
    api(project(":core"))
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlin.test.junit)
    // Gives local tests Android's real image and XML code: stubs could not show altered heights
    testImplementation("org.robolectric:robolectric:4.18.1")
}
