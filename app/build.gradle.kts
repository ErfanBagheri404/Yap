plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Injected by CI from repository variables; local builds can set YAP_BASE_URL or
// put it in ~/.gradle/gradle.properties. No deployment URL lives in this repo.
val yapBaseUrl = providers.gradleProperty("YAP_BASE_URL")
    .orElse(providers.environmentVariable("YAP_BASE_URL"))
    .getOrElse("http://10.0.2.2:8788")
val yapVersionName = providers.gradleProperty("YAP_VERSION_NAME")
    .orElse(providers.environmentVariable("YAP_VERSION_NAME"))
    .getOrElse("0.1.2")
val yapVersionCode = providers.gradleProperty("YAP_VERSION_CODE")
    .orElse(providers.environmentVariable("YAP_VERSION_CODE"))
    .map(String::toInt)
    .getOrElse(3)
val yapKeystore = providers.environmentVariable("YAP_KEYSTORE_PATH").orNull

android {
    namespace = "com.erfanbagheri.yap"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.erfanbagheri.yap"
        minSdk = 26
        targetSdk = 36
        versionCode = yapVersionCode
        versionName = yapVersionName
    }

    signingConfigs {
        if (!yapKeystore.isNullOrBlank()) {
            create("release") {
                storeFile = file(yapKeystore)
                storePassword = providers.environmentVariable("YAP_STORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("YAP_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("YAP_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"$yapBaseUrl\"")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "BASE_URL", "\"$yapBaseUrl\"")
            signingConfig = signingConfigs.findByName("release")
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
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "DebugProbesKt.bin",
            "kotlin-tooling-metadata.json",
        )
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.haze)
    implementation(libs.okhttp)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
}
