package com.codingfeline.buildkonfig.gradle

import com.codingfeline.buildkonfig.compiler.BuildKonfigLogger
import com.codingfeline.buildkonfig.compiler.LogLevel
import com.codingfeline.buildkonfig.compiler.PlatformType
import org.gradle.api.logging.Logger
import com.codingfeline.buildkonfig.compiler.TargetConfig
import com.codingfeline.buildkonfig.compiler.TargetName
import com.codingfeline.buildkonfig.gradle.kotlin.Source
import com.codingfeline.buildkonfig.gradle.kotlin.sources
import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import java.util.Properties
import org.gradle.util.GradleVersion
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinBasePlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet

typealias Flavor = String

const val DEFAULT_FLAVOR: Flavor = ""
const val COMMON_SOURCESET_NAME = "commonMain"
const val MAIN_SOURCESET_NAME = "main"

// Generated sources live under `build/generated/source/buildkonfig`, following the
// convention shared by KSP, SQLDelight, and Apollo. The previous `build/buildkonfig`
// location overlapped with paths AGP 9.0+ scans for baseline-profile inputs
// (`prepareAndroidMainArtProfile`), causing Gradle's strict input/output overlap
// validation to fail with an implicit-dependency error.
private const val OUTPUT_DIR_NAME = "generated/source/buildkonfig"

/**
 * Oldest Gradle version the plugin is known to work on.
 *
 * Below this, Kotlin DSL build scripts fail to configure because Gradle's bundled Kotlin
 * compiler cannot read the metadata of the plugin classes, and Groovy DSL builds fail
 * validation because `compileKotlin*` does not pick up the implicit dependency on
 * `generateBuildKonfig`. Neither failure names this plugin, so the version is checked up
 * front to fail with something actionable.
 */
private val MINIMUM_GRADLE_VERSION = GradleVersion.version("8.14")

internal fun checkGradleVersion(current: GradleVersion) {
    check(current >= MINIMUM_GRADLE_VERSION) {
        "BuildKonfig requires Gradle ${MINIMUM_GRADLE_VERSION.version} or later, " +
            "but is applied to ${current.version}."
    }
}

@Suppress("unused")
abstract class BuildKonfigPlugin : Plugin<Project> {

    private var configured = false

    override fun apply(target: Project) {
        checkGradleVersion(GradleVersion.current())

        val extension = target.extensions.create("buildkonfig", BuildKonfigExtension::class.java, target.logger)

        // Detect any supported Kotlin plugin (multiplatform / jvm / android).
        // KotlinBasePlugin is the common interface implemented by all Kotlin compiler
        // plugin wrappers, so this fires once for whichever Kotlin plugin the user applied.
        target.plugins.withType(KotlinBasePlugin::class.java) {
            if (configured) return@withType
            configured = true
            configure(target, extension)
        }

        target.afterEvaluate {
            check(configured) {
                "BuildKonfig Gradle plugin applied in project '${target.path}' " +
                    "but no supported Kotlin plugin was found. " +
                    "Apply one of: kotlin-multiplatform or kotlin-jvm."
            }
        }
    }

    private fun configure(project: Project, extension: BuildKonfigExtension) {
        // Register the task eagerly (outside afterEvaluate) so its outputs participate in
        // Gradle's task graph as Providers from the start. This is what allows downstream
        // tasks (e.g. KSP under Gradle 9.0) to discover an implicit dependency edge through
        // the source set's srcDirs Provider chain.
        val task = project.tasks.register("generateBuildKonfig", BuildKonfigTask::class.java) {
            it.group = "buildkonfig"
            it.description = "generate BuildKonfig"

            it.outputDirectory.set(project.layout.buildDirectory.dir(OUTPUT_DIR_NAME))
        }

        // The merge / source-set wiring depends on whether this is a multiplatform project
        // or a single-target Kotlin project. Both code paths run in afterEvaluate so the
        // user's DSL block and any KMP target registrations have already completed.
        project.afterEvaluate {
            val definitions = extension.konfigObjectDefinitions(project)
            val kmpExtension = project.extensions.findByType(KotlinMultiplatformExtension::class.java)
            if (kmpExtension != null) {
                configureMultiplatform(project, extension, definitions, task, kmpExtension)
            } else {
                configureSinglePlatform(project, extension, definitions, task)
            }
        }
    }

