package app.kassa.money.ui.entry

import android.content.res.Resources
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import app.kassa.money.R
import app.kassa.money.data.repo.EntryDraft
import app.kassa.money.domain.Account
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.Split
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.YearMonth
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.domain.localDateOfEpochDay
import app.kassa.money.domain.toEpochDay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaZoneId
import java.time.Instant
import java.time.LocalTime

/** What the entry page opens with: a blank entry, an existing one to edit, or a prefilled one (a due bill). */
data class EntryStart(
    val editing: Transaction? = null,
    val splitWith: List<Long> = emptyList(),
    /** Each person's share when the split isn't equal (or when someone else paid). */
    val shares: Map<Long, Long> = emptyMap(),
    /** Someone else paid the whole expense. */
    val paidBy: Long? = null,
    /** Open with the split panel showing, as "Split a transaction" from a person does. */
    val openSplit: Boolean = false,
    val prefill: EntryDraft? = null,
    /** Where Add was pressed: from a card's or category's page, the new entry starts with it picked. */
    val preset: EntryPreset? = null,
    /** Runs after a successful save, for example to mark the bill that opened the page as handled. */
    val afterSave: (() -> Unit)? = null,
    /**
     * "Add refund" on a purchase's page: a new refund linked to it, starting with its category, subcategory, note and account (the
     * person's own data, never a guess), dated today.
     */
    val refundOf: Transaction? = null,
)

/** A new entry's starting kind, account or category, taken from the page Add was pressed on. */
data class EntryPreset(val kind: TxKind = TxKind.EXPENSE, val accountId: Long? = null, val categoryId: Long? = null)

/** The input the bottom panel shows. Null means none: the panel shows the number pad and the save button. */
internal enum class Field { AMOUNT, CATEGORY, SUB, ACCOUNT, TO, DATE, NOTE, SPLIT, PURCHASE, REFUNDS }

/** The kinds the entry page edits. Others (payments to people, trades) open on their own pages. */
private val PAGE_KINDS = setOf(TxKind.EXPENSE, TxKind.INCOME, TxKind.REFUND, TxKind.TRANSFER)

/**
 * Everything on the entry page: what's typed, which panel is open, and the rules that turn it into an [EntryDraft].
 * The composables only lay this out and call its methods. Each property is Compose state, so changes redraw the page.
 */
@Stable
internal class EntryState(val start: EntryStart, zone: TimeZone, today: LocalDate) {
    /** The phone's zone and today's date, kept current by [updateClock] when the page stays open past midnight or across a zone change. */
    private var zone: TimeZone = zone
    private var today: LocalDate = today
    val editing: Transaction? = start.editing
    private val prefill: EntryDraft? = start.prefill
    private val refundOf: Transaction? = start.refundOf
    private val originalMillis: Long? = editing?.epochMillis ?: prefill?.epochMillis

    // What's typed.
    var kind by mutableStateOf(
        editing?.kind?.takeIf { it in PAGE_KINDS } ?: prefill?.kind?.takeIf { it in PAGE_KINDS }
            ?: (if (refundOf != null) TxKind.REFUND else null) ?: start.preset?.kind ?: TxKind.EXPENSE,
    )
    var amount by mutableStateOf((editing?.amount ?: prefill?.amount)?.takeIf { it > 0 }?.let(::centsToInput) ?: "")
    var categoryId by mutableStateOf(editing?.categoryId ?: prefill?.categoryId ?: refundOf?.categoryId ?: start.preset?.categoryId)
    /**
     * A new entry starts with no account: you pick it, or it's the one whose page you pressed Add on.
     * Nothing guesses one from the category or merchant.
     */
    var accountId by mutableStateOf(editing?.accountId ?: prefill?.accountId ?: refundOf?.accountId ?: start.preset?.accountId)
    var toAccountId by mutableStateOf(editing?.toAccountId ?: prefill?.toAccountId)
    var date by mutableStateOf(originalMillis?.let { dateOfMillis(it, zone) } ?: today)
    var note by mutableStateOf((editing?.note ?: prefill?.note ?: refundOf?.note ?: "").take(InputRules.NOTE_MAX))
        private set

