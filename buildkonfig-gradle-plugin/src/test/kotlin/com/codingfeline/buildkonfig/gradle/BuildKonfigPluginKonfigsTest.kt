package com.codingfeline.buildkonfig.gradle

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BuildKonfigPluginKonfigsTest : BaseGradlePluginTest() {

    private val buildFileHeader = buildFileHeader("kotlin-multiplatform")

    private val visibilityImport = "import com.codingfeline.buildkonfig.gradle.Visibility"

    private val buildFileKMPConfig = """
        |kotlin {
        |  jvm()
        |  js {
        |    browser()
        |  }
        |  iosX64()
        |}
    """.trimMargin()

    /** For tests whose outcome does not depend on the targets. */
    private val buildFileKMPConfigJvmOnly = """
        |kotlin {
        |  jvm()
        |}
    """.trimMargin()

    private val buildFileKMPConfigWithWasmJs = """
        |kotlin {
        |  jvm()
        |  js {
        |    browser()
        |  }
        |  wasmJs {
        |    browser()
        |  }
        |}
    """.trimMargin()

    @Test
    fun `Registered konfigs are generated next to the top-level object with their own visibility`() {
        buildFile.writeText(
            """
            |$visibilityImport
            |
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   defaultConfigs {
            |       buildConfigField 'STRING', 'version', '1.0'
            |   }
            |
            |   konfigs {
            |       ApiConfig {
            |           visibility = Visibility.PUBLIC
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |       register('ApiSecrets') {
            |           packageName = 'com.sample.secrets'
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'clientId', 'client'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfig
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample").readText()).apply {
            contains("internal object BuildKonfig")
            contains("public val version: String = \"1.0\"")
            doesNotContain("@JsExport")
        }

        // packageName falls back to the top-level one; PUBLIC exposes the object, and a JS
        // target is present, so it is also exported to JS.
        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").readText())
            .apply {
                contains("@JsExport")
                contains("public object ApiConfig")
                contains("public val baseUrl: String = \"https://example.com\"")
                doesNotContain("version")
            }

        // visibility defaults to INTERNAL.
        assertThat(
            buildKonfigFile(buildDir, "commonMain", "com.sample.secrets", objectName = "ApiSecrets").readText()
        ).apply {
            contains("internal object ApiSecrets")
            contains("public val clientId: String = \"client\"")
            doesNotContain("@JsExport")
        }
    }

    @Test
    fun `A common-only object and an expect-actual object share the output source sets and compile`() {
        buildFile.writeText(
            """
            |$visibilityImport
            |
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   konfigs {
            |       ApiConfig {
            |           visibility = Visibility.PUBLIC
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |       ApiSecrets {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'clientId', 'common'
            |           }
            |           targetConfigs {
            |               jvm {
            |                   buildConfigField 'STRING', 'clientId', 'jvm'
            |               }
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfig
            """.trimMargin()
        )
        // Common code that uses both objects, so compiling fails unless every generated
        // file is wired into the right source set.
        projectDir.newFolder("src", "commonMain", "kotlin", "com", "sample")
        projectDir.newFile("src/commonMain/kotlin/com/sample/Usage.kt").writeText(
            """
            |package com.sample
            |
            |fun describe(): String = ApiConfig.baseUrl + ApiSecrets.clientId
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments("compileKotlinJvm", "compileKotlinJs", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").readText())
            .apply {
                contains("public object ApiConfig")
                doesNotContain("expect ")
            }
        assertThat(buildKonfigFile(buildDir, "jvmMain", "com.sample", objectName = "ApiConfig").exists())
            .isFalse()

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiSecrets").readText())
            .contains("internal expect object ApiSecrets")
        assertThat(buildKonfigFile(buildDir, "jvmMain", "com.sample", objectName = "ApiSecrets").readText())
            .contains("actual val clientId: String = \"jvm\"")
        assertThat(buildKonfigFile(buildDir, "jsMain", "com.sample", objectName = "ApiSecrets").readText())
            .contains("actual val clientId: String = \"common\"")
        assertThat(buildKonfigFile(buildDir, "iosX64Main", "com.sample", objectName = "ApiSecrets").readText())
            .contains("actual val clientId: String = \"common\"")
    }

    @Test
    fun `Only konfigs without the top-level DSL generates them without warnings`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   konfigs {
            |       ApiConfig {
            |           packageName = 'com.sample'
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfig
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        val result = gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        assertThat(result.output).doesNotContain("non-flavored defaultConfigs is not provided")
        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample").exists()).isFalse()
        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").exists())
            .isTrue()
    }

    @Test
    fun `A registered konfig without non-flavored defaultConfigs fails the build`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   konfigs {
            |       ApiConfig {
            |           defaultConfigs('dev') {
            |               buildConfigField 'STRING', 'baseUrl', 'https://dev.example.com'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfigJvmOnly
            """.trimMargin()
        )

        val result = gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .buildAndFail()

        assertThat(result.output).contains("BuildKonfig: konfigs 'ApiConfig' has no non-flavored defaultConfigs.")
    }

    @Test
    fun `A konfig name that is not a Kotlin identifier fails the build`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   konfigs {
            |       register('Api-Config') {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfigJvmOnly
            """.trimMargin()
        )

        val result = gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .buildAndFail()

        assertThat(result.output).contains("BuildKonfig: konfigs name 'Api-Config' is not a valid Kotlin identifier.")
    }

    @Test
    fun `Objects whose package-qualified names differ only in case fail before anything is written`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   defaultConfigs {
            |       buildConfigField 'STRING', 'version', '1.0'
            |   }
            |
            |   konfigs {
            |       buildKonfig {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfigJvmOnly
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        val result = gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .buildAndFail()

        assertThat(result.output).contains(
            "BuildKonfig: generated objects must have distinct package-qualified names, ignoring case. " +
                "Colliding: com.sample.BuildKonfig, com.sample.buildKonfig"
        )
        assertThat(buildDir.walk().filter { it.isFile }.toList()).isEmpty()
    }

    @Test
    fun `The selected flavor applies to every object`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   defaultConfigs {
            |       buildConfigField 'STRING', 'env', 'prod'
            |   }
            |   defaultConfigs('dev') {
            |       buildConfigField 'STRING', 'env', 'dev'
            |   }
            |
            |   konfigs {
            |       ApiConfig {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |           defaultConfigs('dev') {
            |               buildConfigField 'STRING', 'baseUrl', 'https://dev.example.com'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfig
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "-Pbuildkonfig.flavor=dev", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample").readText())
            .contains("public val env: String = \"dev\"")
        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").readText())
            .contains("public val baseUrl: String = \"https://dev.example.com\"")
    }

    @Test
    fun `With js and wasmJs targets only the public object is forced into expect-actual`() {
        buildFile.writeText(
            """
            |$visibilityImport
            |
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   konfigs {
            |       ApiConfig {
            |           visibility = Visibility.PUBLIC
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'baseUrl', 'https://example.com'
            |           }
            |       }
            |       ApiSecrets {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'clientId', 'client'
            |           }
            |       }
            |   }
            |}
            |
            |$buildFileKMPConfigWithWasmJs
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiConfig").readText())
            .contains("public expect object ApiConfig")
        assertThat(buildKonfigFile(buildDir, "jsMain", "com.sample", objectName = "ApiConfig").readText())
            .apply {
                contains("@JsExport")
                contains("public actual object ApiConfig")
            }
        assertThat(buildKonfigFile(buildDir, "wasmJsMain", "com.sample", objectName = "ApiConfig").readText())
            .doesNotContain("@JsExport")

        assertThat(buildKonfigFile(buildDir, "commonMain", "com.sample", objectName = "ApiSecrets").readText())
            .apply {
                contains("internal object ApiSecrets")
                doesNotContain("expect ")
            }
        assertThat(buildKonfigFile(buildDir, "jsMain", "com.sample", objectName = "ApiSecrets").exists()).isFalse()
    }

    @Test
    fun `Intermediate source set configs are resolved per object`() {
        buildFile.writeText(
            """
            |$buildFileHeader
            |
            |buildkonfig {
            |   packageName = "com.sample"
            |
            |   konfigs {
            |       IosConfig {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'target', 'common'
            |           }
            |           targetConfigs {
            |               ios {
            |                   buildConfigField 'STRING', 'target', 'ios'
            |               }
            |           }
            |       }
            |       JvmConfig {
            |           defaultConfigs {
            |               buildConfigField 'STRING', 'target', 'common'
            |           }
            |           targetConfigs {
            |               jvm {
            |                   buildConfigField 'STRING', 'target', 'jvm'
            |               }
            |           }
            |       }
            |   }
            |}
            |
            |kotlin {
            |  jvm()
            |  iosX64()
            |  iosArm64()
            |
            |  applyDefaultHierarchyTemplate()
            |}
            """.trimMargin()
        )

        val buildDir = projectDir.buildKonfigDir()

        gradleRunner(projectDir)
            .withArguments("generateBuildKonfig", "--stacktrace")
            .build()
            .assertBuildSuccessful()

        // IosConfig: the ios intermediate source set holds the iOS actual; jvm gets the common values.
        assertThat(buildKonfigFile(buildDir, "iosMain", "com.sample", objectName = "IosConfig").readText())
            .contains("actual val target: String = \"ios\"")
        assertThat(buildKonfigFile(buildDir, "iosX64Main", "com.sample", objectName = "IosConfig").exists())
            .isFalse()
        assertThat(buildKonfigFile(buildDir, "jvmMain", "com.sample", objectName = "IosConfig").readText())
            .contains("actual val target: String = \"common\"")

        // JvmConfig: no iOS config, so each iOS target gets its own actual with the common values.
        assertThat(buildKonfigFile(buildDir, "jvmMain", "com.sample", objectName = "JvmConfig").readText())
            .contains("actual val target: String = \"jvm\"")
        assertThat(buildKonfigFile(buildDir, "iosX64Main", "com.sample", objectName = "JvmConfig").readText())
            .contains("actual val target: String = \"common\"")
        assertThat(buildKonfigFile(buildDir, "iosMain", "com.sample", objectName = "JvmConfig").exists())
            .isFalse()
    }
}
