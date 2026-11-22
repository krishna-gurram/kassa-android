package app.kassa.money.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefundRulesTest {
    private val zone = TimeZone.UTC
    private fun at(y: Int, m: Int, d: Int) = startOfDayMillis(LocalDate(y, m, d), zone) + 12 * 3_600_000L

    private val electronics = Category(id = 1, name = "Electronics", kind = CategoryKind.EXPENSE, color = 0)
    private val phones = Category(id = 2, name = "Phones", kind = CategoryKind.EXPENSE, parentId = 1, color = 0)
    private val groceries = Category(id = 3, name = "Groceries", kind = CategoryKind.EXPENSE, color = 0)
    private val salary = Category(id = 4, name = "Salary", kind = CategoryKind.INCOME, color = 0)
    private val categories = listOf(electronics, phones, groceries, salary)

    private val card = Account(id = 10, name = "Travel card", type = AccountType.CREDIT_CARD, statementDay = 16, dueDay = 10)
    private val bank = Account(id = 11, name = "Checking", type = AccountType.CHECKING, openingBalance = 100_000)

    private val phone = Transaction(id = 1, kind = TxKind.EXPENSE, amount = 215_900, accountId = 10, categoryId = 2, epochMillis = at(2026, 11, 17), note = "Phone Duo")
    private fun refund(id: Long, amount: Long, of: Long?, day: Int = 19, account: Long = 10, category: Long = 2, note: String = "Old phone trade-in") =
        Transaction(id = id, kind = TxKind.REFUND, amount = amount, accountId = account, categoryId = category, epochMillis = at(2026, 11, day), note = note, refundOfId = of)

    @Test
    fun aRefundCreditsItsAccountLikeIncome() {
        val back = refund(2, 74_900, 1)
        assertEquals(74_900, back.effectOn(10))
        assertEquals(0, back.effectOn(11))
        // The card owed the phone; it owes 74,900 less after the refund.
        val balances = Balances.of(listOf(card, bank), listOf(phone, back))
        assertEquals(-141_000L, balances[10])
        assertEquals(balanceOf(card, listOf(phone, back)), balances[10])
        assertEquals(100_000L, balances[11])
    }

    @Test
    fun aRefundIsACreditInsideTheStatementCycleItPostsIn() {
        val back = refund(2, 74_900, 1)
        val withRefund = CardCycle.snapshot(card, listOf(phone, back), LocalDate(2026, 11, 20), zone)
        val without = CardCycle.snapshot(card, listOf(phone), LocalDate(2026, 11, 20), zone)
        assertEquals(without.totalBalance - 74_900, withRefund.totalBalance)
        assertEquals(74_900, CardPageRules.credits(10, listOf(phone, back)))
    }

    @Test
    fun spendingSeesARefundAsLessSpendingInItsCategoryOnItsOwnDateAndNeverAsIncome() {
        val back = refund(2, 74_900, 1)
        val counted = CountedSpending.apply(listOf(phone, back), emptyList(), emptyMap(), categories)
        val seen = counted.first { it.id == 2L }
        assertEquals(TxKind.EXPENSE, seen.kind)
        assertEquals(-74_900, seen.categoryAmount)
        assertTrue(RefundRules.isRefund(seen))
        assertFalse(RefundRules.isRefund(phone))
        val byTop = Spending.byTopCategory(counted, categories.associateBy { it.id }, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone)
        assertEquals(141_000L, byTop[1])
        assertEquals(141_000L, Patterns.spent(counted, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone))
        // Income never includes it.
        val saved = Patterns.saved(counted, LocalDate(2026, 11, 30), 1, zone, count = 1).single()
        assertEquals(0L, saved.income)
        // It counts on the day it posts: a refund in December does not touch November.
        val later = refund(3, 10_000, 1, day = 1).copy(epochMillis = at(2026, 12, 1))
        val both = CountedSpending.apply(listOf(phone, later), emptyList(), emptyMap(), categories)
        assertEquals(215_900L, Patterns.spent(both, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone))
        assertEquals(-10_000L, Patterns.spent(both, LocalDate(2026, 12, 1), LocalDate(2026, 12, 31), zone))
    }

    @Test
    fun withoutRefundsOrCountedPaymentsTheSameListComesBack() {
        val list = listOf(phone)
        assertTrue(CountedSpending.apply(list, emptyList(), emptyMap(), categories) === list)
    }

    @Test
    fun aCategoryMayGoBelowZeroWhenRefundsAreBigger() {
        val grocery = Transaction(id = 5, kind = TxKind.EXPENSE, amount = 5_000, accountId = 11, categoryId = 3, epochMillis = at(2026, 11, 2))
        val back = refund(6, 8_000, null, category = 3, account = 11)
        val counted = CountedSpending.apply(listOf(grocery, back), emptyList(), emptyMap(), categories)
        val byTop = Spending.byTopCategory(counted, categories.associateBy { it.id }, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone)
        assertEquals(-3_000L, byTop[3])
    }

    @Test
    fun netCostIsTheOwnShareMinusLinkedRefunds() {
        val a = refund(2, 74_900, 1)
        val b = refund(3, 10_000, 1)
        val other = refund(4, 99, null)
        val s = RefundRules.status(phone, listOf(a, b, other))
        assertEquals(215_900, s.paid)
        assertEquals(84_900, s.refunded)
        assertEquals(131_000, s.net)
        assertEquals(131_000, s.left)
        assertEquals(2, s.count)
        assertFalse(s.fullyRefunded)
        assertFalse(s.inFavour)
        assertEquals(393, s.refundedPermille)
        assertEquals(listOf(3L, 2L).sorted(), RefundRules.refundsOf(1, listOf(a, b, other)).map { it.id }.sorted())
        // The refund being edited is left out, so its own amount is not counted twice.
        assertEquals(10_000, RefundRules.status(phone, listOf(a, b), exceptId = 2).refunded)
    }

    @Test
    fun aSplitPurchaseIsRefundableInFullAndRefundsSplitLikeThePurchase() {
        // 354.58 on your card, split equally with Sam: your share 177.29, Sam owes you 177.29.
        val dinner = Transaction(id = 7, kind = TxKind.EXPENSE, amount = 35_458, accountId = 11, categoryId = 3, epochMillis = at(2026, 11, 10), myShare = 17_729)
        val lines = listOf(LoanEntry(id = 1, personId = 50, amount = 17_729, epochMillis = at(2026, 11, 10), transactionId = 7))
        val full = RefundRules.split(dinner, lines, 35_458)
        assertEquals(17_729, full.myPart)
        assertEquals(listOf(50L to -17_729L), full.lines)
        assertTrue(full.split)
        assertEquals(17_729L, full.storedShare)
        assertNull(full.payer)
        // An odd refund: Sam's part rounds half up, the remainder is yours, and the parts add up to the refund.
        val odd = RefundRules.split(dinner, lines, 10_001)
        assertEquals(listOf(50L to -5_001L), odd.lines)
        assertEquals(5_000, odd.myPart)
        val back = refund(8, 10_001, 7, category = 3, account = 11).copy(myShare = odd.storedShare)
        val s = RefundRules.status(dinner, listOf(back))
        assertEquals(35_458, s.paid)
        assertEquals(10_001, s.refunded)
        assertEquals(25_457, s.left)
        assertEquals(25_457, RefundRules.fullAmount(s))
        assertEquals(17_729, s.share)
        assertEquals(5_000, s.shareRefunded)
        assertEquals(12_729, s.net)
        assertTrue(s.isSplit)
        // Spending drops by your part only; the account is credited the whole refund.
        val counted = CountedSpending.apply(listOf(dinner, back), emptyList(), emptyMap(), categories)
        assertEquals(12_729L, Patterns.spent(counted, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone))
        assertEquals(10_001, back.effectOn(11))
        // What Sam owes: 177.29 less his part.
        val refundLines = odd.lines.map { (p, a) -> LoanEntry(personId = p, amount = a, epochMillis = back.epochMillis, transactionId = 8) }
        assertEquals(12_728L, personBalance(50, lines + refundLines, emptyList()))
    }

    @Test
    fun threeWayRoundingNeverLeavesYouBelowZero() {
        // 1.00 split between two others at 0.50 each: your share is 0. A 0.01 refund rounds each of theirs up.
        val tiny = Transaction(id = 9, kind = TxKind.EXPENSE, amount = 100, accountId = 11, categoryId = 3, epochMillis = at(2026, 11, 3), myShare = 0)
        val lines = listOf(
            LoanEntry(personId = 50, amount = 50, epochMillis = 0, transactionId = 9),
            LoanEntry(personId = 51, amount = 50, epochMillis = 0, transactionId = 9),
        )
        val r = RefundRules.split(tiny, lines, 1)
        assertEquals(0, r.myPart)
        assertEquals(-1L, r.lines.sumOf { it.second })
        // Lines of other entries are not the purchase's.
        assertEquals(RefundSplit(500, emptyList(), null, false), RefundRules.split(tiny.copy(id = 99), lines, 500))
    }

    @Test
    fun aRefundOfAPurchaseSomeoneElsePaidLowersYourShareAndWhatYouOweThem() {
        // Sam paid 90.00 and you owe him your 30.00.
        val gift = Transaction(id = 12, kind = TxKind.EXPENSE, amount = 9_000, accountId = null, personId = 50, categoryId = 3, epochMillis = at(2026, 11, 4), myShare = 3_000)
        val owe = listOf(LoanEntry(personId = 50, amount = -3_000, epochMillis = 0, transactionId = 12))
        val r = RefundRules.split(gift, owe, 4_500)
        assertEquals(1_500, r.myPart)
        assertEquals(50L, r.payer)
        assertEquals(listOf(50L to 1_500L), r.lines)
        // No account of yours: the refund carries the payer instead, like the purchase.
        val back = Transaction(id = 13, kind = TxKind.REFUND, amount = 4_500, accountId = null, personId = 50, categoryId = 3, epochMillis = at(2026, 11, 6), myShare = 1_500, refundOfId = 12)
        assertEquals(0, back.effectOn(11))
        assertEquals(-1_500L, personBalance(50, owe + LoanEntry(personId = 50, amount = 1_500, epochMillis = 0, transactionId = 13), emptyList()))
        val counted = CountedSpending.apply(listOf(gift, back), emptyList(), emptyMap(), categories)
        assertEquals(1_500L, Patterns.spent(counted, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), zone))
        assertEquals(1_500, RefundRules.status(gift, listOf(back)).net)
    }

    @Test
    fun aPurchaseThatWasNotSplitGivesTheWholeRefundToYou() {
        val r = RefundRules.split(phone, emptyList(), 74_900)
        assertEquals(RefundSplit(74_900, emptyList(), null, false), r)
        assertNull(r.storedShare)
        assertEquals(RefundSplit(500, emptyList(), null, false), RefundRules.split(null, emptyList(), 500))
    }

    @Test
    fun overRefundingIsAllowedAndOnlySaidQuietly() {
        val s = RefundRules.status(phone, listOf(refund(2, 200_000, 1)))
        assertTrue(RefundRules.isOverLeft(20_000, s))
        assertFalse(RefundRules.isOverLeft(15_900, s))
        val over = RefundRules.status(phone, listOf(refund(2, 200_000, 1), refund(3, 20_000, 1)))
        assertTrue(over.fullyRefunded)
        assertTrue(over.inFavour)
        assertEquals(-4_100, over.net)
        assertEquals(0, over.left)
        assertEquals(1000, over.refundedPermille)
    }

    @Test
    fun whatChangesIsTheCategoryMonthAndTheBalance() {
        val e = RefundRules.effect(categorySpent = 215_900, balance = -215_900, amount = 74_900)
        assertEquals(215_900, e.categoryBefore)
        assertEquals(141_000, e.categoryAfter)
        assertEquals(-215_900, e.balanceBefore)
        assertEquals(-141_000, e.balanceAfter)
    }

    @Test
    fun theLinkMustBeAnExpenseAndTheCategoryAnExpenseCategory() {
        assertNull(RefundRules.linkProblem(null, null))
        assertNull(RefundRules.linkProblem(1, phone))
        assertNotNull(RefundRules.linkProblem(1, null))
        assertNotNull(RefundRules.linkProblem(9, phone.copy(id = 9, kind = TxKind.INCOME)))
        assertNull(RefundRules.categoryProblem(2, categories))
        assertNotNull(RefundRules.categoryProblem(null, categories))
        assertNotNull(RefundRules.categoryProblem(4, categories))
        assertEquals(null, RefundRules.storedLink(TxKind.EXPENSE, 1))
        assertEquals(1L, RefundRules.storedLink(TxKind.REFUND, 1))
    }

    @Test
    fun aPurchaseWithRefundsStaysAnExpense() {
        assertNotNull(RefundRules.kindChangeProblem(TxKind.EXPENSE, TxKind.INCOME, 1))
        assertNull(RefundRules.kindChangeProblem(TxKind.EXPENSE, TxKind.EXPENSE, 1))
        assertNull(RefundRules.kindChangeProblem(TxKind.EXPENSE, TxKind.TRANSFER, 0))
        assertNull(RefundRules.kindChangeProblem(TxKind.REFUND, TxKind.INCOME, 0))
    }

    // ---------- the purchase picker ----------

    private fun expense(id: Long, amount: Long, day: LocalDate, note: String, account: Long = 10, category: Long = 3, myShare: Long? = null) =
        Transaction(id = id, kind = TxKind.EXPENSE, amount = amount, accountId = account, categoryId = category,
            epochMillis = startOfDayMillis(day, zone) + 3_600_000L, note = note, myShare = myShare)

    private val today = LocalDate(2026, 11, 21)
    private val groceriesBig = expense(20, 18_642, LocalDate(2026, 11, 8), "Warehouse groceries")
    private val household = expense(21, 9_830, LocalDate(2026, 10, 28), "Warehouse household")
    private val diapers = expense(22, 7_800, LocalDate(2026, 10, 20), "Diapers")
    private val fuel = expense(23, 5_210, LocalDate(2026, 11, 12), "Warehouse gas")
    private val old = expense(24, 6_120, LocalDate(2026, 8, 2), "Online order")
    private val otherCard = expense(25, 4_000, LocalDate(2026, 11, 15), "Bookshop", account = 11)
    private val income = Transaction(id = 26, kind = TxKind.INCOME, amount = 4_500, accountId = 10, categoryId = 4, epochMillis = at(2026, 11, 14))
    private val all = listOf(groceriesBig, household, diapers, fuel, old, otherCard, income)

    private fun pick(
        amount: Long = 0, note: String = "", query: String = "", cents: Long = 0, everything: Boolean = false, account: Long? = 10,
        refunds: List<Transaction> = emptyList(),
    ) = RefundPicking.candidates(all, refunds, categories, account, today, amount, note, query, cents, everything, zone)

    @Test
    fun byDefaultOnlyTheRefundsAccountAndTheLastSixtyDays() {
        val ids = pick().rows.map { it.purchase.id }
        // Newest first with nothing typed; the old one, the other account's and the income are left out.
        assertEquals(listOf(23L, 20L, 21L, 22L), ids)
        assertEquals(listOf(25L, 23L, 20L, 21L, 22L, 24L), pick(everything = true).rows.map { it.purchase.id })
        // With no account picked yet, every account in the window.
        assertEquals(listOf(25L, 23L, 20L, 21L, 22L), pick(account = null).rows.map { it.purchase.id })
    }

    @Test
    fun noteWordsComeFirstThenTheClosestAmountThenNewest() {
        val r = pick(amount = 4_500, note = "Warehouse return")
        assertEquals(listOf(23L, 21L, 20L, 22L), r.rows.map { it.purchase.id })
        assertEquals(23L, r.best)
        // No note: closest amount left first.
        assertEquals(listOf(23L, 22L, 21L, 20L), pick(amount = 4_500).rows.map { it.purchase.id })
        // Nothing matched by note or exact amount: no best match.
        assertNull(pick(amount = 4_500).best)
        assertEquals(22L, pick(amount = 7_800).best)
    }

    @Test
    fun aTypedAmountLeavesOutPurchasesWithLessLeftAndFullyRefundedOnesAreCounted() {
        val refunds = listOf(refund(30, 3_200, 22, category = 3), refund(31, 9_830, 21, category = 3))
        val r = pick(amount = 4_700, refunds = refunds)
        assertEquals(listOf(23L, 20L), r.rows.map { it.purchase.id })
        assertEquals(1, r.hiddenFullyRefunded)
        val partly = pick(refunds = refunds).rows.first { it.purchase.id == 22L }
        assertEquals(4_600, partly.status.left)
        assertEquals(7_800, partly.status.paid)
    }

    @Test
    fun searchMatchesNoteCategoryOrAmountAsPlainText() {
        assertEquals(listOf(22L), pick(query = "diap").rows.map { it.purchase.id })
        assertEquals(listOf(23L, 20L, 21L, 22L), pick(query = "groceries").rows.map { it.purchase.id })
        assertEquals(listOf(23L), pick(query = "52.10", cents = 5_210).rows.map { it.purchase.id })
        assertTrue(pick(query = "%").rows.isEmpty())
    }

    @Test
    fun noteWordsAreReadLoosely() {
        assertEquals(setOf("warehouse", "groceries"), RefundPicking.words("Warehouse groceries 11/08"))
        assertEquals(setOf("old", "phone", "trade", "in"), RefundPicking.words("Old phone trade-in"))
        assertTrue(RefundPicking.words("").isEmpty())
    }

    @Test
    fun theRefundPagePickerShowsTheLastSixtyDaysOnEveryAccountNewestFirst() {
        val r = RefundPicking.recent(all, emptyList(), categories, today, "", 0, zone)
        // The old one and the income are left out; no account is picked yet, so every account counts.
        assertEquals(listOf(25L, 23L, 20L, 21L, 22L), r.rows.map { it.purchase.id })
        assertNull(r.best)
    }

    @Test
    fun aSearchOnTheRefundPagePickerFindsOlderPurchasesAndHidesFullyRefundedOnes() {
        assertEquals(listOf(24L), RefundPicking.recent(all, emptyList(), categories, today, "online", 0, zone).rows.map { it.purchase.id })
        val refunds = listOf(refund(31, 9_830, 21, category = 3))
        val r = RefundPicking.recent(all, refunds, categories, today, "warehouse", 0, zone)
        assertEquals(listOf(23L, 20L), r.rows.map { it.purchase.id })
        assertEquals(1, r.hiddenFullyRefunded)
        // The refund being edited doesn't count against its own purchase.
        assertEquals(listOf(23L, 20L, 21L), RefundPicking.recent(all, refunds, categories, today, "warehouse", 0, zone, editingRefundId = 31).rows.map { it.purchase.id })
    }

    @Test
    fun theRefundPageTakesTheAccountAndCategoryFromThePurchase() {
        val gift = Transaction(id = 12, kind = TxKind.EXPENSE, amount = 9_000, accountId = null, personId = 50, categoryId = 3, epochMillis = at(2026, 11, 4), myShare = 3_000)
        assertEquals(50L, RefundForm.payerOf(gift))
        assertNull(RefundForm.payerOf(phone))
        assertEquals(10L, RefundForm.startAccount(phone))
        assertNull(RefundForm.startAccount(gift))
        assertNull(RefundForm.startAccount(null))
        assertEquals(2L, RefundForm.category(phone, 3))
        assertEquals(3L, RefundForm.category(null, 3))
        assertEquals(3L, RefundForm.category(phone.copy(categoryId = null), 3))
        assertNull(RefundForm.storedAccount(gift, 11))
        assertEquals(11L, RefundForm.storedAccount(phone, 11))
    }

    @Test
    fun theRefundPageAsksForCategoryThenAccountThenAmount() {
        assertEquals(RefundNeed.CATEGORY, RefundForm.needs(null, null, null, 0))
        assertEquals(RefundNeed.ACCOUNT, RefundForm.needs(null, 3, null, 0))
        assertEquals(RefundNeed.AMOUNT, RefundForm.needs(null, 3, 11, 0))
        assertNull(RefundForm.needs(null, 3, 11, 500))
        // A purchase brings its category; someone else's purchase needs no account of yours.
        assertEquals(RefundNeed.ACCOUNT, RefundForm.needs(phone, null, null, 500))
        val gift = Transaction(id = 12, kind = TxKind.EXPENSE, amount = 9_000, accountId = null, personId = 50, categoryId = 3, epochMillis = at(2026, 11, 4))
        assertNull(RefundForm.needs(gift, null, null, 500))
        assertEquals(RefundNeed.CATEGORY, RefundForm.needs(phone.copy(categoryId = null), null, 10, 500))
    }

    @Test
    fun fullIsWhatIsLeftOfThePurchase() {
        val status = RefundRules.status(phone, listOf(refund(2, 74_900, 1)))
        assertEquals(141_000L, RefundForm.startAmount(status))
        assertTrue(RefundForm.isFull(141_000, status))
        assertFalse(RefundForm.isFull(100, status))
        val whole = RefundRules.status(phone, listOf(refund(2, 215_900, 1)))
        assertEquals(0L, RefundForm.startAmount(whole))
        assertFalse(RefundForm.isFull(0, whole))
    }

    @Test
    fun thePreviewSplitsLikeThePurchaseAndMovesTheBalanceByTheWholeRefund() {
        val plain = RefundRules.preview(phone, emptyList(), 74_900, 300_000, -215_900)
        assertEquals(74_900L, plain.split.myPart)
        assertEquals(RefundEffect(300_000, 225_100, -215_900, -141_000), plain.effect)
        val gift = Transaction(id = 7, kind = TxKind.EXPENSE, amount = 35_458, accountId = 10, categoryId = 3, epochMillis = at(2026, 11, 13), myShare = 17_729)
        val lines = listOf(LoanEntry(personId = 50, amount = 17_729, epochMillis = 0, transactionId = 7))
        val split = RefundRules.preview(gift, lines, 35_458, 50_000, -100_000)
        assertEquals(17_729L, split.split.myPart)
        assertEquals(listOf(50L to -17_729L), split.split.lines)
        assertEquals(RefundEffect(50_000, 32_271, -100_000, -64_542), split.effect)
    }
}