    private fun configureMultiplatform(
        project: Project,
        extension: BuildKonfigExtension,
        definitions: List<KonfigObjectDefinition>,
        task: TaskProvider<BuildKonfigTask>,
        kmpExtension: KotlinMultiplatformExtension,
    ) {
        val hasJsTarget = kmpExtension.targets.any { t -> t.platformType == KotlinPlatformType.js }
        val hasWasmTarget = kmpExtension.targets.any { t -> t.platformType == KotlinPlatformType.wasm }
        val sources = kmpExtension.sources()

        wireKonfigObjects(
            project = project,
            task = task,
            definitions = definitions,
            flavor = project.findFlavor(extension),
            hasJsTarget = hasJsTarget,
            commonSourceSetName = COMMON_SOURCESET_NAME,
            sourceSets = kmpExtension.sourceSets,
        ) { definition, mergedConfigs ->
            // When both js and wasm targets exist with exposeObject, force expect/actual generation
            // so that @JsExport is only added to the JS actual (wasmJs doesn't support @JsExport on objects).
            val forceExpectActual = definition.exposeObject.get() && hasJsTarget && hasWasmTarget
            decideOutputs(project, sources, mergedConfigs, forceExpectActual)
        }
    }

    private fun configureSinglePlatform(
        project: Project,
        extension: BuildKonfigExtension,
        definitions: List<KonfigObjectDefinition>,
        task: TaskProvider<BuildKonfigTask>,
    ) {
        val kotlinExtension = project.extensions.findByType(KotlinProjectExtension::class.java) ?: return

        val platformType = when (kotlinExtension) {
            is KotlinJvmProjectExtension -> KotlinPlatformType.jvm
            else -> {
                project.logger.warn(
                    "BuildKonfig: unsupported Kotlin extension '${kotlinExtension::class.java.simpleName}'. " +
                        "Skipping code generation."
                )
                return
            }
        }

        definitions.filter { it.dsl.targetConfigs.isNotEmpty() }.forEach { definition ->
            project.logger.warn(
                "BuildKonfig: ${definition.targetConfigsLabel} are ignored in non-multiplatform projects " +
                    "(project '${project.path}'). Use defaultConfigs instead."
            )
        }

        wireKonfigObjects(
            project = project,
            task = task,
            definitions = definitions,
            flavor = project.findFlavor(extension),
            // Standalone Kotlin/JS is no longer supported (kotlin-js plugin removed in Kotlin 2.4.0);
            // the only non-KMP target here is JVM, which never needs @JsExport.
            hasJsTarget = false,
            commonSourceSetName = MAIN_SOURCESET_NAME,
            sourceSets = kotlinExtension.sourceSets,
        ) { _, mergedConfigs ->
            // For non-KMP projects there is exactly one source set ("main"). Drop any
            // target-specific entries (the user was already warned) so the task generates a
            // single concrete object rather than an expect/actual pair.
            mapOf(
                MAIN_SOURCESET_NAME to TargetConfigInput(
                    targetName = TargetName(MAIN_SOURCESET_NAME, platformType.toPlatformType()),
                    config = mergedConfigs.getValue(MAIN_SOURCESET_NAME),
                )
            )
        }
    }

    /**
     * Merges each object's configs, wires the results into [task], and registers every source set
     * the objects are written to. [targetConfigFilesOf] picks the source sets for one object; each
     * key must be the name of a source set in [sourceSets], whose output leaf the objects share.
     */
    private fun wireKonfigObjects(
        project: Project,
        task: TaskProvider<BuildKonfigTask>,
        definitions: List<KonfigObjectDefinition>,
        flavor: String,
        hasJsTarget: Boolean,
        commonSourceSetName: String,
        sourceSets: NamedDomainObjectContainer<KotlinSourceSet>,
        targetConfigFilesOf: (KonfigObjectDefinition, Map<String, TargetConfig>) -> Map<String, TargetConfigInput>,
    ) {
        val leaves = linkedSetOf<String>()
        val logger = project.logger.toBuildKonfigLogger()
        val konfigObjects = definitions.map { definition ->
            val mergedConfigs = definition.dsl.mergeConfigs(logger, flavor, commonSourceSetName)
            val targetConfigFiles = targetConfigFilesOf(definition, mergedConfigs)
            leaves += targetConfigFiles.keys
            definition.toInput(project, targetConfigFiles)
        }
        if (konfigObjects.isEmpty()) return

        task.configure { t ->
            t.flavor.set(flavor)
            t.hasJsTarget.set(hasJsTarget)
            t.commonSourceSetName.set(commonSourceSetName)
            t.konfigObjects.set(konfigObjects)
            // Populate per-source-set `@OutputDirectories` so each leaf — not the shared
            // root — participates in cache-key snapshotting and task dependency inference.
            leaves.forEach { key ->
                t.outputDirectories.put(key, t.outputDirectory.dir(key))
            }
        }

        leaves.forEach { key ->
            // Route srcDir registration through `outputDirectories` (the tracked
            // `@OutputDirectories` map) — not the `@Internal` root — so the Provider
            // chain into the Kotlin source set carries the implicit task dependency
            // that Gradle 9.x's strict validation requires.
            sourceSets.getByName(key).kotlin.srcDir(task.flatMap { it.outputDirectories.getting(key) })
        }
    }
}

