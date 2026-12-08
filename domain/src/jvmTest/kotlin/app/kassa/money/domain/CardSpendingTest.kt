package app.kassa.money.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardSpendingTest {

    private val zone = TimeZone.UTC
    private val today = LocalDate(2026, 11, 20)
    private val cardId = 10L
    private val bank = 1L

    // Statement on the 16th, due on the 10th of the next month. Owed 250.00 before the first entry.
    private val card = Account(id = cardId, name = "Card", type = AccountType.CREDIT_CARD, openingBalance = -25_000, statementDay = 16, dueDay = 10)

    private val groceries = Category(id = 100, name = "Groceries", kind = CategoryKind.EXPENSE, color = 0, sortOrder = 1)
    private val dining = Category(id = 200, name = "Dining", kind = CategoryKind.EXPENSE, color = 0, sortOrder = 2)
    private val coffee = Category(id = 201, name = "Coffee", kind = CategoryKind.EXPENSE, parentId = 200, color = 0)
    private val fees = Category(id = 300, name = "Card fees", kind = CategoryKind.EXPENSE, color = 0, sortOrder = 3)
    private val categories = listOf(groceries, dining, coffee, fees)

    private var nextId = 1L
    private fun at(date: String) = millisAt(LocalDate.parse(date), 12, 0, zone)
    private fun charge(date: String, cents: Long, category: Long?, note: String = "", myShare: Long? = null) =
        Transaction(id = nextId++, kind = TxKind.EXPENSE, amount = cents, accountId = cardId, categoryId = category, epochMillis = at(date), note = note, myShare = myShare)
    private fun refund(date: String, cents: Long, category: Long?, of: Long? = null) =
        Transaction(id = nextId++, kind = TxKind.REFUND, amount = cents, accountId = cardId, categoryId = category, epochMillis = at(date), refundOfId = of)
    private fun payment(date: String, cents: Long) =
        Transaction(id = nextId++, kind = TxKind.TRANSFER, amount = cents, accountId = bank, toAccountId = cardId, epochMillis = at(date), note = "Card payment")

    private val history: List<Transaction> = run {
        val coffeeShop = 201L
        listOf(
            // Statement that closed on 16 Sep: 16 Aug to 15 Sep.
            charge("2026-08-20", 4_000, 100, "Corner market"),
            charge("2026-09-15", 1_000, coffeeShop, "Coffee shop"),
            // Statement that closed on 16 Oct: 16 Sep to 15 Oct (the statement date belongs to the next one).
            charge("2026-09-16", 6_000, 100, "Corner market 0916"),
            payment("2026-09-25", 30_000),
            charge("2026-10-01", 450, coffeeShop, "Coffee shop"),
            charge("2026-10-03", 12_000, 100, "Corner market"),
            // Last statement, closed on 16 Nov: 16 Oct to 15 Nov.
            charge("2026-10-16", 500, coffeeShop, "Coffee shop"),
            charge("2026-10-20", 20_000, 200, "Dinner", myShare = 10_000),
            payment("2026-10-28", 18_450),
            charge("2026-11-02", 3_500, 100, "Corner market #44"),
            charge("2026-11-05", 600, coffeeShop, "coffee shop"),
            charge("2026-11-14", 3_900, 300, "Annual fee"),
            Transaction(id = nextId++, kind = TxKind.ADJUST_OUT, amount = 100, accountId = cardId, epochMillis = at("2026-11-08")),
            Transaction(id = nextId++, kind = TxKind.TRANSFER, amount = 2_000, accountId = cardId, toAccountId = bank, epochMillis = at("2026-11-09"), note = "Cash"),
            Transaction(id = nextId++, kind = TxKind.INCOME, amount = 700, accountId = cardId, epochMillis = at("2026-11-10"), note = "Cashback"),
            // This cycle: from 16 Nov.
            charge("2026-11-16", 2_500, 100, "Corner market"),
            charge("2026-11-18", 800, coffeeShop, "Coffee shop"),
            payment("2026-11-19", 5_000),
            // Dated ahead: not in this cycle yet, as on the card page.
            charge("2026-11-25", 9_900, 100, "Corner market"),
        )
    }

    private val refunds: List<Transaction> = listOf(
        refund("2026-11-12", 1_200, 100, of = history[9].id),
        refund("2026-11-17", 300, 201),
    )

    private val all = history + refunds
    private val counted = CountedSpending.apply(all, emptyList(), emptyMap(), categories)
    private fun snapshot() = CardCycle.snapshot(card, all, today, zone, balance = balanceOf(card, all))

    @Test
    fun aStatementRunsUpToTheDayBeforeItsStatementDate() {
        val last = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        assertEquals(LocalDate(2026, 10, 16), last.from)
        assertEquals(LocalDate(2026, 11, 16), last.until)
        assertEquals(LocalDate(2026, 11, 15), last.lastDay)
        assertTrue(!last.holds(LocalDate(2026, 11, 16)))
        val cycle = CardSpending.span(CardSpending.THIS_CYCLE, 16, today)
        assertEquals(LocalDate(2026, 11, 16), cycle.from)
        assertEquals(today, cycle.lastDay)
        val two = CardSpending.span(CardSpending.Range.Statement(2), 16, today)
        assertEquals(LocalDate(2026, 9, 16), two.from)
        assertEquals(LocalDate(2026, 10, 16), two.until)
        val six = CardSpending.span(CardSpending.Range.SixMonths, 16, today)
        assertEquals(LocalDate(2026, 5, 16), six.from)
        assertEquals(LocalDate(2026, 11, 16), six.until)
        assertEquals(LocalDate(2026, 12, 10), CardSpending.dueOf(card, 1, today))
        assertEquals(LocalDate(2026, 11, 10), CardSpending.dueOf(card, 2, today))
    }

    @Test
    fun aShortMonthStatementFollowsTheCardCycle() {
        // A statement on the 31st closes on the last day of a short month.
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 31, LocalDate(2026, 3, 5))
        assertEquals(LocalDate(2026, 1, 31), span.from)
        assertEquals(LocalDate(2026, 2, 28), span.until)
    }

    @Test
    fun theLastStatementAddsUpToTheCardsStatement() {
        val s = snapshot()
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val a = CardSpending.addsUp(card, all, span, zone)
        assertEquals(a.total, a.start + a.charges - a.refunds - a.payments + a.other)
        assertEquals(s.statementTotal, a.total)
        // Lines: 500 + 20,000 + 3,500 + 600 + 3,900 charged; 1,200 refunded; 18,450 paid + 700 cashback; 100 corrected + 2,000 cash out.
        assertEquals(28_500, a.charges)
        assertEquals(5, a.chargeCount)
        assertEquals(1_200, a.refunds)
        assertEquals(1, a.refundCount)
        assertEquals(19_150, a.payments)
        assertEquals(2, a.paymentCount)
        assertEquals(2_100, a.other)
        // Left from the statement before is what the card page showed as that statement.
        val before = CardSpending.addsUp(card, all, CardSpending.span(CardSpending.Range.Statement(2), 16, today), zone)
        assertEquals(before.total, a.start)
    }

    @Test
    fun thisCycleAddsUpToTheTotalBalance() {
        val s = snapshot()
        val a = CardSpending.addsUp(card, all, CardSpending.span(CardSpending.THIS_CYCLE, 16, today), zone)
        assertEquals(s.statementTotal, a.start)
        assertEquals(s.totalBalance, a.total)
        assertEquals(s.outstanding, a.charges)
        assertEquals(s.paidSinceClose, a.payments + a.refunds)
        assertEquals(0, a.other)
    }

    @Test
    fun everyStatementAddsUpWithTheOneBefore() {
        // Owed at the start of each statement is what the one before ended on, back to the opening balance.
        var start = 25_000L
        for (back in 4 downTo 1) {
            val a = CardSpending.addsUp(card, all, CardSpending.span(CardSpending.Range.Statement(back), 16, today), zone)
            assertEquals(start, a.start, "statement $back")
            assertEquals(a.total, a.start + a.charges - a.refunds - a.payments + a.other)
            start = a.total
        }
    }

    @Test
    fun chargedCountsTheWholeAmountLessRefunds() {
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val c = CardSpending.charged(cardId, counted, span, zone)
        assertEquals(28_500, c.charges)
        assertEquals(1_200, c.refunds)
        assertEquals(27_300, c.net)
        assertEquals(5, c.chargeCount)
        assertEquals(1, c.refundCount)
    }

    @Test
    fun categoriesAreLargestFirstAndAddUpToWhatWasCharged() {
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val lines = CardSpending.byCategory(cardId, counted, span, categories, zone)
        assertEquals(listOf<Long?>(200, 300, 100), lines.map { it.categoryId })
        // Dining is the whole 200.00 dinner (split, but the card paid all of it) plus the coffees under it.
        assertEquals(21_100, lines[0].amount)
        assertEquals(3, lines[0].count)
        assertEquals(3_900, lines[1].amount)
        // Groceries: 35.00 less the 12.00 refund.
        assertEquals(2_300, lines[2].amount)
        assertEquals(1, lines[2].count)
        assertEquals(CardSpending.charged(cardId, counted, span, zone).net, lines.sumOf { it.amount })
        assertEquals(773, lines[0].permille)
    }

    @Test
    fun aCategoryCanEndBelowZeroAndNoCategoryComesLast() {
        val span = CardSpending.span(CardSpending.THIS_CYCLE, 16, today)
        val extra = counted + CountedSpending.apply(listOf(charge("2026-11-19", 50, null, "Parking")), emptyList(), emptyMap(), categories)
        val lines = CardSpending.byCategory(cardId, extra, span, categories, zone)
        assertEquals(listOf<Long?>(100, 200, null), lines.map { it.categoryId })
        assertEquals(500, lines[1].amount) // 8.00 coffee less the 3.00 refund
        assertEquals(50, lines[2].amount)
    }

    @Test
    fun biggestChargesAndMostOften() {
        val six = CardSpending.span(CardSpending.Range.SixMonths, 16, today)
        val big = CardSpending.biggest(cardId, counted, six, zone)
        assertEquals(listOf(20_000L, 12_000L, 6_000L, 4_000L, 3_900L), big.map { it.amount })
        val often = CardSpending.mostOften(cardId, counted, six, zone)
        assertEquals(listOf("corner market", "coffee shop"), often.map { it.key })
        assertEquals(4, often[0].count)
        assertEquals(25_500, often[0].total)
        assertEquals("Corner market", often[0].name)
        assertEquals(4, often[1].count)
        assertEquals(2_550, often[1].total)
        // Refunds are never a biggest charge or a "most often".
        assertTrue(big.none { RefundRules.isRefund(it) })
    }

    @Test
    fun barsAndAboutAStatement() {
        val bars = CardSpending.bars(card, counted, today, zone)
        assertEquals(listOf(6, 5, 4, 3, 2, 1), bars.map { it.back })
        assertEquals(listOf(0L, 0L, 0L, 5_000L, 18_450L, 27_300L), bars.map { it.charged })
        // Only statements after the first entry (20 Aug) count: 16 Jul to 15 Aug does not.
        val oldest = CardSpending.oldest(all, zone)
        assertEquals(LocalDate(2026, 8, 20), oldest)
        assertEquals(16_917, CardSpending.perStatement(bars, oldest))
        assertNull(CardSpending.perStatement(bars, null))
        assertNull(CardSpending.perStatement(bars, LocalDate(2027, 1, 1)))
    }

    @Test
    fun customRangesIncludeBothDays() {
        val r = CardSpending.custom(LocalDate(2026, 11, 14).toEpochDay(), LocalDate(2026, 11, 2).toEpochDay())
        val span = CardSpending.span(r, 16, today)
        assertEquals(LocalDate(2026, 11, 2), span.from)
        assertEquals(LocalDate(2026, 11, 14), span.lastDay)
        assertEquals(3_500L + 600 + 3_900 - 1_200, CardSpending.charged(cardId, counted, span, zone).net)
        assertEquals(LocalDate(2026, 10, 22).toEpochDay(), CardSpending.defaultCustom(today).fromDay)
    }

    @Test
    fun theFilterListsOneCategoryOrOneNote() {
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val groceryRows = CardSpending.entries(cardId, counted, span, categories, zone, CardSpending.Filter.Category(100))
        assertEquals(listOf(refunds[0].id, history[9].id), groceryRows.map { it.id })
        val coffeeRows = CardSpending.entries(cardId, counted, span, categories, zone, CardSpending.Filter.Note("coffee shop"))
        assertEquals(listOf(history[10].id, history[6].id), coffeeRows.map { it.id })
    }

    @Test
    fun rangesAndFiltersSurviveAsText() {
        val ranges = listOf(CardSpending.LAST_STATEMENT, CardSpending.THIS_CYCLE, CardSpending.Range.Statement(4), CardSpending.Range.SixMonths, CardSpending.Range.Custom(20_000, 20_030))
        for (r in ranges) assertEquals(r, CardSpending.decode(CardSpending.encode(r)))
        assertEquals(CardSpending.LAST_STATEMENT, CardSpending.decode("nonsense"))
        assertEquals(CardSpending.Range.Custom(5, 9), CardSpending.decode("c9:5"))
        val filters = listOf(null, CardSpending.Filter.Category(4), CardSpending.Filter.Category(null), CardSpending.Filter.Note("corner market"))
        for (f in filters) assertEquals(f, CardSpending.decodeFilter(CardSpending.encodeFilter(f)))
    }

    @Test
    fun theStepperReachesTheStatementWithTheFirstEntry() {
        // First entry 20 Aug: statement 3 (16 Aug to 15 Sep) holds it.
        assertEquals(3, CardSpending.oldestBack(16, today, CardSpending.oldest(all, zone)))
        assertEquals(1, CardSpending.oldestBack(16, today, null))
        assertEquals(1, CardSpending.oldestBack(16, today, LocalDate(2026, 11, 18)))
        assertEquals(CardSpending.MAX_BACK, CardSpending.oldestBack(16, today, LocalDate(1990, 1, 1)))
    }

    @Test
    fun vsLastStatementIsTheChangeInBalance() {
        fun total(back: Int) = CardSpending.addsUp(card, all, CardSpending.span(CardSpending.Range.Statement(back), 16, today), zone).total
        assertEquals(total(1) - total(2), CardSpending.vsLastStatement(card, all, 1, today, zone))
        assertEquals(total(0) - total(1), CardSpending.vsLastStatement(card, all, 0, today, zone))
        assertEquals(total(2) - total(3), CardSpending.vsLastStatement(card, all, 2, today, zone))
        // The statement before the first one ended before the card's first entry: nothing to compare with.
        assertNull(CardSpending.vsLastStatement(card, all, 3, today, zone))
        assertNull(CardSpending.vsLastStatement(card, emptyList(), 1, today, zone))
    }

    @Test
    fun theHeroBarHasEveryLineThatIsNotZero() {
        val a = CardSpending.addsUp(card, all, CardSpending.span(CardSpending.LAST_STATEMENT, 16, today), zone)
        val parts = CardSpending.parts(a)
        assertEquals(
            listOf(CardSpending.Part.START, CardSpending.Part.CHARGES, CardSpending.Part.REFUNDS, CardSpending.Part.PAYMENTS, CardSpending.Part.OTHER),
            parts.map { it.first },
        )
        assertEquals(listOf(a.start, 28_500L, 1_200L, 19_150L, 2_100L), parts.map { it.second })
        // A credit counts by its size; zero lines are left out.
        val credit = CardSpending.AddsUp(-500, 0, 0, 0, 0, 0, 0, 0, -500)
        assertEquals(listOf(CardSpending.Part.START to 500L), CardSpending.parts(credit))
    }

    @Test
    fun theHighestStatementIsTheNewerOnOnATie() {
        val bars = CardSpending.bars(card, counted, today, zone)
        assertEquals(1, CardSpending.highest(bars)?.back)
        val span = bars[0].span
        val tie = listOf(CardSpending.StatementBar(3, span, 900), CardSpending.StatementBar(2, span, 900), CardSpending.StatementBar(1, span, 100))
        assertEquals(2, CardSpending.highest(tie)?.back)
        assertNull(CardSpending.highest(listOf(CardSpending.StatementBar(1, span, 0), CardSpending.StatementBar(2, span, -50))))
    }

    @Test
    fun onlyAStatementHasAStatementBefore() {
        val last = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val two = CardSpending.span(CardSpending.Range.Statement(2), 16, today)
        assertEquals(two, CardSpending.previousStatement(16, last, today))
        assertEquals(last, CardSpending.previousStatement(16, CardSpending.span(CardSpending.THIS_CYCLE, 16, today), today))
        assertNull(CardSpending.previousStatement(16, CardSpending.span(CardSpending.Range.SixMonths, 16, today), today))
        assertNull(CardSpending.previousStatement(16, CardSpending.spanOf(LocalDate(2026, 11, 2).toEpochDay(), LocalDate(2026, 11, 14).toEpochDay()), today))
        // The entries page gets its span back from epoch days.
        assertEquals(last, CardSpending.spanOf(last.lastDay.toEpochDay(), last.from.toEpochDay()))
    }

    @Test
    fun aPickedCategoryOrNoteHasItsOwnFigures() {
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val groceries = CardSpending.Filter.Category(100)
        val p = CardSpending.picked(cardId, counted, span, categories, zone, groceries)
        // 35.00 less the 12.00 refund, two rows, 23.00 of 273.00.
        assertEquals(CardSpending.Picked(2_300, 2, 84), p)
        assertEquals(CardSpending.byCategory(cardId, counted, span, categories, zone).first { it.categoryId == 100L }.amount, p.amount)
        // The statement before: 60.00 + 120.00 of groceries.
        assertEquals(18_000, CardSpending.lastStatementAmount(card, counted, span, categories, zone, groceries, today))
        assertNull(CardSpending.lastStatementAmount(card, counted, CardSpending.span(CardSpending.Range.SixMonths, 16, today), categories, zone, groceries, today))
        val coffee = CardSpending.Filter.Note("coffee shop")
        assertEquals(CardSpending.Picked(1_100, 2, 40), CardSpending.picked(cardId, counted, span, categories, zone, coffee))
        assertEquals(Repeats.name(history[10].note), CardSpending.noteName(cardId, counted, span, zone, "coffee shop"))
        assertEquals("gone", CardSpending.noteName(cardId, counted, span, zone, "gone"))
    }

    @Test
    fun entriesGroupByDayNewestFirst() {
        val span = CardSpending.span(CardSpending.LAST_STATEMENT, 16, today)
        val rows = CardSpending.entries(cardId, counted, span, categories, zone, CardSpending.Filter.Category(100))
        val days = CardSpending.byDay(cardId, rows, zone)
        assertEquals(listOf(LocalDate(2026, 11, 12), LocalDate(2026, 11, 2)), days.map { it.day })
        assertEquals(listOf(-1_200L, 3_500L), days.map { it.amount })
        assertEquals(rows, days.flatMap { it.entries })
    }
}
