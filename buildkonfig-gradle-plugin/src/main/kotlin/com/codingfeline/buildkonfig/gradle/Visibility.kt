package com.codingfeline.buildkonfig.gradle

/**
 * Visibility of an object registered in `konfigs`. Its fields share it: there is no per-field
 * visibility, so overriding a value in a flavor or a target can never change what is exposed.
 */
enum class Visibility {
    PUBLIC,
    INTERNAL,
}
