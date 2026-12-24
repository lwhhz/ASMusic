import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.ktlint)
}

kotlin {
    android {
        minSdk = 21
        compileSdk = 37
        buildToolsVersion = "37.0.0"
        namespace = "com.kyant.backdrop"
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    applyDefaultHierarchyTemplate()

    // 仅保留 Android 目标；原 skikoMain 多平台实现保留在仓库中但不再参与构建。
    sourceSets {
        val commonMain = getByName("commonMain") {
            dependencies {
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.ui.graphics)
                implementation(libs.kyant.shapes)
                implementation("org.jetbrains:annotations:26.1.0")
            }
        }
    }
}

// The catalog app consumes this module as a local :backdrop project dependency.
// Maven Central publishing was removed from this fork; upstream coordinates:
// io.github.kyant0:backdrop:2.0.1 (Apache-2.0, https://github.com/Kyant0/AndroidLiquidGlass)

ktlint {
    version.set("1.8.0")
    android.set(true)
    baseline.set(file("ktlint-baseline.xml"))
}