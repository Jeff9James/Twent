import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.kotlin.ksp)
    id("io.objectbox")
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(FileInputStream(localPropertiesFile))
}

android {
    namespace = "com.twent"
    compileSdk = 36

    kapt {
        includeCompileClasspath = false
        correctErrorTypes = true
    }

    signingConfigs {
        val releaseKeystorePath = localProperties.getProperty("RELEASE_STORE_FILE")
        val releaseStorePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
        val releaseKeyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
        val releaseKeyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")

        if (releaseKeystorePath != null &&
            releaseStorePassword != null &&
            releaseKeyAlias != null &&
            releaseKeyPassword != null &&
            File(projectDir, releaseKeystorePath).exists()
        ) {
            create("release") {
                storeFile = File(projectDir, releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    defaultConfig {
        applicationId = "com.twent"
        minSdk = 26
        targetSdk = 36
        versionCode = 63
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        ndk {
            // Explicitly specify the ABIs to support. This ensures that native libraries
            // for both 32-bit and 64-bit ARM devices are included in the APK,
            // resolving conflicts between dependencies with different native library sets.
            abiFilters.addAll(listOf("arm64-v8a"))
        }

        externalNativeBuild {
            cmake {
                cppFlags("-std=c++17")
                arguments += listOf("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }

        buildConfigField("String", "GITHUB_CLIENT_ID", "\"${localProperties.getProperty("GITHUB_CLIENT_ID")}\"")
        buildConfigField("String", "GITHUB_CLIENT_SECRET", "\"${localProperties.getProperty("GITHUB_CLIENT_SECRET")}\"")
        buildConfigField("boolean", "ENABLE_LOGGING", "true")
        buildConfigField("boolean", "SPEAK_INSTRUCTIONS", "true")
        buildConfigField("String", "SUPABASE_URL", "\"https://cadlhnfgxvyzfddmchxw.supabase.co\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImNhZGxobmZneHZ5emZkZG1jaHh3Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODMzMjE5MjAsImV4cCI6MjA5ODg5NzkyMH0.P4cZvE4xwSJr-Km1_e4K8UPPI5qa2Cmfz-g1ietgnq8\"")
    }

    buildTypes {
        val releaseSigningConfig = signingConfigs.findByName("release")

        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
        debug {
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
        }
        create("nightly") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    applicationVariants.all {
        if (buildType.name == "nightly") {
            outputs.all {
                val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
                output.outputFileName = "app-nightly.apk"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {

        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libtn_security.so"
            pickFirsts += "**/libggml*.so"
            pickFirsts += "**/libllama*.so"
            pickFirsts += "**/*.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/LICENSE-EPL-1.0.txt"
            excludes += "LICENSE-EPL-1.0.txt"
            excludes += "/META-INF/LICENSE-EDL-1.0.txt"
            excludes += "LICENSE-EDL-1.0.txt"

            // Resolve merge conflicts for document libraries
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE"
            excludes += "/META-INF/LICENSE.txt"
            excludes += "/META-INF/license.txt"
            excludes += "/META-INF/NOTICE"
            excludes += "/META-INF/NOTICE.txt"
            excludes += "/META-INF/notice.txt"
            excludes += "/META-INF/ASL2.0"
            excludes += "/META-INF/*.SF"
            excludes += "/META-INF/*.DSA"
            excludes += "/META-INF/*.RSA"
            excludes += "/META-INF/*.kotlin_module"
            excludes += "META-INF/versions/9/module-info.class"

            // Fix for duplicate Netty files
            excludes += "META-INF/io.netty.versions.properties"
            excludes += "META-INF/INDEX.LIST"

            // Fix for any other potential duplicate files
            pickFirsts += "**/*.so"
        }
    }
//    aaptOptions {
//        noCompress += "tflite"
//    }
}

dependencies {
    implementation("com.github.jelmerk:hnswlib-core:1.2.1")
    // DragonBones module removed - no longer needed
    implementation(project(":terminal"))
    implementation(project(":mnn"))
    implementation(project(":llama"))
    implementation(project(":showerclient"))
    implementation(libs.androidx.ui.graphics.android)
    implementation(files("libs\\ffmpegkit.jar"))
    implementation(files("libs/gguf_lib-release.aar"))
    // implementation(files("libs/ai_sherpa-release.aar")) // deferred: AAR kotlin_module 2.2.0 vs project 1.9.0 — wire after Kotlin upgrade
    implementation(files("libs/ai_sd-release.aar"))
    implementation(files("libs/tn_security-release.aar"))
    implementation(files("libs\\arsc.jar"))
    implementation(libs.androidx.runtime.android)
    implementation(libs.androidx.ui.text.android)
    implementation(libs.androidx.animation.android)
    implementation(libs.androidx.ui.android)
    implementation(libs.androidx.activity.ktx)

    // Chrome Custom Tabs for OAuth sign-in
    implementation("androidx.browser:browser:1.7.0")

    // Desugaring support for modern Java APIs on older Android
    coreLibraryDesugaring(libs.desugar.jdk)

    // ML Kit - latin text recognition (OCR for screenshots/attachments/docs)
    implementation(libs.mlkit.text.recognition)

    implementation(libs.zxing.core)

    // diff
    implementation(libs.java.diff.utils)

    // APKparseand
    implementation(libs.android.apksig) // APKsignaturetool
    implementation(libs.apk.parser) // used forparseandprocessAndroidManifest.xml
    implementation(libs.sable.axml) // used forAndroidintoXML
    implementation(libs.zipalign.java) // used forprocessZIPfilepair

    // ZIPprocess - used forAPKdecompressand
    implementation(libs.commons.compress)
    implementation(libs.commons.io) // addApache Commons IO

    // imageprocess (Coil - Glide unused, removed)

    // XMLprocess
    implementation(libs.androidx.core.ktx)

    // Add missing SVG support
    implementation(libs.androidsvg)

    // Add missing GIF support for Markwon
    implementation(libs.android.gif)

    // Image Cropper for background image cropping
    implementation(libs.image.cropper)

    // ExoPlayer for video background
    implementation(libs.exoplayer)
    implementation(libs.exoplayer.core)
    implementation(libs.exoplayer.ui)

    // Material 3 Window Size Class
    implementation(libs.material3.window)

    // Window metrics library for foldables and adaptive layouts
    implementation(libs.window)

    // Document conversion libraries
    implementation(libs.itextg)
    implementation(libs.pdfbox)
    implementation(libs.zip4j)

    // image
    implementation(libs.coil)
    implementation(libs.coil.compose)

    // LaTeX rendering libraries
    implementation(libs.jlatexmath)
    implementation(libs.renderx) // RenderX library for LaTeX rendering

    // Base Android dependencies
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.lifecycle.runtime.ktx)

    // Kotlin Serialization
    implementation(libs.kotlinx.serialization)

    // UUID dependencies
    implementation(libs.uuid)

    // Gson for JSON parsing
    implementation(libs.gson)

    // HJSON dependency for human-friendly JSON parsing
    implementation(libs.hjson)

    // Chinese - Jieba Android
    implementation(libs.jieba)

    //  - levelactuallynow，Android
    implementation(libs.hnswlib.core)
    implementation(libs.hnswlib.utils)

    // Local text embeddings via ONNX (MediaPipe tasks-text unused, removed)

    // ONNX Runtime for Android - supportmorelargemanyEmbeddingmodel
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    // Room database
    implementation(libs.room.runtime)
    implementation(libs.room.ktx) // Kotlinextensionandcoroutinesupport
    ksp(libs.room.compiler) // usingkspkapt

    // ObjectBox - processor is handled by the objectbox plugin
    implementation(libs.objectbox.kotlin)
    implementation(libs.commons.compress.v2)
    implementation(libs.junrar)

    // Compose dependencies - use BOM for version consistency
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    // Use BOM version for all Compose dependencies
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.animation)
    implementation(libs.compose.animation.core)

    // Navigation Compose
    implementation(libs.navigation.compose)

    // Shizuku: ADB-level shell channel for faster agent UI automation
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    // WorkManager for scheduled workflows
    implementation(libs.work.runtime.ktx)

    // Network dependencies
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.jsoup)

    // DataStore dependencies
    implementation(libs.datastore.preferences)
    implementation(libs.datastore.preferences.core)

    // Debug dependencies
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    // Test dependencies
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))

    // Apache POI - for Document processing (DOC, DOCX, etc.)
    implementation(libs.poi)
    implementation(libs.poi.ooxml)
    implementation(libs.poi.scratchpad)

    // Kotlin logging
    implementation(libs.kotlin.logging)
    implementation(libs.slf4j.api)
    implementation(libs.slf4j.simple)

    // Color picker for theme customization
    implementation(libs.colorpicker)

    // NanoHTTPD for local web server
    implementation(libs.nanohttpd)

    // addtestdependent
    testImplementation(libs.junit)

    // Androidtestdependent
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.ui.test.junit4)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.rules)

    // coroutinetestdependent
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.coroutines.test)

    // test - now mockito new mockk
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    androidTestImplementation(libs.mockito.android)

    // // newtestdependent - mockk and kotlin-test
    // testImplementation(libs.mockk)
    // testImplementation(libs.ktor.server.test.host)
    // testImplementation(libs.kotlinx.coroutines.debug)
    // androidTestImplementation(libs.mockk)

    implementation(libs.reorderable)

    // Swipe to reveal actions
    implementation(libs.swipe)

    // Coroutine
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // MCP Kotlin SDK with version compatibility fix
    implementation("io.modelcontextprotocol.sdk:mcp:0.7.0") {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-serialization-json")
        exclude(group = "io.ktor", module = "ktor-client-core")
        exclude(group = "io.ktor", module = "ktor-client-cio")
        exclude(group = "io.ktor", module = "ktor-serialization-kotlinx-json")
    }

    // usingversion
    configurations.all {
        resolutionStrategy {
            force("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            force("io.ktor:ktor-client-core:2.3.5")
            force("io.ktor:ktor-client-cio:2.3.5")
            force("io.ktor:ktor-serialization-kotlinx-json:2.3.5")
            force("org.jetbrains.kotlin:kotlin-bom:2.3.20")
            force("org.jetbrains.kotlin:kotlin-stdlib:2.3.20")
            force("org.jetbrains.kotlin:kotlin-stdlib-common:2.3.20")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.3.20")
            force("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.3.20")
            force("org.jetbrains.kotlin:kotlin-reflect:2.3.20")
            // Force BouncyCastle to use jdk18on version to avoid duplicate classes
            force("org.bouncycastle:bcprov-jdk18on:1.78")
        }
    }

    // Exclude bcprov-jdk15to18 from all configurations to avoid duplicate classes
    configurations.all {
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    }

    // Credential Manager — Restore Credentials (Play Zero-Tap Sign-In requirement, Apr 2027)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)

    // Security
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // BouncyCastle - explicitly include jdk18on version to avoid conflicts
    implementation("org.bouncycastle:bcprov-jdk18on:1.78")

    // Retrofit
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-moshi:2.9.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.11.0")


    // Accompanist
    implementation("com.google.accompanist:accompanist-systemuicontroller:0.32.0")

    // Glance for Widgets (Compose for Widgets)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    // UI Automator for accessibility-based automation
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
