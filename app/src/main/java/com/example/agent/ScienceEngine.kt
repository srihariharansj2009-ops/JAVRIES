package com.example.agent

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Offline deterministic scientific calculator and expression evaluator.
 * Supports +, -, *, /, ^, parentheses, percentages, constants (pi, e),
 * and functions (sqrt, sin, cos, tan, log, ln, abs). Trig uses degrees.
 */
object ScienceEngine {

    private val percentageOfRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*%\\s*of\\s*(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val wordCleanRegex = Regex("^(?:calculate|compute|solve|evaluate|what is|what's)\\s+", RegexOption.IGNORE_CASE)

    fun looksLikeMath(raw: String): Boolean {
        val cleaned = wordCleanRegex.replace(raw.trim(), "").trim().trimEnd('?')
        if (cleaned.isEmpty()) return false
        if (percentageOfRegex.containsMatchIn(cleaned)) return true
        val hasOperator = cleaned.any { it in "+-*/^" } ||
            listOf("sqrt", "sin", "cos", "tan", "log", "ln", "abs", "plus", "minus", "times", "divided by")
                .any { cleaned.lowercase().contains(it) }
        val hasDigit = cleaned.any { it.isDigit() } || cleaned.lowercase().contains("pi")
        return hasOperator && hasDigit && cleaned.length <= 80 &&
            cleaned.none { it == ';' || it == '{' || it == '}' }
    }

    fun evaluateQuery(raw: String): Result<String> {
        return try {
            var expr = wordCleanRegex.replace(raw.trim(), "")
                .trim()
                .trimEnd('?')
                .lowercase()

            // Natural-language operator conversion
            expr = expr
                .replace("multiplied by", "*")
                .replace("divided by", "/")
                .replace("times", "*")
                .replace("plus", "+")
                .replace("minus", "-")
                .replace("power of", "^")
                .replace("to the power of", "^")
                .replace("squared", "^2")
                .replace("cubed", "^3")
                .replace("x", "*")

            percentageOfRegex.find(expr)?.let { match ->
                val pct = match.groupValues[1].toDouble()
                val base = match.groupValues[2].toDouble()
                val ans = (pct / 100.0) * base
                return Result.success(formatNumber(ans))
            }

            // Replace standalone % like "50%" with "(50/100)"
            expr = expr.replace(Regex("(\\d+(?:\\.\\d+)?)%"), "($1/100)")

            val result = Parser(expr).parse()
            if (result.isNaN() || result.isInfinite()) {
                Result.failure(ArithmeticException("Undefined mathematical result."))
            } else {
                Result.success(formatNumber(result))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun formatNumber(value: Double): String {
        val rounded = if (abs(value - value.toLong()) < 1e-9) {
            value.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
        }
        return rounded
    }

    private class Parser(private val input: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            pos++
            ch = if (pos < input.length) input[pos].code else -1
        }

        private fun eat(charToEat: Char): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == charToEat.code) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            while (ch == ' '.code) nextChar()
            if (pos < input.length) throw IllegalArgumentException("Unexpected character: ${ch.toChar()}")
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                when {
                    eat('+') -> x += parseTerm()
                    eat('-') -> x -= parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*') -> x *= parseFactor()
                    eat('/') -> {
                        val denom = parseFactor()
                        if (denom == 0.0) throw ArithmeticException("Division by zero.")
                        x /= denom
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+')) return parseFactor()
            if (eat('-')) return -parseFactor()

            var x: Double
            val startPos = pos
            if (eat('(')) {
                x = parseExpression()
                if (!eat(')')) throw IllegalArgumentException("Missing closing parenthesis.")
            } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                x = input.substring(startPos, pos).toDouble()
            } else if (ch in 'a'.code..'z'.code) {
                while (ch in 'a'.code..'z'.code) nextChar()
                val func = input.substring(startPos, pos)
                x = when (func) {
                    "pi" -> PI
                    "e" -> Math.E
                    else -> {
                        val arg = parseFactor()
                        when (func) {
                            "sqrt" -> sqrt(arg)
                            "sin" -> sin(Math.toRadians(arg))
                            "cos" -> cos(Math.toRadians(arg))
                            "tan" -> tan(Math.toRadians(arg))
                            "log" -> log10(arg)
                            "ln" -> ln(arg)
                            "abs" -> abs(arg)
                            else -> throw IllegalArgumentException("Unknown function: $func")
                        }
                    }
                }
            } else {
                throw IllegalArgumentException("Unexpected token in expression.")
            }

            if (eat('^')) x = x.pow(parseFactor())
            return x
        }
    }
}
