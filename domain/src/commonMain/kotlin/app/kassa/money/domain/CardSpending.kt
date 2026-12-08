package app.kassa.money.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * "Where it went" on a card: what was charged on one card in a range, by category, its biggest charges and what it was used for
 * most often, plus how a statement adds up. Ranges follow the card's own statement cycles ([CardCycle]): a statement runs from its
 * opening statement date up to the day before its own statement date.
 *
 * Two kinds of input:
 * - `entries`: the card's whole history as stored (every entry that touches it). Statement figures read these, so they match
 *   [CardCycle.snapshot] to the cent.
 * - `counted`: the same entries as spending sees them ([CountedSpending.apply]: a refund is an EXPENSE whose share is minus its
 *   part, a counted loan principal is an EXPENSE). Charged, categories, biggest and most often read these, at what the card was
 *   charged: an expense's whole amount (the card paid all of it, split or not), less refunds onto the card.
 */
object CardSpending {

    /** How many statements "6 months" shows. */
    const val STATEMENTS = 6

    /** How many biggest charges and most-often notes are listed. */
    const val BIGGEST = 5
    const val MOST_OFTEN = 3

    /** What the page shows. */
    sealed interface Range {
        /** One statement: 0 is this cycle (from the last statement date up to today), 1 the last statement, 2 the one before... */
        data class Statement(val back: Int) : Range

        /** The last [STATEMENTS] statements. */
        data object SixMonths : Range

        /** From [fromDay] to [toDay], both included, as epoch days. */
        data class Custom(val fromDay: Long, val toDay: Long) : Range
    }

    val LAST_STATEMENT: Range = Range.Statement(1)
    val THIS_CYCLE: Range = Range.Statement(0)

    /** The range as text, for saved state: "s1", "6m", "c20000:20030". */
    fun encode(r: Range): String = when (r) {
        is Range.Statement -> "s${r.back}"
        Range.SixMonths -> "6m"
        is Range.Custom -> "c${r.fromDay}:${r.toDay}"
    }

    /** [encode] read back; anything it can't read is the last statement. */
    fun decode(text: String): Range = when {
        text == "6m" -> Range.SixMonths
        text.startsWith("s") -> text.drop(1).toIntOrNull()?.takeIf { it >= 0 }?.let { Range.Statement(it) } ?: LAST_STATEMENT
        text.startsWith("c") -> {
            val from = text.drop(1).substringBefore(':').toLongOrNull()
            val to = text.substringAfter(':', "").toLongOrNull()
            if (from != null && to != null) custom(from, to) else LAST_STATEMENT
        }
        else -> LAST_STATEMENT
    }

    /** A custom range with its days in order. */
    fun custom(fromDay: Long, toDay: Long): Range.Custom = Range.Custom(minOf(fromDay, toDay), maxOf(fromDay, toDay))

    /** A custom range to start from: the 30 days up to [today]. */
    fun defaultCustom(today: LocalDate): Range.Custom = Range.Custom(today.minusDays(29).toEpochDay(), today.toEpochDay())

    /** Days from [from] up to the day before [until]. */
    data class Span(val from: LocalDate, val until: LocalDate) {
        fun holds(d: LocalDate): Boolean = !d.isBefore(from) && d.isBefore(until)

        /** The last day inside. */
        val lastDay: LocalDate get() = until.minusDays(1)
    }

    /** The statement that closed on [close]: from the statement date before it up to the day before [close]. */
    fun statementSpan(statementDay: Int, close: LocalDate): Span = Span(CardCycle.previousClose(statementDay, close), close)

    /** The statement date that closed statement [back] (1 is the last statement) as of [today]. */
    fun closeOf(statementDay: Int, back: Int, today: LocalDate): LocalDate {
        var close = CardCycle.lastClose(statementDay, today)
        repeat((back - 1).coerceAtLeast(0)) { close = CardCycle.previousClose(statementDay, close) }
        return close
    }

