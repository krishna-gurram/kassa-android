package app.kassa.money.shared

import app.kassa.money.backup.BackupAccount
import app.kassa.money.backup.BackupCategory
import app.kassa.money.backup.BackupData
import app.kassa.money.backup.BackupLoanEntry
import app.kassa.money.backup.BackupPerson
import app.kassa.money.backup.BackupTransaction
import app.kassa.money.domain.Money
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What iOS reads of refunds through `LedgerView`: balances, Activity's totals and rows, the same figures as Android's. */
class RefundViewTest {
    private val noon = 43_200_000L
    private fun at(day: Int) = day * 86_400_000L + noon

    // Epoch days in January 2026: 12 Jan 20465, 14 Jan 20467, 15 Jan 20468; today is 20 Jan (20473).
    private val today = 20_473

    private fun data() = BackupData(
        createdAt = 0, monthStartDay = 1, currency = "USD",
        accounts = listOf(
            BackupAccount(1, "Checking", "CHECKING", null, 100_000, null, null, null, null, false, 1, null, null, null, null),
            BackupAccount(3, "Visa", "CREDIT_CARD", null, 0, 10, 28, null, null, false, 2, null, null, null, null),
        ),
        categories = listOf(BackupCategory(1, "Electronics", "EXPENSE", null, "emoji:📱", -16733696, true, false, 0)),
        transactions = listOf(
            BackupTransaction(1, "EXPENSE", 215_900, 3, null, 1, null, at(20_465), "Phone"),
            BackupTransaction(2, "REFUND", 74_900, 3, null, 1, null, at(20_467), "Trade-in", refundOfId = 1),
            BackupTransaction(3, "REFUND", 1_000, 1, null, 1, null, at(20_468), ""),
        ),
    )

    @Test
    fun aRefundCreditsItsAccount() {
        KassaCore.installDefaults()
        val view = LedgerView(data(), null)
        assertEquals(-141_000L, view.balances[3])
        assertEquals(101_000L, view.balances[1])
    }

    @Test
    fun activityIsNetOfRefundsAndShowsThemGreenWithAPlus() {
        KassaCore.installDefaults()
        val m = LedgerView(data(), null).activity(2026, 1, false, today, "UTC")
        assertEquals("$1,400.00", m.spendingText)
        assertEquals("$0.00", m.incomeText)
        val day15 = m.days.first { it.epochDay == 20_468 }
        assertEquals("+$10.00", day15.spentText)
        val unlinked = day15.entries.single()
        assertEquals(EntryKind.Refund, unlinked.kind)
        assertEquals("+$10.00", unlinked.amountText)
        assertEquals(Tone.Green, unlinked.amountTone)
        assertEquals("Electronics", unlinked.categoryName)
        assertEquals("", unlinked.myShareText)
        assertFalse(unlinked.editable)
        val phone = m.days.first { it.epochDay == 20_465 }.entries.single()
        assertEquals(EntryKind.Expense, phone.kind)
        assertEquals("$1,410.00", phone.amountText)
        assertEquals(Tone.Ink, phone.amountTone)
        assertEquals("$2,159.00", phone.refundPaidText)
        assertEquals("$749.00", phone.refundedText)
    }

    @Test
    fun hiddenMasksTheNetCostAndGivesNoColourAway() {
        KassaCore.installDefaults()
        val over = data().let { d -> d.copy(transactions = d.transactions + BackupTransaction(4, "REFUND", 200_000, 3, null, 1, null, at(20_468), "", refundOfId = 1)) }
        val shown = LedgerView(over, null).activity(2026, 1, false, today, "UTC")
        val phone = shown.days.first { it.epochDay == 20_465 }.entries.single()
        // Refunds came to more than was paid: the net cost is in your favour.
        assertEquals("+$590.00", phone.amountText)
        assertEquals(Tone.Green, phone.amountTone)
        val hidden = LedgerView(over, null).activity(2026, 1, true, today, "UTC")
        val masked = hidden.days.first { it.epochDay == 20_465 }.entries.single()
        assertEquals(Money.MASK, masked.amountText)
        assertEquals(Tone.Ink, masked.amountTone)
    }

    @Test
    fun theStoreSplitsARefundLikeItsPurchase() {
        // 354.58 on the card, Sam owes 177.29: a 100.01 refund gives Sam 50.01 (half up) and you the rest.
        val split = EntryBridge.refundSplit(35_458, true, 17_729, 3, 0, "7:17729", 10_001)
        assertEquals(true, split.hasShare)
        assertEquals(5_000L, split.myShare)
        assertEquals(listOf(SplitOwedData(7, -5_001)), split.lines)
        // Someone else paid: your part lowers what you owe them.
        val theirs = EntryBridge.refundSplit(9_000, true, 3_000, 0, 7, "7:-3000", 4_500)
        assertEquals(1_500L, theirs.myShare)
        assertEquals(listOf(SplitOwedData(7, 1_500)), theirs.lines)
        // Not split: the whole refund is yours, nothing to write.
        val plain = EntryBridge.refundSplit(2_000, false, 0, 3, 0, "", 500)
        assertEquals(false, plain.hasShare)
        assertEquals(emptyList(), plain.lines)
    }

    @Test
    fun aSplitPurchasesNetCostIsYourShareLessYourParts() {
        KassaCore.installDefaults()
        val d = data().copy(
            transactions = listOf(
                BackupTransaction(1, "EXPENSE", 35_458, 3, null, 1, null, at(20_465), "Dinner", myShare = 17_729),
                BackupTransaction(2, "REFUND", 10_001, 3, null, 1, null, at(20_467), "", myShare = 5_000, refundOfId = 1),
            ),
            people = listOf(BackupPerson(7, "Sam", false)),
            loans = listOf(BackupLoanEntry(1, 7, 17_729, at(20_465), "Dinner", 1), BackupLoanEntry(2, 7, -5_001, at(20_467), "", 2)),
        )
        val m = LedgerView(d, null).activity(2026, 1, false, today, "UTC")
        // Spending is your share less your part; the card got the whole refund.
        assertEquals("$127.29", m.spendingText)
        val dinner = m.days.first { it.epochDay == 20_465 }.entries.single()
        assertEquals("$127.29", dinner.amountText)
        assertEquals("$354.58", dinner.refundPaidText)
        assertEquals("$100.01", dinner.refundedText)
        assertEquals(-(35_458L - 10_001L), LedgerView(d, null).balances[3])
    }
}
