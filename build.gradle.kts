import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jlleitschuh.gradle.ktlint.KtlintExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ktlint) apply false
}

rootProject.plugins.withType<YarnPlugin>().configureEach {
    rootProject.extensions.configure<YarnRootExtension> {
        // Midlertidig retting for GHSA-5c6j-r48x-rmvq, GHSA-qj8w-gfj5-8c6v og GHSA-m5mm-p8h7-m29v.
        // Fjern når Kotlin/Mocha selv velger serialize-javascript >= 7.1.3 uten denne overstyringen.
        resolution("**/serialize-javascript", "7.1.3")
    }
}

allprojects {
    group = "no.nav.sosialhjelp"
    version = properties["version"] ?: "local-build"

    repositories {
        mavenCentral()
        maven {
            url = uri("https://maven.pkg.github.com/navikt/*")
            credentials {
                username = providers.gradleProperty("githubUser").orNull
                password = providers.gradleProperty("githubPassword").orNull
            }
        }
    }
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")

    extensions.configure<KtlintExtension> {
        version.set("1.8.0")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        testLogging {
            events = setOf(TestLogEvent.SKIPPED, TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
            showCauses = true
            showExceptions = true
            showStackTraces = true
        }
    }
}
