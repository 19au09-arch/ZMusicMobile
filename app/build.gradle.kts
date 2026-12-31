import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) {
        propsFile.inputStream().use { load(it) }
    }
}

fun signingProp(envKey: String, propKey: String): String? {
    return System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
}

val isReleaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("release", ignoreCase = true)
}

android {
    namespace = "com.zmusic.mobile"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.zmusic.mobile"
        minSdk = 26
        targetSdk = 35
        versionCode = 27
        versionName = "4.4.8"
        // Только нужные локали: меньше ресурсов в APK и быстрее старт
        resourceConfigurations += listOf("ru", "en")
        // Только реальные ARM ABI устройств (без x86/x86_64 эмуляторных .so)
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            val storePath = signingProp("ZMUSIC_STORE_FILE", "zmusic.storeFile") ?: "zmusic-release.jks"
            val ksFile = file(storePath)
            val storePass = signingProp("ZMUSIC_STORE_PASS", "zmusic.storePassword")
            val alias = signingProp("ZMUSIC_KEY_ALIAS", "zmusic.keyAlias") ?: "zmusic_release"
            val keyPass = signingProp("ZMUSIC_KEY_PASS", "zmusic.keyPassword")
            if (ksFile.exists() && storePass != null && keyPass != null) {
                storeFile = ksFile
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Собственный релизный сертификат (без захардкоженных паролей и без debug-ключа)
            val hasReleaseSigning = signingConfigs.getByName("release").storeFile != null
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else if (isReleaseTaskRequested) {
                throw GradleException(
                    "Release signing credentials missing: set ZMUSIC_STORE_PASS & ZMUSIC_KEY_PASS env vars or create keystore.properties (see keystore.properties.example)"
                )
            }
        }
        debug {
            applicationIdSuffix = ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Вместо тяжёлого material-icons-extended (~11.5 МБ DEX) — core + только 37 используемых иконок в исходниках
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("androidx.webkit:webkit:1.12.1")
    // Устанавливает Baseline Profiles Compose/Media3 при установке APK: AOT-компиляция горячего кода,
    // старт и прокрутка до ~30% быстрее, особенно на старых телефонах
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    testImplementation("junit:junit:4.13.2")
}
