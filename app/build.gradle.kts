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
        namespace = "com.kyant.backdrop.catalog.common"
        androidResources.enable = true
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    applyDefaultHierarchyTemplate()

    // 本仓库只发布 Android 应用：仅保留 Android 目标，避免每次构建配置
    // desktop/iOS/wasm target，缩短配置与 IDE 同步时间。原多平台源码目录
    // （skikoMain/desktopMain/iosMain）保留在仓库中但不再参与构建。
    sourceSets {
        val commonMain = getByName("commonMain") {
            dependencies {
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.ui.graphics)
                implementation(libs.compose.resources)
                implementation(libs.compose.material.ripple)
                implementation(libs.kyant.shapes)
                implementation("dev.chrisbanes.haze:haze:2.1.0")
                implementation("dev.chrisbanes.haze:haze-blur:2.1.0")
                implementation(project(":backdrop"))
            }
        }

        val androidMain = getByName("androidMain") {
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation("androidx.webkit:webkit:1.12.1")
            }
        }
    }

    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xlambdas=class"
        )
    }
}

ktlint {
    version.set("1.8.0")
    android.set(true)
    baseline.set(file("ktlint-baseline.xml"))
}