package app.kassa.money.domain

/**
 * The calculator behind the number pad's calculator key. The expression is kept as plain text that reads the same on every
 * phone: digits, a point for the decimal mark, `+ - * /` and `%` (a leading `-` only comes from a negative result). [display]
 * writes it the way the phone writes numbers, with the calculator's own signs.
 *
 * Arithmetic is exact: every number is a fraction of whole numbers ([BigInt]), so nothing is lost until the result is rounded
 * half up to cents. × and ÷ go before + and −. A percent after + or − is a percent of everything before it (100 + 10% is 110);
 * anywhere else it is that number divided by 100 (50 × 10% is 5). A trailing operator is ignored. There are no parentheses.
 */
object Calculator {

    /** Keys: "0"-"9", "00", "." (the phone's decimal mark is read as the point too), "+", "-", "*", "/", "%", "C", "del", "=". */
    const val KEY_CLEAR = "C"
    const val KEY_DELETE = "del"
    const val KEY_EQUALS = "="

    /** A typed number keeps at most this many whole digits and [DECIMAL_DIGITS] decimals. */
    const val WHOLE_DIGITS = 10
    const val DECIMAL_DIGITS = 4

    /** The whole expression is at most this long, so the arithmetic always stays small. */
    const val EXPRESSION_LIMIT = 80

    private const val OPERATORS = "+-*/"

    /** Why the result can't be used as an amount. */
    enum class Problem { EMPTY, DIVIDE_BY_ZERO, NEGATIVE, ZERO, TOO_LARGE }

    /** The result in cents (rounded half up), or null when there is none ([Problem.EMPTY], [Problem.DIVIDE_BY_ZERO], or too large to hold). */
    data class Result(val cents: Long?, val problem: Problem?) {
        /** Whether "Use" may write the result into the amount. */
        val usable: Boolean get() = problem == null && cents != null
    }

    /** The expression a calculator opens with: what the pad has typed (with a point), or nothing. */
    fun start(typed: String): String {
        val p = NumberText.parts(typed, grouping = false) ?: return ""
        if (!p.hasDigits) return ""
        val whole = p.whole.trimStart('0').ifEmpty { "0" }.take(WHOLE_DIGITS)
        val fraction = p.fraction?.take(DECIMAL_DIGITS)?.trimEnd('0').orEmpty()
        val n = if (fraction.isEmpty()) whole else "$whole.$fraction"
        return if (n == "0") "" else n
    }

    /** One key applied to [expr]. A key that does not fit (a second point, an operator first, a digit after %) changes nothing. */
    fun press(expr: String, key: String): String {
        val point = key == "." || (key.length == 1 && key[0] == NumberText.decimalMark()) || key == "٫"
        val next = when {
            key == KEY_CLEAR -> ""
            key == KEY_DELETE -> expr.dropLast(1).let { if (it == "-") "" else it }
            key == KEY_EQUALS -> equals(expr)
            point -> point(expr)
            key == "00" -> digit(digit(expr, '0'), '0')
            key.length == 1 && key[0] in '0'..'9' -> digit(expr, key[0])
            key == "%" -> percent(expr)
            key.length == 1 && key[0] in OPERATORS -> operator(expr, key[0])
            key == "×" -> operator(expr, '*')
            key == "÷" -> operator(expr, '/')
            key == "−" -> operator(expr, '-')
            else -> expr
        }
        return if (next.length > EXPRESSION_LIMIT) expr else next
    }

    /** The number being typed at the end of [expr] (after the last operator), "" when none. */
    private fun lastNumber(expr: String): String {
        var i = expr.length
        while (i > 0 && (expr[i - 1].isDigit() || expr[i - 1] == '.')) i--
        return expr.substring(i)
    }

    private fun digit(expr: String, d: Char): String {
        if (expr.endsWith('%')) return expr
        val n = lastNumber(expr)
        if (n.contains('.')) return if (n.substringAfter('.').length >= DECIMAL_DIGITS) expr else expr + d
        if (n == "0") return expr.dropLast(1) + d
        if (n.length >= WHOLE_DIGITS) return expr
        return expr + d
    }

    private fun point(expr: String): String {
        if (expr.endsWith('%')) return expr
        val n = lastNumber(expr)
        if (n.contains('.')) return expr
        return if (n.isEmpty()) "${expr}0." else "$expr."
    }

    private fun percent(expr: String): String {
        val last = expr.lastOrNull() ?: return expr
        return if (last.isDigit() || last == '.') expr + '%' else expr
    }

    private fun operator(expr: String, op: Char): String {
        if (expr.isEmpty() || expr == "-") return expr
        // Pressing another operator replaces the one just pressed.
        return if (expr.last() in OPERATORS) expr.dropLast(1) + op else expr + op
    }

    /** "=" puts the result in place of the expression, so it can be worked on further; a problem leaves the expression as it is. */
    private fun equals(expr: String): String {
        val r = evaluate(expr)
        val cents = r.cents ?: return expr
        if (r.problem == Problem.EMPTY || r.problem == Problem.DIVIDE_BY_ZERO) return expr
        val shown = AmountPad.typedOf(if (cents < 0) -cents else cents)
        return if (cents < 0) "-$shown" else if (cents == 0L) "" else shown
    }

