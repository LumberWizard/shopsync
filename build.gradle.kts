import com.diffplug.gradle.spotless.SpotlessExtension
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootEnvSpec

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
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

// Node.js and Yarn come from the repositories declared in settings.gradle.kts, not ones the plugin adds itself.
allprojects {
    plugins.withType<NodeJsRootPlugin> { the<NodeJsEnvSpec>().downloadBaseUrl.set(null as String?) }
    plugins.withType<NodeJsPlugin> { the<NodeJsEnvSpec>().downloadBaseUrl.set(null as String?) }
    plugins.withType<YarnPlugin> { rootProject.the<YarnRootEnvSpec>().downloadBaseUrl.set(null as String?) }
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

    // `check` runs every detekt analysis: per source set (multiplatform) and with type resolution, not just the
    // plain task, which only sees the default source folders.
    tasks.matching { it.name == "check" }.configureEach { dependsOn(tasks.withType<Detekt>()) }

    dependencies {
        "detektPlugins"(rootProject.libs.compose.rules.detekt)
    }
}