    /** A refund's purchase (an expense id); null for "No purchase logged" and for every other kind. */
    var refundOfId by mutableStateOf(editing?.refundOfId ?: prefill?.refundOfId ?: refundOf?.id)
        private set
    /** "Refund for": true for "A purchase" (the picker shows), false for "No purchase logged". */
    var forPurchase by mutableStateOf(refundOfId != null || (editing == null && refundOf == null))
    /** The picker's chip: false is the refund's own account and the last 60 days, true is every account and any date. */
    var everything by mutableStateOf(false)

    // The split: who shares it, who paid (null: you), and exact shares when not equal.
    var splitPeople by mutableStateOf(start.splitWith)
        private set
    var paidBy by mutableStateOf(start.paidBy ?: start.refundOf?.takeIf { it.accountId == null }?.personId)
    var exact by mutableStateOf(start.shares.isNotEmpty() && start.shares != Split.equalShares(editing?.amount ?: prefill?.amount ?: 0L, start.splitWith))
        private set
    var exactShares by mutableStateOf(start.shares)
        private set

    // What's showing.
    var field by mutableStateOf(
        when {
            start.openSplit -> Field.SPLIT
            editing != null -> null
            amount.isEmpty() -> Field.AMOUNT
            prefill != null && categoryId == null && kind != TxKind.TRANSFER -> Field.CATEGORY
            else -> null
        }
    )
    var error by mutableStateOf<String?>(null)
    /** Search in the category and account panels; cleared whenever [field] changes. While [searching], the form
     *  above steps aside on a phone so results have room. */
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var calendarMonth by mutableStateOf(YearMonth.from(date))
    /** The person whose exact share is being typed, and what's typed so far. */
    var editingShare by mutableStateOf<Long?>(null)
    var shareInput by mutableStateOf("")

    private val initial = snapshot()
    private fun snapshot() = listOf(kind, amount, categoryId, accountId, toAccountId, date, note, splitPeople, paidBy, exactShares, refundOfId)
    /** True once anything differs from how the page opened; leaving then asks first. */
    val dirty: Boolean get() = snapshot() != initial || start.openSplit || (refundOf != null && cents > 0)

    val cents: Long get() = Money.parseCents(amount) ?: 0L
    val shared: Boolean get() = kind == TxKind.EXPENSE && splitPeople.isNotEmpty()
    val shares: Map<Long, Long>
        get() = when {
            !shared -> emptyMap()
            exact -> splitPeople.associateWith { exactShares[it] ?: 0L }
            else -> Split.equalShares(cents, splitPeople)
        }
    val myShare: Long get() = cents - shares.values.sum()
    /** An expense someone else paid, or a refund of one (it went back to them, so no account of yours is credited). */
    val someoneElsePaid: Boolean get() = (kind == TxKind.EXPENSE || kind == TxKind.REFUND) && paidBy != null

    /**
     * What's typed and which panel is open, as plain strings, so the page survives the activity being recreated (folding,
     * rotating, a theme change). The entry it opened with comes from [start], which navigation keeps; see [saver].
     */
    private fun saved(): List<String> = listOf(
        kind.name, amount, categoryId?.toString().orEmpty(), accountId?.toString().orEmpty(), toAccountId?.toString().orEmpty(),
        date.toEpochDay().toString(), note, splitPeople.joinToString(","), paidBy?.toString().orEmpty(), exact.toString(),
        exactShares.entries.joinToString(",") { "${it.key}:${it.value}" }, field?.name.orEmpty(), editingShare?.toString().orEmpty(), shareInput,
        refundOfId?.toString().orEmpty(), forPurchase.toString(), everything.toString(),
    )