    /** The days [r] covers as of [today]. This cycle runs to today; future-dated entries are left out, as on the card page. */
    fun span(r: Range, statementDay: Int, today: LocalDate): Span = when (r) {
        is Range.Statement ->
            if (r.back <= 0) Span(CardCycle.lastClose(statementDay, today), today.plusDays(1))
            else statementSpan(statementDay, closeOf(statementDay, r.back, today))
        Range.SixMonths -> Span(
            CardCycle.previousClose(statementDay, closeOf(statementDay, STATEMENTS, today)),
            CardCycle.lastClose(statementDay, today),
        )
        is Range.Custom -> Span(localDateOfEpochDay(r.fromDay), localDateOfEpochDay(r.toDay).plusDays(1))
    }

    /** The due date of statement [back] (1 or more). */
    fun dueOf(card: Account, back: Int, today: LocalDate): LocalDate {
        val statementDay = card.statementDay ?: 1
        return CardCycle.dueFor(statementDay, card.dueDay ?: statementDay, closeOf(statementDay, back, today))
    }

    // ---------- How a statement adds up ----------

    /**
     * What was owed when [Span.from] began ([start]), what came on and off the card inside the span, and what was owed at its end
     * ([total]). Figures are what is owed: positive is owed, negative a credit. They add up exactly:
     * `start + charges - refunds - payments + other == total`.
     * - [charges]: expenses on the card. [refunds]: refunds onto it. [payments]: transfers into it, income and money from a person.
     * - [other]: everything else that moved the balance (cash or transfers out of the card, money to a person, balance
     *   corrections, buys and sales), as what it added to what is owed. Interest and fees are expenses like any other: Kassa does not
     *   guess which ones they are.
     */
    data class AddsUp(
        val start: Long,
        val charges: Long,
        val chargeCount: Int,
        val refunds: Long,
        val refundCount: Int,
        val payments: Long,
        val paymentCount: Int,
        val other: Long,
        val total: Long,
    )

    /** What was owed on [card] at the start of [day]: the card's opening balance and every entry dated before it. */
    fun owedAt(card: Account, entries: List<Transaction>, day: LocalDate, zone: TimeZone): Long =
        -(card.openingBalance + entries.filter { dateOfMillis(it.epochMillis, zone).isBefore(day) }.sumOf { it.effectOn(card.id) })

    /** How [span] adds up on [card], from its whole history [entries]. */
    fun addsUp(card: Account, entries: List<Transaction>, span: Span, zone: TimeZone): AddsUp {
        val start = owedAt(card, entries, span.from, zone)
        var charges = 0L; var chargeCount = 0
        var refunds = 0L; var refundCount = 0
        var payments = 0L; var paymentCount = 0
        var other = 0L
        for (t in entries) {
            val effect = t.effectOn(card.id)
            if (effect == 0L || !span.holds(dateOfMillis(t.epochMillis, zone))) continue
            when {
                t.kind == TxKind.EXPENSE && t.accountId == card.id -> { charges += t.amount; chargeCount++ }
                t.kind == TxKind.REFUND && t.accountId == card.id -> { refunds += t.amount; refundCount++ }
                (t.kind == TxKind.TRANSFER && t.toAccountId == card.id) ||
                    ((t.kind == TxKind.INCOME || t.kind == TxKind.PERSON_IN) && t.accountId == card.id) -> { payments += t.amount; paymentCount++ }
                else -> other += -effect
            }
        }
        return AddsUp(start, charges, chargeCount, refunds, refundCount, payments, paymentCount, other, start + charges - refunds - payments + other)
    }

    // ---------- What was charged ----------

    /** A [counted] entry that is a charge on the card: an expense paid with it, not a refund. */
    private fun isCharge(t: Transaction, cardId: Long): Boolean =
        t.kind == TxKind.EXPENSE && t.accountId == cardId && !RefundRules.isRefund(t)

    /** A [counted] entry that is a refund onto the card. */
    private fun isRefundOn(t: Transaction, cardId: Long): Boolean =
        t.accountId == cardId && RefundRules.isRefund(t) && (t.kind == TxKind.EXPENSE || t.kind == TxKind.REFUND)

    /** What a counted entry did to what the card was charged: a charge's whole amount, minus a refund's. 0 for anything else. */
    fun chargedBy(t: Transaction, cardId: Long): Long = when {
        isCharge(t, cardId) -> t.amount
        isRefundOn(t, cardId) -> -t.amount
        else -> 0L
    }

    /** What was charged in [span] less refunds ([net]), with the two parts. */
    data class Charged(val charges: Long, val chargeCount: Int, val refunds: Long, val refundCount: Int) {
        val net: Long get() = charges - refunds
    }