/**
 * One object to generate: the DSL that defines its fields, and how its name and visibility
 * resolve. The task input keeps both as providers; only the output layout reads [exposeObject]
 * at configuration time. [targetConfigsLabel] names the object's `targetConfigs` in warnings.
 */
private class KonfigObjectDefinition(
    val dsl: KonfigObjectDsl,
    val targetConfigsLabel: String,
    val objectName: Provider<String>,
    val exposeObject: Provider<Boolean>,
) {
    fun toInput(
        project: Project,
        targetConfigFiles: Map<String, TargetConfigInput>,
    ): KonfigObjectInput = project.objects.newInstance(KonfigObjectInput::class.java).also {
        // Required inputs (e.g. packageName) surface as native Gradle errors via @get:Input
        // on the task if left unset.
        it.packageName.set(dsl.packageName)
        it.objectName.set(objectName)
        it.exposeObject.set(exposeObject)
        it.targetConfigFiles.set(targetConfigFiles)
    }
}

/**
 * The objects to generate: the top-level one, then each of [BuildKonfigExtension.konfigs]. Every
 * object needs non-flavored `defaultConfigs`.
 *
 * Without them, a registered konfig fails the build, while the top-level object is skipped with
 * a warning, as it always has been. The top-level object is also left out silently when the
 * top-level DSL is not used at all and `konfigs` has entries.
 */
private fun BuildKonfigExtension.konfigObjectDefinitions(project: Project): List<KonfigObjectDefinition> {
    val registered = konfigs.toList()
    registered.forEach { spec ->
        if (!spec.defaultConfigs.containsKey(DEFAULT_FLAVOR)) {
            throw GradleException(
                "BuildKonfig: konfigs '${spec.name}' has no non-flavored defaultConfigs. " +
                    "Add a defaultConfigs { ... } block without a flavor to it."
            )
        }
    }
    return listOfNotNull(topLevelDefinition(project, registered.isEmpty())) +
        registered.map { it.toKonfigObjectDefinition(project) }
}

private fun BuildKonfigExtension.topLevelDefinition(project: Project, noKonfigs: Boolean): KonfigObjectDefinition? {
    if (defaultConfigs.containsKey(DEFAULT_FLAVOR)) return toKonfigObjectDefinition()

    val usesTopLevel = defaultConfigs.isNotEmpty() || targetConfigs.isNotEmpty() || noKonfigs
    if (usesTopLevel) {
        project.logger.warn("BuildKonfig: non-flavored defaultConfigs is not provided. Skipping code generation.")
    }
    return null
}

private fun KonfigSpec.toKonfigObjectDefinition(project: Project): KonfigObjectDefinition {
    // Capture the name, not the spec, in the provider.
    val objectName = name
    return KonfigObjectDefinition(
        dsl = this,
        targetConfigsLabel = "targetConfigs of konfigs '$objectName'",
        objectName = project.provider { objectName },
        exposeObject = visibility.map { it == Visibility.PUBLIC },
    )
}

private fun BuildKonfigExtension.toKonfigObjectDefinition() = KonfigObjectDefinition(
    dsl = this,
    targetConfigsLabel = "targetConfigs",
    objectName = objectName.zip(exposeObjectWithName.orElse("")) { obj, exposed ->
        if (exposed.isNotBlank()) exposed else obj
    },
    exposeObject = exposeObjectWithName.map { it.isNotBlank() }.orElse(false),
)

/**
 * Decides which source sets one object is written to, keyed by source set name: every key is
 * the name of the source set its generated file is registered in.
 */
fun decideOutputs(
    project: Project,
    sources: List<Source>,
    targetConfigs: Map<String, TargetConfig>,
    forceExpectActual: Boolean,
): Map<String, TargetConfigInput> {
    return sources
        .fold(emptyMap()) { acc, source ->
            if (targetConfigs.size == 1 && source.name != COMMON_SOURCESET_NAME && !forceExpectActual) {
                // there's only common config
                return@fold acc
            }

            val dependentsWithConfig = source.sourceSets
                .filter { it.name != COMMON_SOURCESET_NAME }
                .filter { targetConfigs.containsKey(it.name) }

            val sourceHasConfig = targetConfigs.containsKey(source.name)

            if (dependentsWithConfig.isNotEmpty()) {
                if (sourceHasConfig) {
                    project.logger.warn(
                        "BuildKonfig configuration for SourceSet(${source.name}) is ignored, " +
                                "as its dependent SourceSets(${dependentsWithConfig.map { it.name }}) also have configurations"
                    )
                }

                val firstDependent = dependentsWithConfig.first()
                if (acc.containsKey(firstDependent.name)) {
                    // common source set should be available earlier, as sources are sorted by the number of dependent SourceSets
                    return@fold acc
                }

                // if not available, create it.
                val configFile = TargetConfigInput(
                    targetName = TargetName(firstDependent.name, source.type.toPlatformType()),
                    config = targetConfigs.getValue(firstDependent.name)
                )

                return@fold acc + (firstDependent.name to configFile)
            }

            if (source.type == KotlinPlatformType.common && !sourceHasConfig) {
                // Intermediate SourceSets without config
                return@fold acc
            }

            // `source.name` is the name of its default source set, which the file is registered in.
            val configFile = TargetConfigInput(
                targetName = TargetName(source.name, source.type.toPlatformType()),
                config = targetConfigs[source.name] ?: targetConfigs.getValue(COMMON_SOURCESET_NAME).copy(),
            )

            acc + (source.name to configFile)
        }
}

