import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Only the JVM for now, which Android uses as it is. The iOS targets come later.
kotlin {
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        commonMain.dependencies {
            api(libs.coroutines.core)
            api(libs.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
        }
    }
}

tasks.withType<Test>().configureEach {
    val testdata = rootProject.layout.projectDirectory.dir("testdata")
    inputs.dir(testdata).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("testdata", testdata.asFile.path)
}
