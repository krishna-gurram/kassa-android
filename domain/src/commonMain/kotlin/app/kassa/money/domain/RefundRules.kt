package app.kassa.money.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * Where a purchase stands with its refunds, in cents. [paid] is the person's own share of the purchase (`categoryAmount`, so a
 * split expense counts only what was theirs); [refunded] is what its linked refunds gave back so far.
 */
data class RefundStatus(val paid: Long, val refunded: Long, val count: Int) {
    /** What the purchase cost in the end: paid minus refunded. Below zero only when refunds came to more than was paid. */
    val net: Long get() = paid - refunded

    /** What can still be refunded before the purchase is fully refunded; never below zero. */
    val left: Long get() = (paid - refunded).coerceAtLeast(0L)

    val hasRefunds: Boolean get() = count > 0

    /** Nothing is left to refund. A purchase with refunds over what was paid is fully refunded too. */
    val fullyRefunded: Boolean get() = refunded >= paid

    /** Refunds came to more than was paid, so the net cost is in the person's favour (green with a plus, Style's colour rule). */
    val inFavour: Boolean get() = refunded > paid

    /** How much of [paid] was given back, in parts per thousand (0 to 1000): the progress bar. */
    val refundedPermille: Int
        get() = when {
            paid <= 0L -> if (refunded > 0L) 1000 else 0
            else -> ((refunded.coerceIn(0L, paid) * 1000L) / paid).toInt()
        }
}

/** What saving a refund changes: its category's spending for the month it posts in, and its account's balance. */
data class RefundEffect(val categoryBefore: Long, val categoryAfter: Long, val balanceBefore: Long, val balanceAfter: Long)

/**
 * The rules of a refund (kind [TxKind.REFUND]): money given back on a purchase, a return, trade-in or price match. The same on every
 * platform; plain Kotlin with JVM tests (`RefundRulesTest`).
 *
 * - A refund credits its account like income (`effectOn`, the SQL balance sums): a bank balance goes up, a card or debt owes less, and
 *   a card counts it as a credit inside the statement cycle it posts in.
 * - It is never income. It counts against spending in its expense category on its own date: [CountedSpending.apply] turns it into
 *   an EXPENSE whose share is minus its amount ([asSpending]), so every spending figure that sums `categoryAmount` of the counted
 *   list (Overview, Insights, category pages, budgets, Activity totals, Coach) is net of refunds. A category's net for a period may
 *   go below zero when refunds are bigger than its spending; nothing clamps it.
 * - It may name its purchase ([Transaction.refundOfId], an EXPENSE). A purchase's net cost is its own share minus its linked
 *   refunds ([status]). Refunding more than is left is allowed; the form only says so ([isOverLeft]).
 * - Old returns logged as INCOME stay INCOME: nothing converts them.
 */
object RefundRules {

    /** The default window of the purchase picker: purchases up to this many days before the refund. */
    const val PICKER_DAYS = 60

    /** True for a refund, as stored ([TxKind.REFUND]) or as spending sees it after [CountedSpending.apply] (an expense with a share below zero). */
    fun isRefund(t: Transaction): Boolean = t.kind == TxKind.REFUND || (t.kind == TxKind.EXPENSE && (t.myShare ?: 0L) < 0L)

    /**
     * [t], a refund, as spending sees it: an EXPENSE in the same category, on the same day, whose share is minus its amount, so sums of
     * `categoryAmount` go down by the refund. Same id, account, amount, note and link.
     */
    fun asSpending(t: Transaction): Transaction =
        if (t.kind != TxKind.REFUND) t else t.copy(kind = TxKind.EXPENSE, myShare = -t.amount, toAccountId = null, personId = null)

    /** The refunds linked to [purchaseId], newest first (ties by id), without [exceptId] (the refund being edited). */
    fun refundsOf(purchaseId: Long, refunds: Iterable<Transaction>, exceptId: Long? = null): List<Transaction> =
        refunds.filter { it.kind == TxKind.REFUND && it.refundOfId == purchaseId && it.id != exceptId }
            .sortedWith(compareByDescending<Transaction> { it.epochMillis }.thenByDescending { it.id })

    /** Every linked refund, by the id of its purchase. */
    fun byPurchase(refunds: Iterable<Transaction>): Map<Long, List<Transaction>> =
        refunds.filter { it.kind == TxKind.REFUND && it.refundOfId != null }.groupBy { it.refundOfId!! }

    /** Where [purchase] stands with its linked refunds, leaving out [exceptId] (the refund being edited, so its own amount is not counted twice). */
    fun status(purchase: Transaction, refunds: Iterable<Transaction>, exceptId: Long? = null): RefundStatus {
        val mine = refundsOf(purchase.id, refunds, exceptId)
        return RefundStatus(purchase.categoryAmount, mine.sumOf { it.amount }, mine.size)
    }

    /** A refund of [amount] is bigger than what is left of the purchase: allowed, but the form says so quietly. */
    fun isOverLeft(amount: Long, status: RefundStatus): Boolean = amount > 0L && amount > status.left

    /** The amount "Full" fills in: what is left to refund. */
    fun fullAmount(status: RefundStatus): Long = status.left

    /**
     * What saving a refund of [amount] changes. [categorySpent] is the spending of its top-level category in the budget month it posts
     * in, and [balance] its account's balance, both without the refund being edited (if any). The account's balance goes up by the
     * amount whatever its kind: on a card or debt that is what is owed going down.
     */
    fun effect(categorySpent: Long, balance: Long, amount: Long): RefundEffect =
        RefundEffect(categorySpent, categorySpent - amount, balance, balance + amount)

