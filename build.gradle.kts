buildscript {
    dependencies {
        // AGP 9.5.3 bundles Kotlin 2.2.10, which cannot read LiteRT-LM's Kotlin 2.4 metadata.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