    private fun restore(v: List<String>) {
        if (v.size < SAVED_SIZE) return
        TxKind.entries.firstOrNull { it.name == v[0] }?.let { kind = it }
        amount = v[1]
        categoryId = v[2].toLongOrNull()
        accountId = v[3].toLongOrNull()
        toAccountId = v[4].toLongOrNull()
        v[5].toLongOrNull()?.let { date = localDateOfEpochDay(it); calendarMonth = YearMonth.from(date) }
        note = v[6].take(InputRules.NOTE_MAX)
        splitPeople = v[7].split(",").mapNotNull { it.toLongOrNull() }
        paidBy = v[8].toLongOrNull()
        exact = v[9] == "true"
        exactShares = v[10].split(",").mapNotNull { pair -> pair.split(":").takeIf { it.size == 2 }?.let { (id, cents) -> id.toLongOrNull()?.let { i -> cents.toLongOrNull()?.let { c -> i to c } } } }.toMap()
        field = Field.entries.firstOrNull { it.name == v[11] }
        editingShare = v[12].toLongOrNull()
        shareInput = v[13]
        if (v.size >= SAVED_SIZE + 3) {
            refundOfId = v[14].toLongOrNull()
            forPurchase = v[15] == "true"
            everything = v[16] == "true"
        }
    }

    /**
     * The date or zone changed while the page was open. What was picked stays as picked; only "today" moves, so a new entry saved
     * on the date picked still gets the right time of day, and the calendar's today marker follows.
     */
    fun updateClock(zone: TimeZone, today: LocalDate) { this.zone = zone; this.today = today }

    fun typeNote(raw: String) { note = InputRules.typed(raw, InputRules.NOTE_MAX) }

    fun pressKey(key: String) { amount = applyKey(amount, key); error = null }

    /** The next required input still empty, in the order the tiles read. */
    fun missing(): Field? = when (kind) {
        TxKind.TRANSFER -> when { accountId == null -> Field.ACCOUNT; toAccountId == null -> Field.TO; else -> null }
        // A refund asks what it is for first: picking the purchase brings its category.
        TxKind.REFUND -> when {
            forPurchase && refundOfId == null -> Field.PURCHASE
            categoryId == null -> Field.CATEGORY
            accountId == null && !someoneElsePaid -> Field.ACCOUNT
            else -> null
        }
        else -> when { categoryId == null -> Field.CATEGORY; accountId == null && !someoneElsePaid -> Field.ACCOUNT; else -> null }
    }

    /** After a pick: the next empty input, then the note for a new entry, then nothing (the save button). */
    fun advance() {
        error = null
        field = missing() ?: when {
            cents <= 0 -> Field.AMOUNT
            editing == null && note.isBlank() && kind != TxKind.TRANSFER -> Field.NOTE
            else -> null
        }
    }

    fun pickCategory(id: Long) { categoryId = id; error = null }

    /**
     * "Refund for" a purchase: links it and takes its category and subcategory, and its note when none is typed (all still editable).
     * The account is not taken from it: nothing guesses an account.
     */
    fun linkPurchase(purchase: Transaction) {
        refundOfId = purchase.id; forPurchase = true; error = null
        // A purchase someone else paid was refunded to them: the refund has their name instead of an account.
        paidBy = if (purchase.accountId == null) purchase.personId else null
        purchase.categoryId?.let { categoryId = it }
        if (note.isBlank()) note = purchase.note.take(InputRules.NOTE_MAX)
    }

    /** "No purchase logged": the refund stands on its own and only reduces its category. */
    fun noPurchase() { refundOfId = null; forPurchase = false; paidBy = null; error = null }

    /** Full: the refund is what is left to refund on its purchase. */
    fun fillAmount(cents: Long) { amount = if (cents > 0) centsToInput(cents) else ""; error = null }

    /** A payment can't come from a card, so switching to a transfer drops a card that was picked. */
    fun switchKind(k: TxKind, accounts: Map<Long, Account>) {
        if (k == kind) return
        // A refund and an expense both use expense categories, so the category stays between the two.
        val keepCategory = (k == TxKind.REFUND && kind == TxKind.EXPENSE) || (k == TxKind.EXPENSE && kind == TxKind.REFUND)
        val was = kind
        kind = k; error = null
        if (!keepCategory) categoryId = null
        if (k != TxKind.REFUND) refundOfId = null
        // A refund's payer comes only from the purchase it is linked to.
        if (k == TxKind.REFUND || was == TxKind.REFUND) paidBy = null
        if (k == TxKind.TRANSFER && accountId?.let { accounts[it]?.type?.hasStatement } == true) accountId = null
        if (k != TxKind.TRANSFER) toAccountId = null
        field = if (amount.isEmpty()) Field.AMOUNT else missing()
    }

