import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    // Android Lint on this module: catches APIs missing on the app's minSdk, since the JVM code runs on Android too.
    alias(libs.plugins.android.lint)
}

// Shared by the Android app (JVM) and the web app (JavaScript), so both apply the same list rules and data format.
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    js {
        outputModuleName.set("shopsync-domain")
        nodejs()
        useEsModules()
        binaries.library()
        generateTypeScriptDefinitions()
    }
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
    sourceSets {
        commonTest.dependencies {
            implementation(libs.kotlin.test.multiplatform)
        }
    }
}