    /** What [expr] comes to, and whether it can be used as an amount (above zero and at most [InputRules.AMOUNT_MAX]). */
    fun evaluate(expr: String): Result {
        val value = when (val v = value(expr)) {
            null -> return Result(null, Problem.EMPTY)
            Value.DivideByZero -> return Result(null, Problem.DIVIDE_BY_ZERO)
            is Value.Number -> v.q
        }
        val cents = (value.num * HUNDRED).divHalfUp(value.den)
        if (!cents.fitsLong()) return Result(null, if (cents.signum() < 0) Problem.NEGATIVE else Problem.TOO_LARGE)
        val c = cents.toLongExact()
        val problem = when {
            c < 0 -> Problem.NEGATIVE
            c == 0L -> Problem.ZERO
            c > InputRules.AMOUNT_MAX -> Problem.TOO_LARGE
            else -> null
        }
        return Result(c, problem)
    }

    /**
     * [expr] written for the screen: numbers grouped with the phone's marks ("1,234.5" in the US, "1.234,5" in Germany), and
     * × ÷ − + between them with thin spaces.
     */
    fun display(expr: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            if (c.isDigit() || c == '.') {
                var j = i
                while (j < expr.length && (expr[j].isDigit() || expr[j] == '.')) j++
                out.append(AmountPad.display(expr.substring(i, j)))
                i = j
                continue
            }
            when (c) {
                '+' -> out.append(" + ")
                '-' -> if (i == 0) out.append('−') else out.append(" − ")
                '*' -> out.append(" × ")
                '/' -> out.append(" ÷ ")
                '%' -> out.append('%')
            }
            i++
        }
        return out.toString()
    }

    // ---- Evaluation ----

    private val HUNDRED = BigInt.of(100)

    /** An exact fraction with a positive denominator. */
    private class Q(val num: BigInt, val den: BigInt) {
        operator fun plus(o: Q) = Q(num * o.den + o.num * den, den * o.den)
        operator fun minus(o: Q) = Q(num * o.den - o.num * den, den * o.den)
        operator fun times(o: Q) = Q(num * o.num, den * o.den)
        fun isZero() = num.signum() == 0
        /** Only called with a non-zero [o]. */
        operator fun div(o: Q): Q {
            val n = num * o.den
            val d = den * o.num
            return if (d.signum() < 0) Q(-n, -d) else Q(n, d)
        }
    }

    private sealed interface Value {
        class Number(val q: Q) : Value
        data object DivideByZero : Value
    }

    /** A number as typed, and whether a % followed it. */
    private class Factor(val q: Q, val percent: Boolean)

    /** One term between + and −: factors joined by * and /. */
    private class Term(val sign: Char, val factors: List<Factor>, val ops: List<Char>)

    private fun number(text: String): Q {
        val whole = text.substringBefore('.').ifEmpty { "0" }
        val fraction = if (text.contains('.')) text.substringAfter('.') else ""
        val digits = (whole + fraction).trimStart('0').ifEmpty { "0" }
        return Q(parse(digits), BigInt.of(10).pow(fraction.length))
    }

    private fun parse(digits: String): BigInt {
        var v = BigInt.of(0)
        val ten = BigInt.of(10)
        for (ch in digits) v = v * ten + BigInt.of((ch - '0').toLong())
        return v
    }

    /** Null when there is nothing to work out. */
    private fun value(expr: String): Value? {
        var text = expr
        // A trailing operator (or a lone minus) is ignored.
        while (text.isNotEmpty() && text.last() in OPERATORS) text = text.dropLast(1)
        if (text.isEmpty()) return null
        val negativeStart = text.startsWith('-')
        if (negativeStart) text = text.drop(1)
        if (text.isEmpty()) return null

        val terms = ArrayList<Term>()
        var sign = if (negativeStart) '-' else '+'
        var factors = ArrayList<Factor>()
        var ops = ArrayList<Char>()
        var i = 0
        while (i < text.length) {
            var j = i
            while (j < text.length && (text[j].isDigit() || text[j] == '.')) j++
            if (j == i) return null // two operators in a row never get stored; anything else is not an expression
            val q = number(text.substring(i, j))
            val pct = j < text.length && text[j] == '%'
            if (pct) j++
            factors.add(Factor(q, pct))
            if (j >= text.length) break
            when (val op = text[j]) {
                '*', '/' -> ops.add(op)
                '+', '-' -> { terms.add(Term(sign, factors, ops)); sign = op; factors = ArrayList(); ops = ArrayList() }
                else -> return null
            }
            i = j + 1
        }
        terms.add(Term(sign, factors, ops))

        val zero = Q(BigInt.of(0), BigInt.of(1))
        val hundred = Q(HUNDRED, BigInt.of(1))
        var sum = zero
        terms.forEachIndexed { index, term ->
            val single = term.factors.size == 1 && term.factors[0].percent
            val delta: Q = if (single && index > 0) {
                // 100 + 10%: a percent of everything before it.
                sum * term.factors[0].q / hundred
            } else {
                var acc = term.factors[0].let { if (it.percent) it.q / hundred else it.q }
                for (k in term.ops.indices) {
                    val f = term.factors[k + 1].let { if (it.percent) it.q / hundred else it.q }
                    acc = if (term.ops[k] == '*') acc * f else {
                        if (f.isZero()) return Value.DivideByZero
                        acc / f
                    }
                }
                acc
            }
            sum = if (term.sign == '-') sum - delta else sum + delta
        }
        return Value.Number(sum)
    }
}
