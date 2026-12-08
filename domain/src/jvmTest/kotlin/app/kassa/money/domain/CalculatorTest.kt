package app.kassa.money.domain

import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CalculatorTest {

    private fun type(vararg keys: String, from: String = ""): String = keys.fold(from) { e, k -> Calculator.press(e, k) }
    private fun cents(expr: String): Long? = Calculator.evaluate(expr).cents
    private fun problem(expr: String): Calculator.Problem? = Calculator.evaluate(expr).problem

    @Test
    fun timesAndDivideGoBeforePlusAndMinus() {
        assertEquals(1400L, cents("2+3*4"))
        assertEquals(1000L, cents("20-10/1"))
        assertEquals(700L, cents("1+2*3"))
        assertEquals(1050L, cents("10.5*2/2"))
        assertEquals(0L, cents("2*3-6"))
        assertEquals(2500L, cents("100/4"))
        assertEquals(333L, cents("10/3"))
        assertEquals(1000L, cents("10/3*3"))
    }

    @Test
    fun percentAfterPlusOrMinusIsOfWhatCameBefore() {
        assertEquals(11000L, cents("100+10%"))
        assertEquals(9000L, cents("100-10%"))
        assertEquals(16500L, cents("50+100+10%"))
        assertEquals(500L, cents("50*10%"))
        assertEquals(10L, cents("10%"))
        assertEquals(20000L, cents("200/100%"))
        assertEquals(10825L, cents("100+8.25%"))
    }

    @Test
    fun theResultRoundsHalfUpToCents() {
        assertEquals(1L, cents("0.005"))
        assertEquals(0L, cents("0.0049"))
        assertEquals(67L, cents("2/3"))
        assertEquals(101L, cents("1.005"))
        assertEquals(-1L, cents("-0.005"))
    }

    @Test
    fun divideByZeroHasNoResult() {
        assertEquals(Calculator.Problem.DIVIDE_BY_ZERO, problem("5/0"))
        assertEquals(Calculator.Problem.DIVIDE_BY_ZERO, problem("5/0.00"))
        assertEquals(Calculator.Problem.DIVIDE_BY_ZERO, problem("1+5/0*3"))
        assertEquals(null, cents("5/0"))
        assertEquals("5/0", type("=", from = "5/0"))
    }

    @Test
    fun onlyAnAmountAboveZeroAndUnderTheLimitCanBeUsed() {
        assertEquals(Calculator.Problem.EMPTY, problem(""))
        assertEquals(Calculator.Problem.ZERO, problem("5-5"))
        assertEquals(Calculator.Problem.NEGATIVE, problem("5-6"))
        assertEquals(-100L, cents("5-6"))
        assertTrue(Calculator.evaluate("99999999.99").usable)
        assertEquals(Calculator.Problem.TOO_LARGE, problem("99999999.99+0.01"))
        assertEquals(Calculator.Problem.TOO_LARGE, problem("9999999999*9999999999*9999999999"))
        assertEquals(Calculator.Problem.NEGATIVE, problem("-9999999999*9999999999*9999999999"))
        assertFalse(Calculator.evaluate("5/0").usable)
    }

    @Test
    fun anotherOperatorReplacesTheOneJustPressed() {
        assertEquals("5*", type("5", "+", "-", "*"))
        assertEquals("", type("+", "*"))
        assertEquals(1500L, cents(type("1", "0", "+", "-", "+", "5")))
    }

    @Test
    fun aTrailingOperatorIsIgnored() {
        assertEquals(1200L, cents("12+"))
        assertEquals(1200L, cents("12*"))
        assertEquals(1200L, cents("12."))
        assertEquals(1500L, cents("12+3+"))
    }

    @Test
    fun keysThatDoNotFitChangeNothing() {
        assertEquals("1.5", type("1", ".", "5", "."))
        assertEquals("0.", type("."))
        assertEquals("5+0.", type("5", "+", "."))
        assertEquals("5%", type("5", "%", "%", "3", "."))
        assertEquals("", type("%"))
        assertEquals("7", type("0", "7"))
        assertEquals("1.2345", type("1", ".", "2", "3", "4", "5", "6"))
        assertEquals("1234567890", type("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "1"))
        assertEquals("1200", type("1", "2", "00"))
        assertEquals("1.5", type("1", ".", "5", "x"))
    }

    @Test
    fun clearDeleteAndEquals() {
        assertEquals("", type("1", "+", "2", "C"))
        assertEquals("1+", type("1", "+", "2", "del"))
        assertEquals("3", type("1", "+", "2", "="))
        assertEquals("12.50", type("2", "5", "/", "2", "="))
        assertEquals("-1", type("=", from = "1-2"))
        assertEquals("", type("del", from = "-1"))
        assertEquals("-1+5", type("+", "5", from = "-1"))
        assertEquals(400L, cents("-1+5"))
        assertEquals("", type("=", from = "2-2"))
    }

    @Test
    fun itStartsWithWhatThePadTyped() {
        assertEquals("12.5", Calculator.start("12.50"))
        assertEquals("12", Calculator.start("12"))
        assertEquals("", Calculator.start(""))
        assertEquals("", Calculator.start("0"))
        assertEquals("0.5", Calculator.start("0.5"))
    }

    @Test
    fun thePhonesDecimalMarkIsReadAndWritten() {
        Money.withStyle(testStyle(Locale.GERMANY)) {
            assertEquals("1,5", type("1", ",", "5").let { Calculator.display(it) })
            assertEquals("1.5", type("1", ",", "5"))
            assertEquals("1.234,5 + 2 × 3", Calculator.display("1234.5+2*3"))
        }
        Money.withStyle(testStyle(Locale.US)) {
            assertEquals("1,234.5 + 2 × 3 − 4 ÷ 5%", Calculator.display("1234.5+2*3-4/5%"))
            assertEquals("−1", Calculator.display("-1"))
        }
        Money.withStyle(testStyle(Locale.forLanguageTag("en-IN"))) {
            assertEquals("12,34,567", Calculator.display("1234567"))
        }
    }

    @Test
    fun theExpressionStaysShort() {
        var e = ""
        repeat(100) { e = Calculator.press(Calculator.press(e, "9"), "+") }
        assertTrue(e.length <= Calculator.EXPRESSION_LIMIT)
    }
}
