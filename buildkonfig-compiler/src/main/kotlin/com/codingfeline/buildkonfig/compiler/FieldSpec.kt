package com.codingfeline.buildkonfig.compiler

import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.asTypeName
import java.io.Serializable

data class FieldSpec(
    private val type: Type,
    val name: String,
    val value: String?,
    val isTargetSpecific: Boolean = false,
    val nullable: Boolean = false,
    val const: Boolean = false,
) : Serializable {

    init {
        require(name.isNotEmpty()) { "buildConfigField name must not be empty" }
        requireValidIdentifier("buildConfigField name", name)
        require(!nullable || !const) {
            "buildConfigField '$name' cannot be both nullable and const"
        }
    }

    enum class Type(val _typeName: TypeName, val _template: String = "%L", internal val example: String) {
        STRING(String::class.asTypeName(), "%S", example = "text"),
        INT(Int::class.asTypeName(), example = "1"),
        FLOAT(Float::class.asTypeName(), example = "1.0f"),
        LONG(Long::class.asTypeName(), example = "1L"),
        BOOLEAN(Boolean::class.asTypeName(), example = "true");

        companion object {
            fun of(name: String): Type? {
                return Type.entries.firstOrNull { it.name == name }
            }
        }
    }

    val typeName: TypeName
        get() = with(type) { if (nullable) _typeName.copy(nullable = true) else _typeName.copy() }

    val template: String
        get() = with(type) { if (nullable && value == null) "%L" else _template }

    /**
     * The code that initializes the generated property. Values are checked here rather than when
     * the field is declared, so a value that is never generated (e.g. one read from an environment
     * variable for an inactive flavor) does not fail the build.
     * All targets are generated together, so an invalid value for one target fails every target.
     */
    val initializer: CodeBlock
        get() {
            require(value == null || !isIncompatibleValue(type, value, nullable)) {
                "buildConfigField '$name' has the value '$value', which is not a valid $type value. " +
                    "The value must be a Kotlin expression of type $typeName, such as ${type.example}."
            }
            return CodeBlock.of(template, value)
        }
}
