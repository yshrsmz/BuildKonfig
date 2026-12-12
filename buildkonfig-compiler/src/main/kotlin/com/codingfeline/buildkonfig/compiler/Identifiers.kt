package com.codingfeline.buildkonfig.compiler

private val VALID_IDENTIFIER_REGEX = Regex("^[a-zA-Z_][a-zA-Z0-9_]*$")

/**
 * Whether [name] can be emitted as-is as the name of a generated field or object: a letter or
 * underscore, followed by letters, digits, or underscores.
 */
fun isValidIdentifier(name: String): Boolean = VALID_IDENTIFIER_REGEX.matches(name)
