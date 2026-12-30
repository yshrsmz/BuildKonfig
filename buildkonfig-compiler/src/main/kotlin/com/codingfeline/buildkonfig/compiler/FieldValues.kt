package com.codingfeline.buildkonfig.compiler

import com.codingfeline.buildkonfig.compiler.FieldSpec.Type

private val INTEGER_LITERAL_REGEX = Regex("""([+-]?)(?:0[xX]([\da-fA-F_]+)|0[bB]([01_]+)|(\d[\d_]*))(L?)""")
private val REAL_LITERAL_REGEX = Regex("""[+-]?(?:\d[\d_]*|(?:\d[\d_]*)?\.\d[\d_]*)(?:[eE][+-]?\d+)?([fF]?)""")
private val STRING_LITERAL_REGEX = Regex(""""[^"]*"""")

/**
 * Whether [value], emitted as-is as the initializer of a [type] field, is certain not to compile.
 *
 * Only blank values and single literals are judged. A value may be any Kotlin expression, such as
 * `Int.MAX_VALUE`, `60 * 1000`, or the name of a constant, and those are left to the compiler.
 */
internal fun isIncompatibleValue(type: Type, value: String, nullable: Boolean): Boolean {
    // Emitted as a string literal, so every value is fine.
    if (type == Type.STRING) return false

    val literal = value.trim()
    INTEGER_LITERAL_REGEX.matchEntire(literal)?.let { return !it.fitsIn(type) }
    REAL_LITERAL_REGEX.matchEntire(literal)?.let { return type != Type.FLOAT || it.groupValues[1].isEmpty() }

    return when (literal) {
        "" -> true
        "null" -> !nullable
        "true", "false" -> type != Type.BOOLEAN
        else -> STRING_LITERAL_REGEX.matches(literal)
    }
}

/** Whether a match of [INTEGER_LITERAL_REGEX] is a value of [type]. */
private fun MatchResult.fitsIn(type: Type): Boolean {
    val (sign, hex, binary, decimal, longSuffix) = destructured
    val (digits, radix) = when {
        hex.isNotEmpty() -> hex to 16
        binary.isNotEmpty() -> binary to 2
        else -> decimal to 10
    }
    val number = sign + digits.replace("_", "")

    return when (type) {
        Type.INT -> longSuffix.isEmpty() && number.toIntOrNull(radix) != null
        Type.LONG -> number.toLongOrNull(radix) != null
        else -> false
    }
}
