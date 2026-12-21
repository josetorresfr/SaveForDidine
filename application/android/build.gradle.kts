buildscript {
    // The Android plugin brings its own Kotlin; this sets the version
    dependencies { classpath(libs.kotlin.gradle) }
}

plugins {
    alias(libs.plugins.android) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
}
