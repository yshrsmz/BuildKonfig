package com.codingfeline.buildkonfig.gradle

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BuildKonfigPluginKotlinDSLKonfigsTest : BaseGradlePluginTest() {

    override val buildFileName: String = "build.gradle.kts"

    private val buildFileHeader = buildFileHeaderKts("kotlin-multiplatform")

    private fun konfigsScript(apiConfigVisibility: String) = """
        |import com.codingfeline.buildkonfig.compiler.FieldSpec.Type
        |import com.codingfeline.buildkonfig.gradle.Visibility
        |
        |$buildFileHeader
        |
        |kotlin {
        |    jvm()
        |}
        |
        |buildkonfig {
        |    packageName = "com.sample"
        |
        |    konfigs {
        |        register("ApiConfig") {
        |            visibility = Visibility.$apiConfigVisibility
        |            defaultConfigs {
        |                buildConfigField(Type.STRING, "baseUrl", "https://example.com")
        |            }
        |        }
        |        register("ApiSecrets") {
        |            packageName = "com.sample.secrets"
        |            defaultConfigs {
        |                buildConfigField(Type.STRING, "clientId", "common")
        |            }
        |            targetConfigs {
        |                create("jvm") {
        |                    buildConfigField(Type.STRING, "clientId", "jvm")
        |                }
        |            }
        |        }
        |    }
        |}
    """.trimMargin()

    @Test
    fun `konfigs registered from the Kotlin DSL work with the configuration cache`() {
        buildFile.writeText(konfigsScript(apiConfigVisibility = "INTERNAL"))

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments(configurationCacheArgs())
            .build()
            .assertBuildSuccessful()

        val reused = gradleRunner(projectDir)
            .withArguments(configurationCacheArgs())
            .build()
            .assertBuildSuccessful()
        assertThat(reused.output).contains("Configuration cache entry reused")

        buildFile.writeText(konfigsScript(apiConfigVisibility = "PUBLIC"))

        val changed = gradleRunner(projectDir)
            .withArguments(configurationCacheArgs())
            .build()
            .assertBuildSuccessful()
        // A visibility change invalidates the cache entry.
        assertThat(changed.output).doesNotContain("Configuration cache entry reused")
        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").readText())
            .contains("public object ApiConfig")
        assertThat(
            buildKonfigFile(buildDir, "commonMain", "com.sample.secrets", objectName = "ApiSecrets").readText()
        ).contains("internal expect object ApiSecrets")
        assertThat(
            buildKonfigFile(buildDir, "jvmMain", "com.sample.secrets", objectName = "ApiSecrets").readText()
        ).contains("actual val clientId: String = \"jvm\"")
    }
}
