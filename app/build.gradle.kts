plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "io.github.zhengziyi0117.termkite"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.zhengziyi0117.termkite"
        minSdk = 26
        targetSdk = 35
        versionCode = 323
        versionName = "3.11.2"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debug")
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

    lint {
        disable += "NullSafeMutableLiveData"
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    // Pin Material 3 1.5.0-alpha08 (Kotlin 2.0/2.1 compatible) for official M3 Expressive
    // LoadingIndicator, LinearWavyProgressIndicator, and PullToRefreshDefaults.LoadingIndicator
    implementation("androidx.compose.material3:material3:1.5.0-alpha08")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Mature GFM Markdown renderer (JetBrains markdown AST), syntax highlighting, Coil 3, and Zoomable
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.35.0")
    implementation("com.mikepenz:multiplatform-markdown-renderer-code:0.35.0")
    implementation("com.mikepenz:multiplatform-markdown-renderer-coil3:0.35.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.1.0")
    implementation("net.engawapg.lib:zoomable:2.8.0")

    // Rosemoe Sora Editor (VS Code-grade mobile code viewer & editor), Compose Shimmer, and native JLaTeXMath
    implementation("io.github.rosemoe:editor:0.23.7")
    implementation("com.valentinilk.shimmer:compose-shimmer:1.3.3")
    implementation("ru.noties:jlatexmath-android:0.2.0")

    // Official AndroidX WebKit for WebViewAssetLoader (sandboxed offline Mermaid rendering)
    implementation("androidx.webkit:webkit:1.12.1")

    // Unit testing for state machines, storage safety, editor retries & routing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
