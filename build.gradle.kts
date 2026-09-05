buildscript {
    val objectboxVersion by extra("4.3.1")
    val atomicfuVersion by extra("0.27.0")
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("io.objectbox:objectbox-gradle-plugin:$objectboxVersion")
        // KAPT compiler daemon reads from the buildscript classloader (Kotlin 2.3
        // split kotlin.concurrent.atomics out of stdlib into atomicfu).
        classpath("org.jetbrains.kotlinx:atomicfu:$atomicfuVersion")
    }
}

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.kapt) apply false
    alias(libs.plugins.kotlin.ksp) apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.buildDir)
}