    fun charged(cardId: Long, counted: List<Transaction>, span: Span, zone: TimeZone): Charged {
        var charges = 0L; var chargeCount = 0; var refunds = 0L; var refundCount = 0
        for (t in counted) {
            if (!span.holds(dateOfMillis(t.epochMillis, zone))) continue
            if (isCharge(t, cardId)) { charges += t.amount; chargeCount++ }
            else if (isRefundOn(t, cardId)) { refunds += t.amount; refundCount++ }
        }
        return Charged(charges, chargeCount, refunds, refundCount)
    }

    /** One statement of the "6 months" bars: statement [back] (1 is the last), its span, and what was charged on it less refunds. */
    data class StatementBar(val back: Int, val span: Span, val charged: Long)

    /** The last [STATEMENTS] statements, oldest first. */
    fun bars(card: Account, counted: List<Transaction>, today: LocalDate, zone: TimeZone): List<StatementBar> {
        val statementDay = card.statementDay ?: 1
        return (STATEMENTS downTo 1).map { back ->
            val span = statementSpan(statementDay, closeOf(statementDay, back, today))
            StatementBar(back, span, charged(card.id, counted, span, zone).net)
        }
    }

    /**
     * About how much a statement comes to: the average of [bars] (half up), counting only statements that closed after the card's
     * first entry ([oldest]), so a new card is not averaged over months it did not exist. Null when none counts.
     */
    fun perStatement(bars: List<StatementBar>, oldest: LocalDate?): Long? {
        if (oldest == null) return null
        val counting = bars.filter { it.span.until.isAfter(oldest) }
        if (counting.isEmpty()) return null
        val sum = counting.sumOf { it.charged }
        val n = counting.size.toLong()
        val half = if (sum >= 0) n / 2 else -(n / 2)
        return (sum + half) / n
    }

    /**
     * One category line: a top-level category ([categoryId], null for entries with none), what was charged on it less refunds,
     * how many charges, and its share of what was charged in parts per thousand (0 when nothing was).
     */
    data class CategoryLine(val categoryId: Long?, val amount: Long, val count: Int, val permille: Int)

    /** Every top-level category charged in [span], largest first (ties by category order, then id); uncategorized last. */
    fun byCategory(cardId: Long, counted: List<Transaction>, span: Span, categories: List<Category>, zone: TimeZone): List<CategoryLine> {
        val byId = categories.associateBy { it.id }
        val amounts = HashMap<Long?, Long>()
        val counts = HashMap<Long?, Int>()
        for (t in counted) {
            val by = chargedBy(t, cardId)
            if (by == 0L || !span.holds(dateOfMillis(t.epochMillis, zone))) continue
            val top = Spending.topOf(t.categoryId, byId)?.id
            amounts[top] = (amounts[top] ?: 0L) + by
            if (by > 0) counts[top] = (counts[top] ?: 0) + 1
        }
        val total = amounts.values.filter { it > 0 }.sum()
        return amounts.entries
            .map { (id, amount) -> CategoryLine(id, amount, counts[id] ?: 0, if (total > 0 && amount > 0) Wide.mulDivHalfUp(amount, 1000, total).toInt() else 0) }
            .sortedWith(
                compareBy<CategoryLine> { it.categoryId == null }
                    .thenByDescending { it.amount }
                    .thenBy { it.categoryId?.let { id -> byId[id]?.sortOrder } ?: Int.MAX_VALUE }
                    .thenBy { it.categoryId ?: Long.MAX_VALUE },
            )
    }

    /** The [BIGGEST] largest charges in [span], largest first (ties newest first, then id). */
    fun biggest(cardId: Long, counted: List<Transaction>, span: Span, zone: TimeZone): List<Transaction> =
        counted.filter { isCharge(it, cardId) && span.holds(dateOfMillis(it.epochMillis, zone)) }
            .sortedWith(compareByDescending<Transaction> { it.amount }.thenByDescending { it.epochMillis }.thenBy { it.id })
            .take(BIGGEST)

    /** Charges with the same note ([key] from [Repeats.key]), [name] as the newest one was written. */
    data class NoteGroup(val key: String, val name: String, val count: Int, val total: Long)

