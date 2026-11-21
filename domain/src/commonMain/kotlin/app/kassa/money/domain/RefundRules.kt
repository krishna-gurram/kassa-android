package app.kassa.money.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * Where a purchase stands with its refunds, in cents. [paid] is the whole amount charged (`amount`) and [refunded] what its linked
 * refunds gave back so far, in total: that is what can be refunded. [share] is the person's own share of the purchase
 * (`categoryAmount`; the whole amount unless it was split) and [shareRefunded] their parts of those refunds (each refund's own
 * `myShare`, see [RefundRules.split]), which is what spending and the net cost read.
 */
data class RefundStatus(val paid: Long, val refunded: Long, val count: Int, val share: Long = paid, val shareRefunded: Long = refunded) {
    /** What the purchase cost the person in the end: their share minus their parts of its refunds. Below zero only when those parts came to more. */
    val net: Long get() = share - shareRefunded

    /** The purchase was split, so the person's share differs from what was charged. */
    val isSplit: Boolean get() = share != paid

    /** What can still be refunded before the purchase is fully refunded; never below zero. */
    val left: Long get() = (paid - refunded).coerceAtLeast(0L)

    val hasRefunds: Boolean get() = count > 0

    /** Nothing is left to refund. A purchase with refunds over what was paid is fully refunded too. */
    val fullyRefunded: Boolean get() = refunded >= paid

    /** The person's parts of the refunds came to more than their share, so the net cost is in their favour (green with a plus, Style's colour rule). */
    val inFavour: Boolean get() = net < 0L

    /** How much of [paid] was given back, in parts per thousand (0 to 1000): the progress bar. */
    val refundedPermille: Int
        get() = when {
            paid <= 0L -> if (refunded > 0L) 1000 else 0
            else -> ((refunded.coerceIn(0L, paid) * 1000L) / paid).toInt()
        }
}

/**
 * How a refund of a purchase splits, in the same proportions as the purchase. [myPart] is the person's own part (stored as the refund's
 * `myShare` when [split], and what spending drops by); [lines] are the `loan_entries` to write tied to the refund (person to amount,
 * the opposite direction of the purchase's lines); [payer] is the person who paid the purchase when it was not the user, in which case
 * the refund went to them and no account of the user's is credited.
 */
data class RefundSplit(val myPart: Long, val lines: List<Pair<Long, Long>>, val payer: Long?, val split: Boolean) {
    /** What the refund stores as its `myShare`: the person's part when the purchase was split, else none (the whole refund is theirs). */
    val storedShare: Long? get() = if (split) myPart else null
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
    fun isRefund(t: Transaction): Boolean =
        // Only a refund ever has a link (storedLink), which also covers a split refund whose part of yours is zero.
        t.kind == TxKind.REFUND || (t.kind == TxKind.EXPENSE && (t.refundOfId != null || (t.myShare ?: 0L) < 0L))

    /**
     * [t], a refund, as spending sees it: an EXPENSE in the same category, on the same day, whose share is minus the person's part (its
     * own `myShare`, else its amount), so sums of `categoryAmount` go down by that part. Same id, account, person, amount, note and link.
     */
    fun asSpending(t: Transaction): Transaction =
        if (t.kind != TxKind.REFUND) t else t.copy(kind = TxKind.EXPENSE, myShare = -(t.myShare ?: t.amount), toAccountId = null)

    /** The refunds linked to [purchaseId], newest first (ties by id), without [exceptId] (the refund being edited). */
    fun refundsOf(purchaseId: Long, refunds: Iterable<Transaction>, exceptId: Long? = null): List<Transaction> =
        refunds.filter { it.kind == TxKind.REFUND && it.refundOfId == purchaseId && it.id != exceptId }
            .sortedWith(compareByDescending<Transaction> { it.epochMillis }.thenByDescending { it.id })

    /** Every linked refund, by the id of its purchase. */
    fun byPurchase(refunds: Iterable<Transaction>): Map<Long, List<Transaction>> =
        refunds.filter { it.kind == TxKind.REFUND && it.refundOfId != null }.groupBy { it.refundOfId!! }

