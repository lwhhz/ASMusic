import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.kyant.backdrop.catalog"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.asmusic.app"
        minSdk = 23
        targetSdk = 37
        versionCode = 84
        versionName = "1.4.0-pre.3"
        androidResources.localeFilters += arrayOf("en")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Signing material is NOT part of the repository: put the keystore in
    // keys/appstore-release.jks (gitignored) and the passwords in local.properties
    // (also gitignored) or in the matching environment variables.
    signingConfigs {
        create("release") {
            val localProps = Properties().apply {
                val file = rootProject.file("local.properties")
                if (file.exists()) file.inputStream().use { load(it) }
            }
            val store = rootProject.file("keys/appstore-release.jks")
            if (store.exists()) {
                storeFile = store
                storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")
                    ?: System.getenv("RELEASE_STORE_PASSWORD").orEmpty()
                keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")
                    ?: System.getenv("RELEASE_KEY_ALIAS") ?: "appstore"
                keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")
                    ?: System.getenv("RELEASE_KEY_PASSWORD").orEmpty()
            }
        }
    }

    buildTypes {
        release {
            // Rhino is protected by explicit keep rules in proguard-rules.pro; R8
            // removes the unused App Store demo/catalog and shrinks resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (rootProject.file("keys/appstore-release.jks").exists()) {
                signingConfigs.getByName("release")
            } else null
            vcsInfo.include = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += arrayOf(
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "kotlin/**",
                "META-INF/*.version",
                "META-INF/**/LICENSE.txt"
            )
        }
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            // 必须是 true：Node 是以**子进程**方式跑的（exec libnode_exec.so），
            // 只有解压到 nativeLibraryDir 才能执行。改成 false 会变成直接从 APK 映射，
            // 目录里没有文件，JS 音源整体失效（实测 4 项自检失败）。
            // 16 KB 页兼容靠 ELF 段对齐保证，见 scripts/align-elf-16kb.py。
            useLegacyPackaging = true
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    // 阶段 4 回归用的黑盒 UI 测试（Apache-2.0，AndroidX）。选 UiAutomator 而不是
    // compose ui-test：本项目是 Compose Multiplatform，版本对齐成本高，且回归场景
    // 本来就是"像用户一样点按"，黑盒更贴近真机验证。
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(project(":app"))

    // Netease API proxy client + QR/Cookie login
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Local QR encoding for direct logins (no server-side qrcode module needed)
    implementation("com.google.zxing:core:3.5.3")
    // Real audio playback (media3-common comes transitively via exoplayer)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
    implementation("androidx.media3:media3-database:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    // Importable JS music-source plugins
    implementation("org.mozilla:rhino:1.7.15")
}
