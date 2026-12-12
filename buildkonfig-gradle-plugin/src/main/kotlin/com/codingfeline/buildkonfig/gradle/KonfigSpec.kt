package com.codingfeline.buildkonfig.gradle

import com.codingfeline.buildkonfig.compiler.isValidIdentifier
import org.gradle.api.Named
import org.gradle.api.logging.Logger
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

/**
 * An object registered in `buildkonfig { konfigs { ... } }`. The registered name is the name of
 * the generated object.
 */
@BuildKonfigDsl
abstract class KonfigSpec @Inject constructor(
    private val name: String,
    logger: Logger,
    objects: ObjectFactory,
) : KonfigObjectDsl(objects, logger), Named {

    /** Defaults to [Visibility.INTERNAL], the same as the top-level object without `exposeObjectWithName`. */
    abstract val visibility: Property<Visibility>

    init {
        require(isValidIdentifier(name)) {
            "BuildKonfig: konfigs name '$name' is not a valid Kotlin identifier. " +
                "It must start with a letter or underscore, followed by letters, digits, or underscores."
        }
        visibility.convention(Visibility.INTERNAL)
    }

    override fun getName(): String = name
}
