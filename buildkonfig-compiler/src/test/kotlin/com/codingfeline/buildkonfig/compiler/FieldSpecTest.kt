package com.codingfeline.buildkonfig.compiler

import com.codingfeline.buildkonfig.compiler.FieldSpec.Type
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assert.assertThrows
import org.junit.Test

class FieldSpecTest {

    @Test
    fun `values that cannot compile are rejected`() {
        val rejected = mapOf(
            Type.INT to listOf(
                "", " ", "null", "true", "1.5", "1L", "1f", "1e3", "2147483648", "-2147483649", "0xFFFFFFFF", "\"1\"",
            ),
            Type.LONG to listOf("", "null", "false", "1.5", "1f", "9223372036854775808", "0xFFFFFFFFFFFFFFFF"),
            Type.FLOAT to listOf("", "null", "true", "1", "1L", "1.0", "1e3", ".5", "0xFF"),
            Type.BOOLEAN to listOf("", "null", "0", "1", "1.0", "\"true\""),
        )

        rejected.forEach { (type, values) ->
            values.forEach { value ->
                assertThrows("$type '$value'", IllegalArgumentException::class.java) {
                    FieldSpec(type, "field", value).initializer
                }
            }
        }
    }

    @Test
    fun `literals of the field type and other expressions are emitted as-is`() {
        val accepted = mapOf(
            Type.INT to listOf(
                "10", "-1", "+1", "0xFF", "0b1010", "1_000", "2147483647", "-2147483648", " 5 ",
                "Int.MAX_VALUE", "60 * 1000", "(1)", "\"1\".toInt()", "MY_CONSTANT",
            ),
            Type.LONG to listOf("1", "1L", "-1", "0xFFL", "3000000000", "60 * 1000L"),
            Type.FLOAT to listOf("1f", "1.5F", ".5f", "1e-3f", "1_000.5f", "-1f", "Float.NaN", "1.0.toFloat()"),
            Type.BOOLEAN to listOf("true", "false", "!true", "1 > 0"),
        )

        accepted.forEach { (type, values) ->
            values.forEach { value ->
                assertWithMessage("$type '$value'")
                    .that(FieldSpec(type, "field", value).initializer.toString())
                    .isEqualTo(value)
            }
        }
    }

    @Test
    fun `null text is accepted for a nullable field`() {
        assertThat(FieldSpec(Type.INT, "field", "null", nullable = true).initializer.toString()).isEqualTo("null")
    }

    @Test
    fun `every string value is accepted`() {
        listOf("", "null", "true", "1").forEach { value ->
            assertThat(FieldSpec(Type.STRING, "field", value).initializer.toString()).isEqualTo("\"$value\"")
        }
    }

    @Test
    fun `the error names the field, the value and the type`() {
        val field = FieldSpec(Type.FLOAT, "ratio", "1.0")

        val error = assertThrows(IllegalArgumentException::class.java) { field.initializer }

        assertThat(error).hasMessageThat().isEqualTo(
            "buildConfigField 'ratio' has the value '1.0', which is not a valid FLOAT value. " +
                "The value must be a Kotlin expression of type kotlin.Float, such as 1.0f."
        )
    }
}
