import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val releaseStoreFilePath = providers.environmentVariable("FLOWBRIDGE_RELEASE_STORE_FILE").orNull?.trim().orEmpty()
val releaseStorePassword = providers.environmentVariable("FLOWBRIDGE_RELEASE_STORE_PASSWORD").orNull.orEmpty()
val releaseKeyAlias = providers.environmentVariable("FLOWBRIDGE_RELEASE_KEY_ALIAS").orNull?.trim().orEmpty()
val releaseKeyPassword = providers.environmentVariable("FLOWBRIDGE_RELEASE_KEY_PASSWORD").orNull.orEmpty()

val missingReleaseSigningVars = buildList {
    if (releaseStoreFilePath.isEmpty()) add("FLOWBRIDGE_RELEASE_STORE_FILE")
    if (releaseStorePassword.isEmpty()) add("FLOWBRIDGE_RELEASE_STORE_PASSWORD")
    if (releaseKeyAlias.isEmpty()) add("FLOWBRIDGE_RELEASE_KEY_ALIAS")
    if (releaseKeyPassword.isEmpty()) add("FLOWBRIDGE_RELEASE_KEY_PASSWORD")
}
val hasReleaseSigningEnv = missingReleaseSigningVars.isEmpty()
val releaseStoreFile = if (releaseStoreFilePath.isNotEmpty()) file(releaseStoreFilePath) else null
val hasValidReleaseKeystore = hasReleaseSigningEnv && (releaseStoreFile?.isFile == true)

android {
    namespace = "com.flowbridge.companion"
    compileSdk = 36

    defaultConfig {
        // Must match :wear applicationId for Wear OS Data Layer communication.
        applicationId = "com.flowbridge.companion"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0-beta.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasValidReleaseKeystore) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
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
                "proguard-rules.pro",
            )
            if (hasValidReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Fail loudly on release packaging tasks if signing credentials are missing or invalid.
// Never fall back to debug signing.
tasks.matching { task ->
    task.name == "assembleRelease" ||
        task.name == "packageRelease" ||
        task.name == "bundleRelease" ||
        task.name == "validateSigningRelease"
}.configureEach {
    val missingVars = missingReleaseSigningVars
    val storeConfigured = releaseStoreFilePath.isNotEmpty()
    val storeExists = releaseStoreFile?.isFile == true
    doFirst {
        if (missingVars.isNotEmpty()) {
            throw GradleException(
                "Release signing is not configured. Missing environment variable(s): " +
                    missingVars.joinToString(", ") +
                    ". Fallback to debug signing is disabled.",
            )
        }
        if (storeConfigured && !storeExists) {
            throw GradleException(
                "FLOWBRIDGE_RELEASE_STORE_FILE does not point to an existing file. " +
                    "Fallback to debug signing is disabled.",
            )
        }
    }
}

dependencies {
    implementation(project(":shared"))

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.play.services.wearable)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
