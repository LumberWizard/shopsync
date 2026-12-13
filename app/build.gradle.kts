plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    // Reads app/src/<buildType>/google-services.json, written by CI from secrets (see docs/SETUP.md).
    alias(libs.plugins.google.services)
}

val devWebHost = "shopsync-dev.web.app"
val prodWebHost = "shopsync-prod-9e792.web.app"

android {
    namespace = "io.github.lumberwizard.shopsync"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.lumberwizard.shopsync"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        // A fixed, committed debug key: every CI debug APK installs over the previous one, keeping the
        // anonymous sign-in. Not secret; release builds use the owner's key.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // The web app's host: invite links point there, and verified App Links bring them back into the app.
    // Debug builds talk to the dev Firebase project, release builds to prod.
    buildTypes {
        debug {
            buildConfigField("String", "WEB_HOST", "\"$devWebHost\"")
            manifestPlaceholders["webHost"] = devWebHost
        }
        release {
            buildConfigField("String", "WEB_HOST", "\"$prodWebHost\"")
            manifestPlaceholders["webHost"] = prodWebHost
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    lint {
        // Every check on, every warning fails the build (missing Hebrew strings included).
        checkAllWarnings = true
        warningsAsErrors = true
        abortOnError = true
        // Also lint :domain (it applies com.android.lint), with the app's minSdk.
        checkDependencies = true
        // New library versions are handled by Dependabot PRs, not by failing unrelated builds.
        disable +=
            setOf(
                "GradleDependency",
                "NewerVersionAvailable",
                "AndroidGradlePluginVersion",
                // Off by default; it flags gRPC (under Firestore) for JNDI DNS code that never runs on Android, and
                // lint.xml ignores don't reach jars in the Gradle cache. Our own code compiles against android.jar.
                "InvalidPackage",
                // Fetches assetlinks.json from the live site, so it fails before the first Hosting deploy and for
                // prod until the release key exists. The Firebase workflow publishes the file; a phone verifies it.
                "AppLinksAutoVerify",
            )
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":domain"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    coreLibraryDesugaring(libs.android.desugarJdkLibs)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