    /** Where [purchase] stands with its linked refunds, leaving out [exceptId] (the refund being edited, so its own amount is not counted twice). */
    fun status(purchase: Transaction, refunds: Iterable<Transaction>, exceptId: Long? = null): RefundStatus =
        statusOf(purchase, refundsOf(purchase.id, refunds, exceptId))

    /** [purchase]'s status from [linked], its refunds: the whole amount and what came back, and the person's share and their parts. */
    fun statusOf(purchase: Transaction, linked: List<Transaction>): RefundStatus = RefundStatus(
        paid = purchase.amount, refunded = linked.sumOf { it.amount }, count = linked.size,
        share = purchase.categoryAmount, shareRefunded = linked.sumOf { it.categoryAmount },
    )

    /**
     * How a refund of [amount] on [purchase] splits (see [RefundSplit]); [lines] are the `loan_entries` (only those tied to the purchase
     * count). The rule follows [Split.outcome]:
     * - You paid and split it: each person's part is the refund times their share of the whole amount, in whole cents rounded half up,
     *   and comes off what they owe you (a negative line); your part is what is left, so the parts add up to the refund exactly. If
     *   someone has already settled, this leaves you owing them, which is right.
     * - Someone else paid: the money went back to them. Your part is the refund times your share of the whole amount (half up); it
     *   lowers your spending and what you owe the payer (a positive line), and no account of yours is credited. What the others owe
     *   the payer isn't yours to track, as on the purchase.
     * - Not split, no purchase or no amount: the whole refund is yours and there are no lines.
     */
    fun split(purchase: Transaction?, lines: List<LoanEntry>, amount: Long): RefundSplit {
        if (purchase == null || purchase.kind != TxKind.EXPENSE || purchase.amount <= 0L) return RefundSplit(amount, emptyList(), null, false)
        val total = purchase.amount
        val payer = if (purchase.accountId == null) purchase.personId else null
        if (payer != null) {
            val part = Wide.mulDivHalfUp(amount, purchase.categoryAmount.coerceIn(0L, total), total)
            return RefundSplit(part, if (part != 0L) listOf(payer to part) else emptyList(), payer, true)
        }
        val shares = lines.filter { it.transactionId == purchase.id }.groupBy { it.personId }
            .mapValues { (_, rows) -> rows.sumOf { it.amount } }.filterValues { it > 0L }.toList().sortedBy { it.first }
        if (shares.isEmpty()) return RefundSplit(amount, emptyList(), null, false)
        val parts = shares.map { (person, share) -> person to Wide.mulDivHalfUp(amount, share, total) }.toMutableList()
        var mine = amount - parts.sumOf { it.second }
        // Each part rounded up by half a cent can leave you below zero when your share is about nothing: take it back from the last ones.
        var i = parts.lastIndex
        while (mine < 0L && i >= 0) {
            val take = minOf(-mine, parts[i].second)
            parts[i] = parts[i].first to parts[i].second - take
            mine += take
            i--
        }
        return RefundSplit(mine, parts.filter { it.second != 0L }.map { it.first to -it.second }, null, true)
    }

    /** A refund of [amount] is bigger than what is left of the purchase: allowed, but the form says so quietly. */
    fun isOverLeft(amount: Long, status: RefundStatus): Boolean = amount > 0L && amount > status.left

    /** The amount "Full" fills in: what is left to refund. */
    fun fullAmount(status: RefundStatus): Long = status.left

    /**
     * What saving a refund of [amount] changes. [categorySpent] is the spending of its top-level category in the budget month it posts
     * in, and [balance] its account's balance, both without the refund being edited (if any). Spending drops by [myPart] (the person's
     * part, [RefundSplit.myPart]; the whole refund when it was not split); the account's balance goes up by the whole amount whatever its
     * kind: on a card or debt that is what is owed going down.
     */
    fun effect(categorySpent: Long, balance: Long, amount: Long, myPart: Long = amount): RefundEffect =
        RefundEffect(categorySpent, categorySpent - myPart, balance, balance + amount)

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