    /**
     * What the card was used for most often in [span]: charges grouped by note the way repeats match them ([Repeats.key]), at least
     * two of each, most first (ties by total, then key). Charges with no note are left out.
     */
    fun mostOften(cardId: Long, counted: List<Transaction>, span: Span, zone: TimeZone): List<NoteGroup> =
        counted.filter { isCharge(it, cardId) && span.holds(dateOfMillis(it.epochMillis, zone)) && Repeats.key(it.note).isNotBlank() }
            .groupBy { Repeats.key(it.note) }
            .filter { it.value.size >= 2 }
            .map { (key, list) ->
                val newest = list.maxWith(compareBy<Transaction> { it.epochMillis }.thenBy { it.id })
                NoteGroup(key, Repeats.name(newest.note), list.size, list.sumOf { it.amount })
            }
            .sortedWith(compareByDescending<NoteGroup> { it.count }.thenByDescending { it.total }.thenBy { it.key })
            .take(MOST_OFTEN)

    /** Which entries the page lists under its figures: one category's (refunds included), or one note's. */
    sealed interface Filter {
        /** A top-level category; null for entries with none. */
        data class Category(val id: Long?) : Filter
        data class Note(val key: String) : Filter
    }

    fun encodeFilter(f: Filter?): String = when (f) {
        null -> ""
        is Filter.Category -> "c" + (f.id?.toString() ?: "")
        is Filter.Note -> "n" + f.key
    }

    fun decodeFilter(text: String): Filter? = when {
        text.startsWith("c") -> Filter.Category(text.drop(1).toLongOrNull())
        text.startsWith("n") -> Filter.Note(text.drop(1))
        else -> null
    }

    /** The counted entries [filter] picks in [span], newest first (ties by id). */
    fun entries(cardId: Long, counted: List<Transaction>, span: Span, categories: List<Category>, zone: TimeZone, filter: Filter): List<Transaction> {
        val byId = categories.associateBy { it.id }
        return counted.filter { t ->
            span.holds(dateOfMillis(t.epochMillis, zone)) && when (filter) {
                is Filter.Category -> chargedBy(t, cardId) != 0L && Spending.topOf(t.categoryId, byId)?.id == filter.id
                is Filter.Note -> isCharge(t, cardId) && Repeats.key(t.note) == filter.key
            }
        }.sortedWith(compareByDescending<Transaction> { it.epochMillis }.thenByDescending { it.id })
    }

    // ---------- The statement stepper, the hero's foot and the entries page ----------

    /** How far back the stepper goes at most, so a card with years of history still has an end. */
    const val MAX_BACK = 120

    /**
     * The oldest statement the stepper reaches ([Range.Statement.back]): the one that holds the card's first entry ([oldest]), at least
     * 1 (the last statement) and at most [MAX_BACK]. 0, this cycle, is always the newest step.
     */
    fun oldestBack(statementDay: Int, today: LocalDate, oldest: LocalDate?): Int {
        if (oldest == null) return 1
        var back = 1
        var from = CardCycle.previousClose(statementDay, CardCycle.lastClose(statementDay, today))
        while (back < MAX_BACK && from.isAfter(oldest)) {
            back++
            from = CardCycle.previousClose(statementDay, from)
        }
        return back
    }

    /**
     * How statement [back] (0 is this cycle) compares with the statement before it: its balance ([AddsUp.total]) minus that one's.
     * Positive means more is owed. Null when there is no statement before it: it ended on or before the card's first entry ([oldest]),
     * or the card has none.
     */
    fun vsLastStatement(card: Account, entries: List<Transaction>, back: Int, today: LocalDate, zone: TimeZone): Long? {
        val oldest = oldest(entries, zone) ?: return null
        val statementDay = card.statementDay ?: 1
        val before = span(Range.Statement(back + 1), statementDay, today)
        if (!before.until.isAfter(oldest)) return null
        return addsUp(card, entries, span(Range.Statement(back), statementDay, today), zone).total - addsUp(card, entries, before, zone).total
    }

    /** One part of the hero's proportional bar: what it is and its size (always zero or more). */
    enum class Part { START, CHARGES, REFUNDS, PAYMENTS, OTHER }