    fun pickNote(text: String, categoryFromLastUse: Long?) {
        note = text.take(InputRules.NOTE_MAX)
        if (categoryId == null) categoryId = categoryFromLastUse
        field = missing()
    }

    fun toggleSplitWith(personId: Long) {
        error = null
        if (personId in splitPeople) {
            splitPeople = splitPeople - personId
            exactShares = exactShares - personId
            if (paidBy == personId) paidBy = null
        } else splitPeople = splitPeople + personId
    }

    fun useEqualShares() { exact = false; error = null }

    /** Switches to exact amounts, starting from the equal split and keeping any share already typed. */
    fun useExactShares() {
        if (!exact) exactShares = Split.equalShares(cents, splitPeople) + exactShares.filterKeys { it in splitPeople && (exactShares[it] ?: 0L) > 0 }
        exact = true
    }

    fun startShare(personId: Long) { editingShare = personId; shareInput = "" }

    /** Saves the share being typed (an empty pad keeps the old one) and goes back to the split. */
    fun commitShare() {
        val person = editingShare ?: return
        Money.parseCents(shareInput)?.let { exactShares = exactShares + (person to it) }
        editingShare = null; error = null
    }

    /** The first problem in reading order, with the input to open for it; null when the entry can be saved. */
    fun problem(resources: Resources): Pair<Field, String>? {
        InputRules.amountProblem(cents)?.let { return Field.AMOUNT to it }
        InputRules.noteProblem(note)?.let { return Field.NOTE to it }
        return when {
            kind == TxKind.REFUND && forPurchase && refundOfId == null -> Field.PURCHASE to resources.getString(R.string.entry_refund_pick_purchase)
            kind != TxKind.TRANSFER && categoryId == null -> Field.CATEGORY to resources.getString(R.string.entry_pick_category)
            accountId == null && !someoneElsePaid -> Field.ACCOUNT to resources.getString(R.string.entry_pick_account)
            shared && myShare < 0 -> Field.SPLIT to resources.getString(R.string.entry_shares_exceed, Money.format(cents))
            kind == TxKind.TRANSFER && (toAccountId == null || toAccountId == accountId) -> Field.TO to resources.getString(R.string.entry_pick_where_money_went)
            else -> null
        }
    }

    /** The entry to save. Call only when [problem] is null. */
    fun toDraft(): EntryDraft = EntryDraft(
        id = editing?.id,
        kind = kind,
        amount = cents,
        accountId = if (someoneElsePaid) null else accountId,
        toAccountId = if (kind == TxKind.TRANSFER) toAccountId else null,
        categoryId = if (kind == TxKind.TRANSFER) null else categoryId,
        personId = null,
        epochMillis = savedMillis(),
        note = InputRules.clean(note),
        splitWith = if (shared) splitPeople else emptyList(),
        shares = if (shared) shares else null,
        paidBy = if (shared) paidBy else null,
        refundOfId = if (kind == TxKind.REFUND) refundOfId else null,
    )

    /** Keeps the original time of day when editing; uses now for today and noon for other new dates. */
    private fun savedMillis(): Long {
        val javaZone = zone.toJavaZoneId()
        val time = when {
            originalMillis != null -> Instant.ofEpochMilli(originalMillis).atZone(javaZone).toLocalTime()
            date == today -> LocalTime.now(javaZone)
            else -> LocalTime.NOON
        }
        return date.toJavaLocalDate().atTime(time).atZone(javaZone).toInstant().toEpochMilli()
    }

    companion object {
        private const val SAVED_SIZE = 14

        /** Keeps an [EntryState] across recreation: a new one for [start], with what was typed put back. */
        fun saver(start: EntryStart, zone: TimeZone, today: LocalDate): Saver<EntryState, Any> = listSaver(
            save = { it.saved() },
            restore = { v -> EntryState(start, zone, today).also { it.restore(v) } },
        )
    }
}
