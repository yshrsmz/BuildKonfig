package com.codingfeline.buildkonfig.compiler

import com.codingfeline.buildkonfig.compiler.generator.BuildKonfigCompiler
import com.codingfeline.buildkonfig.compiler.generator.FileAppender
import java.io.File

class BuildKonfigEnvironment(
    private val data: BuildKonfigData
) {

    fun generateConfigs(logger: BuildKonfigLogger) {
        val writer = writer@{ fileName: String ->
            val file = File(fileName)
            if (!file.exists()) {
                file.parentFile.mkdirs()
                file.createNewFile()
            }
            return@writer file.writer()
        }

        if (data.hasTargetSpecificConfigs) {
            compileExpectActual(data, writer, logger)
        } else {
            compileCommonObject(data, writer, logger)
        }
    }

    private fun compileCommonObject(data: BuildKonfigData, writer: FileAppender, logger: BuildKonfigLogger) {
        BuildKonfigCompiler.compileCommonObject(
            data.packageName,
            data.objectName,
            data.exposeObject,
            data.commonConfig,
            data.hasJsTarget,
            writer,
            logger
        )
    }

    private fun compileExpectActual(data: BuildKonfigData, writer: FileAppender, logger: BuildKonfigLogger) {
        warnConstFieldsInExpectActual(data, logger)

        BuildKonfigCompiler.compileCommon(
            data.packageName,
            data.objectName,
            data.exposeObject,
            data.commonConfig,
            writer,
            logger
        )

        data.targetConfigs.filter { it.config != null }
            .forEach { config ->
                BuildKonfigCompiler.compileTarget(
                    data.packageName,
                    data.objectName,
                    data.exposeObject,
                    config,
                    writer,
                    logger
                )
            }
    }

    private fun warnConstFieldsInExpectActual(data: BuildKonfigData, logger: BuildKonfigLogger) {
        val commonConfig = data.commonConfig.config
        if (commonConfig == null) {
            return
        }

        val constFieldNames = commonConfig.fieldSpecs.values
            .filter { it.const }
            .map { it.name }

        if (constFieldNames.isEmpty()) {
            return
        }

        logger.warn(
            "BuildKonfig: field(s) [${constFieldNames.joinToString(", ")}] are declared with " +
                "`const = true` but target-specific configs are present. The K2 compiler does not " +
                "allow `expect const val`, so the common declaration is emitted as `val` (each " +
                "target still uses `actual const val`). Common code cannot reference these as " +
                "compile-time constants."
        )
    }
}