    /**
     * The hero's bar for [a]: each line as its size ([kotlin.math.abs] of the amount), in the order of the lines, leaving out the ones that
     * are zero. Empty when every line is zero.
     */
    fun parts(a: AddsUp): List<Pair<Part, Long>> = listOf(
        Part.START to a.start, Part.CHARGES to a.charges, Part.REFUNDS to a.refunds, Part.PAYMENTS to a.payments, Part.OTHER to a.other,
    ).map { (p, v) -> p to (if (v < 0) -v else v) }.filter { it.second > 0 }

    /** The statement of [bars] that was charged the most (ties: the newer one). Null when none was charged anything. */
    fun highest(bars: List<StatementBar>): StatementBar? =
        bars.filter { it.charged > 0 }.maxWithOrNull(compareBy<StatementBar> { it.charged }.thenByDescending { it.back })

    /** The span from [fromDay] to [toDay] (epoch days, both included), as the entries page gets them. */
    fun spanOf(fromDay: Long, toDay: Long): Span =
        Span(localDateOfEpochDay(minOf(fromDay, toDay)), localDateOfEpochDay(maxOf(fromDay, toDay)).plusDays(1))

    /**
     * The statement before [span] when [span] is a statement: a closed one (from a statement date up to the day before the next) or this
     * cycle (from the last statement date up to [today]). Null for anything else (six months, chosen dates).
     */
    fun previousStatement(statementDay: Int, span: Span, today: LocalDate): Span? {
        if (CardCycle.lastClose(statementDay, span.from) != span.from) return null
        val closed = span.until == CardCycle.nextClose(statementDay, span.from)
        val current = span.from == CardCycle.lastClose(statementDay, today) && span.lastDay == today
        if (!closed && !current) return null
        return statementSpan(statementDay, span.from)
    }

    /**
     * What one category or note came to in a span: [amount] charged less refunds, [count] the entries listed (refunds included) and
     * [permille] its share of what was charged on the card in that span (as [byCategory] works it out; 0 when below zero or nothing was).
     */
    data class Picked(val amount: Long, val count: Int, val permille: Int)

    fun picked(cardId: Long, counted: List<Transaction>, span: Span, categories: List<Category>, zone: TimeZone, filter: Filter): Picked {
        val list = entries(cardId, counted, span, categories, zone, filter)
        val amount = list.sumOf { chargedBy(it, cardId) }
        val total = byCategory(cardId, counted, span, categories, zone).filter { it.amount > 0 }.sumOf { it.amount }
        val permille = if (total > 0 && amount > 0) Wide.mulDivHalfUp(amount, 1000, total).toInt() else 0
        return Picked(amount, list.size, permille)
    }

    /** What [filter] came to on the statement before [span], when [span] is a statement ([previousStatement]); null otherwise. */
    fun lastStatementAmount(
        card: Account, counted: List<Transaction>, span: Span, categories: List<Category>, zone: TimeZone, filter: Filter, today: LocalDate,
    ): Long? {
        val before = previousStatement(card.statementDay ?: 1, span, today) ?: return null
        return entries(card.id, counted, before, categories, zone, filter).sumOf { chargedBy(it, card.id) }
    }

    /** The name a note's charges go by: as the newest of them was written ([Repeats.name]); the key itself with none in [span]. */
    fun noteName(cardId: Long, counted: List<Transaction>, span: Span, zone: TimeZone, key: String): String =
        counted.filter { isCharge(it, cardId) && span.holds(dateOfMillis(it.epochMillis, zone)) && Repeats.key(it.note) == key }
            .maxWithOrNull(compareBy<Transaction> { it.epochMillis }.thenBy { it.id })?.let { Repeats.name(it.note) } ?: key

    /** [list] (newest first, as [entries] gives it) by day, newest day first, each with what it came to on the card. */
    data class Day(val day: LocalDate, val amount: Long, val entries: List<Transaction>)

    fun byDay(cardId: Long, list: List<Transaction>, zone: TimeZone): List<Day> =
        list.groupBy { dateOfMillis(it.epochMillis, zone) }.entries
            .sortedByDescending { it.key.toEpochDay() }
            .map { (d, l) -> Day(d, l.sumOf { chargedBy(it, cardId) }, l) }

    /** The day of the card's first entry, null with none. */
    fun oldest(entries: List<Transaction>, zone: TimeZone): LocalDate? =
        entries.minOfOrNull { it.epochMillis }?.let { dateOfMillis(it, zone) }
}