/**
 * Resolves the flavor: a flavor passed from outside the build (`-P`, `-Dorg.gradle.project.`,
 * `ORG_GRADLE_PROJECT_`), then [BuildKonfigExtension.flavorPropertiesFile], then
 * [Project.findProperty].
 *
 * [Project.findProperty] comes last so that a flavor the build script sets through extra
 * properties before `afterEvaluate` is still picked up.
 */
internal fun Project.findFlavor(extension: BuildKonfigExtension): String {
    val externalFlavor = gradle.startParameter.projectProperties[FLAVOR_PROPERTY]
        ?: providers.systemProperty("org.gradle.project.$FLAVOR_PROPERTY").orNull
        ?: providers.environmentVariable("ORG_GRADLE_PROJECT_$FLAVOR_PROPERTY").orNull
    if (externalFlavor != null) {
        return externalFlavor
    }

    val propertiesFile = extension.flavorPropertiesFile.orNull
    if (propertiesFile != null) {
        val flavorFromFile = readFlavorFromPropertiesFile(propertiesFile)
        if (flavorFromFile != null) {
            return flavorFromFile
        }
    }

    val flavor = findProperty(FLAVOR_PROPERTY) ?: return DEFAULT_FLAVOR
    return if (flavor is String) {
        flavor
    } else {
        logger.error("$FLAVOR_PROPERTY must be string. Fallback to non-flavored config: ${flavor::class.java}")
        DEFAULT_FLAVOR
    }
}

/**
 * @return the file's flavor, [DEFAULT_FLAVOR] when the key is present but empty, or `null`
 * when the file or the key is absent so the caller can fall back.
 */
private fun Project.readFlavorFromPropertiesFile(file: RegularFile): String? {
    val contents = try {
        // Read through fileContents so the configuration cache tracks edits, creation, and deletion.
        providers.fileContents(file).asBytes.orNull
    } catch (e: Exception) {
        throw flavorPropertiesFailure(file, e.message ?: e.javaClass.simpleName, e)
    }

    if (contents == null) {
        // fileContents has no value when the path is missing or is a directory.
        if (file.asFile.isDirectory) {
            throw flavorPropertiesFailure(file, "the path is a directory.")
        }
        logger.info("BuildKonfig flavor properties file '${file.asFile.absolutePath}' does not exist. Falling back to project properties.")
        return null
    }

    val properties = Properties()
    try {
        // Standard Java properties: ISO-8859-1, with unicode escapes decoded by Properties.load.
        contents.inputStream().use { stream -> properties.load(stream) }
    } catch (e: IllegalArgumentException) {
        throw flavorPropertiesFailure(file, e.message ?: e.javaClass.simpleName, e)
    }

    // An empty value is an intentional non-flavored selection, distinct from a missing key.
    val flavor = properties.getProperty(FLAVOR_PROPERTY)
    if (flavor == null) {
        logger.info("BuildKonfig flavor properties file '${file.asFile.absolutePath}' does not define $FLAVOR_PROPERTY. Falling back to project properties.")
    }
    return flavor
}

private fun flavorPropertiesFailure(
    file: RegularFile,
    detail: String,
    cause: Throwable? = null,
): GradleException = GradleException(
    "Failed to read BuildKonfig flavor properties file '${file.asFile.absolutePath}': $detail",
    cause,
)

internal fun Logger.toBuildKonfigLogger(): BuildKonfigLogger {
    return BuildKonfigLogger { level, message ->
        when (level) {
            LogLevel.INFO -> info(message)
            LogLevel.WARN -> warn(message)
        }
    }
}

internal fun KotlinPlatformType.toPlatformType(): PlatformType {
    return when (this) {
        KotlinPlatformType.common -> PlatformType.common
        KotlinPlatformType.jvm -> PlatformType.jvm
        KotlinPlatformType.js -> PlatformType.js
        KotlinPlatformType.androidJvm -> PlatformType.androidJvm
        KotlinPlatformType.native -> PlatformType.native
        KotlinPlatformType.wasm -> PlatformType.wasm
    }
}
