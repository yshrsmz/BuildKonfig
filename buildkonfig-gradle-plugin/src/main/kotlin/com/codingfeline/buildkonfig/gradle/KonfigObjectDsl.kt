package com.codingfeline.buildkonfig.gradle

import org.gradle.api.Action
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.logging.Logger
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property

/**
 * Definition of one generated object: the package it is placed in and the configs its fields are
 * merged from. How the object is named and whether it is public is left to the subclass.
 */
@BuildKonfigDsl
abstract class KonfigObjectDsl(
    private val objects: ObjectFactory,
    private val logger: Logger,
) {

    abstract val packageName: Property<String>

    val defaultConfigs: MutableMap<String, TargetConfigDsl> = mutableMapOf()
    val targetConfigs: MutableMap<String, NamedDomainObjectContainer<TargetConfigDsl>> = mutableMapOf()

    private val configFactory = TargetConfigFactory(objects, logger)

    @Suppress("unused")
    fun defaultConfigs(config: Action<TargetConfigDsl>) = defaultConfigs(DEFAULT_FLAVOR, config)

    @Suppress("unused")
    fun defaultConfigs(flavor: String, config: Action<TargetConfigDsl>) {
        val targetConfig = defaultConfigs.computeIfAbsent(flavor) { configFactory.create("defaults") }
        config.execute(targetConfig)
        targetConfig.flavor = flavor
    }

    @Suppress("unused")
    fun targetConfigs(config: Action<NamedDomainObjectContainer<TargetConfigDsl>>) =
        targetConfigs(DEFAULT_FLAVOR, config)

    @Suppress("unused")
    fun targetConfigs(flavor: String, config: Action<NamedDomainObjectContainer<TargetConfigDsl>>) {
        val container = targetConfigs.computeIfAbsent(flavor) {
            objects.domainObjectContainer(TargetConfigDsl::class.java, configFactory)
        }
        config.execute(container)
        container.forEach { it.flavor = flavor }
    }
}
