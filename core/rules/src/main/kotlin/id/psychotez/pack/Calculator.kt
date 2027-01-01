package id.psychotez.pack

import java.math.BigDecimal
import java.math.MathContext

/** Four operations, percent and brackets, with 16 digits. */
object Calculator {
    private val ROUND = MathContext(16)
    /** Reads 0-9, a dot, + − × ÷ ( ) and %. Null for something that is no sum, such as a division by zero. */
    fun result(text: String): BigDecimal? = try { Reader(text.replace(" ", "")).all()?.round(ROUND) } catch (_: ArithmeticException) { null }

    private class Reader(private val s: String) {
        private var i = 0
        fun all(): BigDecimal? { val v = sum() ?: return null; return v.takeIf { i == s.length } }
        private fun sum(): BigDecimal? {
            var left = product() ?: return null
            while (i < s.length && s[i] in "+\u2212-") {
                val minus = s[i++] != '+'; val before = i; var right = product() ?: return null
                // 200 + 10% means 10% of the 200, as on any pocket calculator.
                if (s[i - 1] == '%' && s.substring(before, i - 1).all { it.isDigit() || it == '.' }) right = left.multiply(right, ROUND)
                left = if (minus) left.subtract(right, ROUND) else left.add(right, ROUND)
            }
            return left
        }
        private fun product(): BigDecimal? {
            var left = value() ?: return null
            while (i < s.length && s[i] in "\u00D7\u00F7") { val by = s[i++] == '\u00F7'; val right = value() ?: return null; left = if (by) left.divide(right, ROUND) else left.multiply(right, ROUND) }
            return left
        }
        private fun value(): BigDecimal? {
            if (i < s.length && s[i] in "\u2212-") { i++; return value()?.negate() }
            var v = if (i < s.length && s[i] == '(') { i++; val inner = sum() ?: return null; if (i < s.length) { if (s[i++] != ')') return null }; inner }
            else { val from = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++; s.substring(from, i).toBigDecimalOrNull() ?: return null }
            while (i < s.length && s[i] == '%') { i++; v = v.divide(BigDecimal(100), ROUND) }
            return v
        }
    }
}
