import com.diffplug.gradle.spotless.SpotlessExtension
import dev.detekt.gradle.extensions.DetektExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.spotless)
}

val ktlintVersion: String = libs.versions.ktlint.get()

// Spotless doesn't apply .editorconfig to ktlint on its own, so pass the Kotlin section's settings explicitly.
// .editorconfig stays the single source of truth for both the IDE and the build.
val ktlintSettings: Map<String, String> =
    rootProject
        .file(".editorconfig")
        .readLines()
        .dropWhile { it.trim() != "[*.{kt,kts}]" }
        .drop(1)
        .takeWhile { !it.trim().startsWith("[") }
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
        .associate { line -> line.substringBefore("=").trim() to line.substringAfter("=").trim() }

// Root-level files: Gradle scripts, docs and workflow YAML.
spotless {
    kotlinGradle {
        target("*.gradle.kts")
        ktlint(ktlintVersion).editorConfigOverride(ktlintSettings)
    }
    format("misc") {
        target("*.md", "docs/**/*.md", ".gitignore", ".editorconfig", ".github/**/*.yml", "config/**/*.yml")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

subprojects {
    apply(plugin = "com.diffplug.spotless")
    apply(plugin = "dev.detekt")

    extensions.configure<SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(ktlintVersion).editorConfigOverride(ktlintSettings)
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(ktlintVersion).editorConfigOverride(ktlintSettings)
        }
    }

    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        parallel.set(true)
    }

    dependencies {
        "detektPlugins"(rootProject.libs.compose.rules.detekt)
    }
}
