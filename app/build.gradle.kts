import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val stableVersionProps = Properties().apply {
    val vf = rootProject.file("version.properties")
    if (vf.exists()) {
        vf.inputStream().use { load(it) }
    }
}
val stableVersionCode = stableVersionProps.getProperty("VERSION_CODE")?.toIntOrNull() ?: 1
val stableVersionName = stableVersionProps.getProperty("VERSION_NAME") ?: "1.0.0"

// Strictly isolated Nightly version file (zero fallback to version.properties)
val nightlyVersionProps = Properties().apply {
    val vf = rootProject.file("version.nightly.properties")
    if (vf.exists()) {
        vf.inputStream().use { load(it) }
    }
}
val nightlyVersionCode = nightlyVersionProps.getProperty("VERSION_CODE")?.toIntOrNull() ?: 1
val nightlyVersionName = nightlyVersionProps.getProperty("VERSION_NAME") ?: "1.0.0-nightly.1"

android {
    namespace = "com.obitoabyss.reanimex"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.obitoabyss.reanimex"
        minSdk = 26
        targetSdk = 35
        versionCode = stableVersionCode
        versionName = stableVersionName
        resourceConfigurations += listOf("en")

        val ghRepoId = (System.getenv("GITHUB_REPOSITORY_ID") ?: "").trim()
        val ghRepo = (System.getenv("GITHUB_REPOSITORY") ?: "").trim().ifBlank { "ObitoAbyss/Re-Anime-X" }
        buildConfigField("String", "GITHUB_REPO_ID", "\"$ghRepoId\"")
        buildConfigField("String", "GITHUB_REPO", "\"$ghRepo\"")
        buildConfigField("String", "STABLE_REPO", "\"ObitoAbyss/Re-Anime-X\"")
        buildConfigField("String", "NIGHTLY_REPO", "\"ObitoAbyss/Re-Anime-X-Nightly\"")
    }

    flavorDimensions += "channel"
    productFlavors {
        create("stable") {
            dimension = "channel"
            versionCode = stableVersionCode
            versionName = stableVersionName
            buildConfigField("Boolean", "IS_NIGHTLY", "false")
        }
        create("nightly") {
            dimension = "channel"
            applicationIdSuffix = ".nightly"
            versionCode = nightlyVersionCode
            versionName = nightlyVersionName
            buildConfigField("Boolean", "IS_NIGHTLY", "true")
        }
    }

    val abiMode = (project.findProperty("abiMode") as? String)?.trim().orEmpty()
    splits {
        abi {
            isEnable = true
            reset()
            if (abiMode == "arm64_only") {
                include("arm64-v8a")
                isUniversalApk = false
            } else {
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = true
            }
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE")
            val ksPass = System.getenv("KEYSTORE_PASSWORD")
            val kAlias = System.getenv("KEY_ALIAS")
            val kPass = System.getenv("KEY_PASSWORD")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = kAlias
                keyPassword = kPass
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val relSigning = signingConfigs.getByName("release")
            signingConfig = if (relSigning.storeFile != null) relSigning else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/**/LICENSE*",
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "META-INF/native-image/**",
                "META-INF/rxjava.properties",
                "DebugProbesKt.bin",
                "kotlin/**",
                "kotlin-tooling-metadata.json"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("dev.chrisbanes.haze:haze:1.5.4")

    implementation("androidx.webkit:webkit:1.12.1")
    implementation("dev.jdtech.mpv:libmpv:0.5.1")
    implementation("androidx.browser:browser:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jsoup:jsoup:1.22.1")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-okio:1.7.3")
    implementation("androidx.preference:preference-ktx:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
