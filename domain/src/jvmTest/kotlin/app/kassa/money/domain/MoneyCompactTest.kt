package app.kassa.money.domain

import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals

/** Short chart labels: [Money.formatCompact]. Tests run in the US style unless one names its own. */
class MoneyCompactTest {

    @After
    fun showAgain() {
        Money.hideAmounts = { false }
    }

    @Test
    fun underAThousandIsWholeUnits() {
        assertEquals("$0", Money.formatCompact(0))
        assertEquals("$220", Money.formatCompact(22_000))
        assertEquals("$220", Money.formatCompact(22_049))
        assertEquals("$221", Money.formatCompact(22_050))
        assertEquals("$999", Money.formatCompact(99_949))
    }

    @Test
    fun thousandsHaveOneDecimalBelowTenAndNoneFromTen() {
        assertEquals("$1k", Money.formatCompact(99_950))
        assertEquals("$1.7k", Money.formatCompact(170_000))
        assertEquals("$1.7k", Money.formatCompact(174_999))
        assertEquals("$1.8k", Money.formatCompact(175_000))
        assertEquals("$2k", Money.formatCompact(198_469))
        assertEquals("$10k", Money.formatCompact(999_999))
        assertEquals("$12k", Money.formatCompact(1_234_500))
        assertEquals("$123k", Money.formatCompact(12_345_600))
    }

    @Test
    fun millionsAndBillions() {
        // 999,999 would round to 1,000k: it is written as 1M.
        assertEquals("$1M", Money.formatCompact(99_999_900))
        assertEquals("$1.2M", Money.formatCompact(123_456_700))
        assertEquals("$12M", Money.formatCompact(1_234_567_800))
        assertEquals("$3B", Money.formatCompact(300_000_000_000))
        assertEquals("$1,234B", Money.formatCompact(123_400_000_000_000))
    }

    @Test
    fun negativesHaveARealMinusInFront() {
        assertEquals("−$1.7k", Money.formatCompact(-170_000))
        assertEquals("−$220", Money.formatCompact(-22_000))
        assertEquals("$0", Money.formatCompact(-40))
    }

    @Test
    fun thePhonesMarkAndDigitsAreUsed() {
        Money.withStyle(NumberStyle(',', '.', '0', false)) {
            assertEquals("$1,7k", Money.formatCompact(170_000))
            assertEquals("$1,2M", Money.formatCompact(123_456_700))
            assertEquals("$220", Money.formatCompact(22_000))
        }
        Money.withStyle(NumberStyle('٫', '٬', '٠', false)) {
            assertEquals("$١٫٧k", Money.formatCompact(170_000))
        }
    }

    @Test
    fun theSymbolOfTheCurrencyGoesInFront() {
        val inr = Currencies.byCode("INR")
        assertEquals(inr.symbol + "1.7k", Money.formatCompact(170_000, inr))
    }

    @Test
    fun hiddenIsTheMask() {
        Money.hideAmounts = { true }
        assertEquals(Money.MASK, Money.formatCompact(170_000))
        assertEquals(Money.MASK, Money.formatCompact(-170_000))
        assertEquals(Money.MASK, Money.formatCompact(0))
    }
}