    /**
     * Everything the refund page's "What changes" line and its details show for a refund of [amount] on [purchase] (null: no purchase
     * logged): the split ([split]) and the effect ([effect]) on [categorySpent] and [balance], both without the refund being edited.
     */
    fun preview(purchase: Transaction?, lines: List<LoanEntry>, amount: Long, categorySpent: Long, balance: Long): RefundPreview {
        val split = split(purchase, lines, amount)
        return RefundPreview(split, effect(categorySpent, balance, amount, split.myPart))
    }
}

/** What saving a refund changes, worked out by [RefundRules.preview]. */
data class RefundPreview(val split: RefundSplit, val effect: RefundEffect)

/** What the refund page still needs before it can save, in the order the page reads. */
enum class RefundNeed { CATEGORY, ACCOUNT, AMOUNT }

/**
 * The rules of the refund page (Add > Refund, an expense's "Add refund", or a refund opened to edit). The page picks the purchase
 * first; picking one brings its category, note and account, and "No purchase logged" asks for the category it reduces instead. Plain
 * Kotlin with JVM tests (`RefundRulesTest`).
 */
object RefundForm {

    /** The person the money went back to when [purchase] was paid by someone else; then no account of the user's is credited. */
    fun payerOf(purchase: Transaction?): Long? =
        if (purchase != null && purchase.kind == TxKind.EXPENSE && purchase.accountId == null) purchase.personId else null

    /** The account "Credited to" starts with: the purchase's own (the person's data, changeable); with no purchase, none. */
    fun startAccount(purchase: Transaction?): Long? = if (payerOf(purchase) != null) null else purchase?.accountId

    /** The category the refund reduces: the purchase's, or the one picked when there is none (no purchase, or one with no category). */
    fun category(purchase: Transaction?, picked: Long?): Long? = purchase?.categoryId ?: picked

    /** The amount the page starts with when a purchase is picked: what is left of it, so Full is one tap away; nothing when all came back. */
    fun startAmount(status: RefundStatus): Long = status.left

    /** Full is on when the amount is what is left of the purchase. */
    fun isFull(amount: Long, status: RefundStatus): Boolean = status.left > 0L && amount == status.left

    /** The next thing missing (category, then account, then amount), or null when the refund can be saved. */
    fun needs(purchase: Transaction?, categoryId: Long?, accountId: Long?, amount: Long): RefundNeed? = when {
        category(purchase, categoryId) == null -> RefundNeed.CATEGORY
        payerOf(purchase) == null && accountId == null -> RefundNeed.ACCOUNT
        amount <= 0L -> RefundNeed.AMOUNT
        else -> null
    }

    /** The account the refund saves with: none when it went back to the purchase's payer. */
    fun storedAccount(purchase: Transaction?, accountId: Long?): Long? = if (payerOf(purchase) != null) null else accountId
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
            val status = RefundRules.statusOf(t, mine)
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

    /**
     * The refund page's picker, which opens before anything else is typed: with nothing searched, purchases from the
     * [RefundRules.PICKER_DAYS] days up to [refundDay] on every account, newest first; a search reaches every purchase loaded, whatever
     * its date, still newest first. Fully refunded purchases are left out (and counted) either way.
     */
    fun recent(
        expenses: List<Transaction>,
        refunds: List<Transaction>,
        categories: List<Category>,
        refundDay: LocalDate,
        query: String,
        queryCents: Long,
        zone: TimeZone,
        editingRefundId: Long? = null,
    ): Result {
        val r = candidates(expenses, refunds, categories, null, refundDay, 0L, "", query, queryCents, everything = query.isNotBlank(), zone, editingRefundId)
        // A search may reach purchases dated after the refund; newest first all the same.
        val rows = r.rows.sortedWith(compareByDescending<Row> { it.purchase.epochMillis }.thenBy { it.purchase.id })
        return Result(rows, best = null, hiddenFullyRefunded = r.hiddenFullyRefunded)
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
