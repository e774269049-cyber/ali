package com.elias.makhazen.domain.calculator

import com.elias.makhazen.domain.text.ArabicNormalizer
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

object ExpressionEvaluator {

    sealed interface EvalResult {
        data class Success(val value: BigDecimal, val formatted: String) : EvalResult
        data class Error(val messageAr: String) : EvalResult
    }

    fun evaluate(rawExpression: String): EvalResult {
        val expr = ArabicNormalizer.toLatinDigits(rawExpression)
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(" ", "")
        if (expr.isEmpty()) return EvalResult.Error("تعبير فارغ")

        return try {
            val parser = Parser(expr)
            val result = parser.parseExpression()
            if (parser.pos < expr.length) {
                EvalResult.Error("صيغة غير صالحة عند '${expr[parser.pos]}'")
            } else {
                val cleaned = result.stripTrailingZeros()
                val formatted = if (cleaned.compareTo(BigDecimal.ZERO) == 0) {
                    "0"
                } else {
                    cleaned.toPlainString()
                }
                EvalResult.Success(cleaned, formatted)
            }
        } catch (e: ArithmeticException) {
            EvalResult.Error("لا يمكن القسمة على صفر")
        } catch (e: IllegalArgumentException) {
            EvalResult.Error(e.message ?: "صيغة غير صالحة")
        }
    }

    private class Parser(private val str: String) {
        var pos = 0

        private fun peek(): Char? = if (pos < str.length) str[pos] else null

        fun parseExpression(): BigDecimal {
            var x = parseTerm()
            while (true) {
                when (peek()) {
                    '+' -> {
                        pos++
                        x = x.add(parseTerm())
                    }
                    '-' -> {
                        pos++
                        x = x.subtract(parseTerm())
                    }
                    else -> return x
                }
            }
        }

        private fun parseTerm(): BigDecimal {
            var x = parseFactor()
            while (true) {
                when (peek()) {
                    '*' -> {
                        pos++
                        x = x.multiply(parseFactor())
                    }
                    '/' -> {
                        pos++
                        val divisor = parseFactor()
                        if (divisor.compareTo(BigDecimal.ZERO) == 0) {
                            throw ArithmeticException("Division by zero")
                        }
                        x = x.divide(divisor, 8, RoundingMode.HALF_UP)
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): BigDecimal {
            if (peek() == '+') {
                pos++
                return parseFactor()
            }
            if (peek() == '-') {
                pos++
                return parseFactor().negate()
            }

            var x: BigDecimal
            val ch = peek()
            if (ch == '(') {
                pos++
                x = parseExpression()
                if (peek() != ')') throw IllegalArgumentException("قوس غير مغلق")
                pos++
            } else if (ch != null && (ch.isDigit() || ch == '.')) {
                val start = pos
                while (peek() != null && (peek()!!.isDigit() || peek() == '.')) {
                    pos++
                }
                val numStr = str.substring(start, pos)
                x = numStr.toBigDecimalOrNull() ?: throw IllegalArgumentException("رقم غير صالح")
            } else {
                throw IllegalArgumentException("تعبير غير مكتمل")
            }

            while (peek() == '%') {
                pos++
                x = x.divide(BigDecimal("100"), MathContext.DECIMAL128)
            }
            return x
        }
    }
}
