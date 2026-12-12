package com.codingfeline.buildkonfig.gradle

import com.codingfeline.buildkonfig.compiler.DEFAULT_KONFIG_OBJECT_NAME
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.logging.Logger
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

@BuildKonfigDsl
abstract class BuildKonfigExtension @Inject constructor(
    objects: ObjectFactory,
    logger: Logger,
) : KonfigObjectDsl(objects, logger) {

    abstract val objectName: Property<String>
    abstract val exposeObjectWithName: Property<String>

    /**
     * Optional Java properties file whose `buildkonfig.flavor` entry selects the flavor, such as
     * the root project's `local.properties`. A missing file or key falls back to project
     * properties. A flavor passed with `-P` or its environment equivalents overrides the file.
     */
    abstract val flavorPropertiesFile: RegularFileProperty

    init {
        objectName.convention(DEFAULT_KONFIG_OBJECT_NAME)
    }
}
