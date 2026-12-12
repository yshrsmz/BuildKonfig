package com.codingfeline.buildkonfig.compiler

private val VALID_IDENTIFIER_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

/**
 * Requires that [name] can be emitted as-is as the name of a generated field or object. [subject]
 * leads the error message, e.g. `"buildConfigField name"`.
 */
fun requireValidIdentifier(subject: String, name: String) {
    require(VALID_IDENTIFIER_REGEX.matches(name)) {
        "$subject '$name' is not a valid Kotlin identifier. " +
            "It must start with a letter or underscore, followed by letters, digits, or underscores."
    }
}
