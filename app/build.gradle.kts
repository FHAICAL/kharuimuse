plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Signing stabil hanya dibaca dari environment (GitHub Actions secrets atau
// shell lokal). Keystore dan password tidak pernah masuk repo.
val stableKeystorePath = System.getenv("KHARUIMUSE_KEYSTORE_PATH")
    ?.takeIf { it.isNotBlank() }
val stableKeystorePassword = System.getenv("KHARUIMUSE_KEYSTORE_PASSWORD")
val stableKeyAlias = System.getenv("KHARUIMUSE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    ?: "kharuimuse"
val stableKeyPassword = System.getenv("KHARUIMUSE_KEY_PASSWORD")
    ?: stableKeystorePassword
val hasStableSigning = stableKeystorePath != null && stableKeystorePassword != null

android {
    namespace = "id.kharui.musemulti"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.kharui.musemulti"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "2.2.1"
        manifestPlaceholders["appLabel"] = "KharuiMuse"
        buildConfigField("String", "UPDATE_RELEASE_TAG", "\"build-terbaru\"")
        buildConfigField("String", "UPDATE_ASSET_NAME", "\"KharuiMuse.apk\"")
        buildConfigField(
            "String",
            "UPDATE_RELEASE_URL",
            "\"https://github.com/FHAICAL/kharuimuse/releases/tag/build-terbaru\"",
        )
    }

    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = file(stableKeystorePath!!)
                storePassword = stableKeystorePassword
                keyAlias = stableKeyAlias
                keyPassword = stableKeyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // APK migrasi berdampingan dengan instalasi lama yang signing key-nya
        // sudah tidak tersedia. Package berbeda => data/sesi terpisah dan
        // pengguna login ulang; aplikasi lama tidak disentuh.
        create("sidebyside") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".v22"
            manifestPlaceholders["appLabel"] = "KharuiMuse 2.2"
            buildConfigField("String", "UPDATE_RELEASE_TAG", "\"build-sidebyside\"")
            buildConfigField(
                "String",
                "UPDATE_ASSET_NAME",
                "\"KharuiMuse-2.2.1-sidebyside.apk\"",
            )
            buildConfigField(
                "String",
                "UPDATE_RELEASE_URL",
                "\"https://github.com/FHAICAL/kharuimuse/releases/tag/build-sidebyside\"",
            )
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.wireguard.tunnel)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.work.runtime.ktx)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