    /** The problem with linking a refund to [purchase] (looked up from [refundOfId]); null when the link is fine or there is none. */
    fun linkProblem(refundOfId: Long?, purchase: Transaction?): String? = when {
        refundOfId == null -> null
        purchase == null -> "That purchase isn't there any more."
        purchase.kind != TxKind.EXPENSE -> "A refund can only be for an expense."
        else -> null
    }

    /** A refund's category must be an expense category (a subcategory is fine): it reduces spending there. */
    fun categoryProblem(categoryId: Long?, categories: List<Category>): String? = when {
        categoryId == null -> "Pick a category."
        categories.none { it.id == categoryId && it.kind == CategoryKind.EXPENSE } -> "Pick the expense category this refund reduces."
        else -> null
    }

    /**
     * Whether an entry may change kind: an expense that refunds still point at stays an expense ([refundCount] of them), so they
     * never end up linked to income or a transfer. Null when the change is fine.
     */
    fun kindChangeProblem(before: TxKind, after: TxKind, refundCount: Int): String? =
        if (before == TxKind.EXPENSE && after != TxKind.EXPENSE && refundCount > 0) "This purchase has refunds. Delete them first, or keep it an expense." else null

    /**
     * A spending figure as text. Refunds can take a period's spending below zero; that is in the person's favour, so it reads as a plus
     * (green, Style's colour rule) and never as a minus, and nothing clamps it. While hidden it is the mask like any amount.
     */
    fun spendingText(cents: Long, wholeDollars: Boolean = false): String =
        if (cents < 0L) Money.format(-cents, wholeDollars = wholeDollars, showPlus = true) else Money.format(cents, wholeDollars = wholeDollars)

    /** The link a saved entry keeps: only a refund has one. */
    fun storedLink(kind: TxKind, refundOfId: Long?): Long? = if (kind == TxKind.REFUND) refundOfId else null
}

/**
 * The purchase picker of a refund ("Choose purchase"): which expenses it offers and in which order. Plain Kotlin with JVM tests.
 *
 * Offered: EXPENSE entries that are not fully refunded and, when an amount is typed, have at least that much left to refund. By
 * default only the refund's own account (when one is picked) and the [RefundRules.PICKER_DAYS] days up to the refund's date; the
 * "All accounts, any date" chip drops both. Best match first: the most note words shared with the refund's note (loose, as
 * [Repeats.key] reads notes; no brand is recognised), then the amount left closest to the typed amount, then newest; ties by id.
 * The search box matches note, category and parent category (as typed text, never a pattern: [SearchText]) or the exact amount.
 */
object RefundPicking {

    data class Row(val purchase: Transaction, val status: RefundStatus, val score: Int)

    /** [rows] in order; [best] is the first row when it matched by note or by exact amount; [hiddenFullyRefunded] counts the fully refunded purchases left out. */
    data class Result(val rows: List<Row>, val best: Long?, val hiddenFullyRefunded: Int)

    fun candidates(
        expenses: List<Transaction>,
        refunds: List<Transaction>,
        categories: List<Category>,
        accountId: Long?,
        refundDay: LocalDate,
        amount: Long,
        note: String,
        query: String,
        queryCents: Long,
        everything: Boolean,
        zone: TimeZone,
        editingRefundId: Long? = null,
    ): Result {
        val byId = categories.associateBy { it.id }
        val from = refundDay.minusDays(RefundRules.PICKER_DAYS)
        val inScope = expenses.filter { t ->
            t.kind == TxKind.EXPENSE && (everything || (
                (accountId == null || t.accountId == accountId) &&
                    dateOfMillis(t.epochMillis, zone).let { d -> !d.isBefore(from) && !d.isAfter(refundDay) }
                ))
        }
        val searched = if (query.isBlank()) inScope else inScope.filter { t ->
            val cat = t.categoryId?.let { byId[it] }
            val parent = cat?.parentId?.let { byId[it] }
            val fields = listOfNotNull(t.note, cat?.name, parent?.name)
            SearchText.matches(query, fields, t.amount, queryCents) || (queryCents > 0L && t.categoryAmount == queryCents)
        }
        val linked = RefundRules.byPurchase(refunds.filter { it.id != editingRefundId })
        var hidden = 0
        val rows = ArrayList<Row>()
        val words = words(note)
        for (t in searched) {
            val mine = linked[t.id].orEmpty()
            val status = RefundStatus(t.categoryAmount, mine.sumOf { it.amount }, mine.size)
            if (status.fullyRefunded) { hidden++; continue }
            if (amount > 0L && status.left < amount) continue
            rows.add(Row(t, status, shared(words, words(t.note))))
        }
        val ordered = rows.sortedWith(
            compareByDescending<Row> { it.score }
                .thenBy { if (amount > 0L) kotlin.math.abs(it.status.left - amount) else 0L }
                .thenByDescending { it.purchase.epochMillis }
                .thenBy { it.purchase.id },
        )
        val first = ordered.firstOrNull()
        val best = first?.takeIf { it.score > 0 || (amount > 0L && it.status.left == amount) }?.purchase?.id
        return Result(ordered, best, hidden)
    }

    /** A note's words as notes are compared ([Repeats.key]: lowercase, trailing months, years and numbers dropped), two letters or more. */
    fun words(note: String): Set<String> {
        val out = LinkedHashSet<String>()
        val word = StringBuilder()
        for (c in Repeats.key(note) + " ") {
            if (c.isLetterOrDigit()) word.append(c)
            else {
                if (word.length >= 2) out.add(word.toString())
                word.clear()
            }
        }
        return out
    }

    private fun shared(a: Set<String>, b: Set<String>): Int = if (a.isEmpty() || b.isEmpty()) 0 else a.count { it in b }
}
