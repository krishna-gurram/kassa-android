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
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.RefundForm
import app.kassa.money.domain.RefundNeed
import app.kassa.money.domain.RefundStatus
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

/** How the refund page opens: new from Add (the purchase picker first), from a purchase's "Add refund", or a refund to edit. */
data class RefundStart(
    val editing: Transaction? = null,
    /** "Add refund" on this purchase: the form opens with it picked. */
    val purchase: Transaction? = null,
    /** What was typed on the entry page before its Refund chip was tapped. */
    val amount: Long = 0L,
)

/** The refund page shows the purchase picker, or the refund's form (for the purchase picked, or with no purchase logged). */
internal enum class RefundStage { PICK, FORM }

/** The input the refund form's bottom panel shows. Null means the pad and the save button. */
internal enum class RefundField { CATEGORY, SUB, ACCOUNT, DATE, NOTE }

/**
 * Everything on the refund page: the stage, the purchase picked (or none), what's typed and which panel is open, and how it becomes an
 * [EntryDraft]. The rules are `RefundForm` and `RefundRules` in :domain; this only holds the state. Each property is Compose state.
 *
 * With a purchase the category and note come from it and "Credited to" starts with its account (changeable); a purchase someone else
 * paid went back to them, so no account is asked for. "No purchase logged" asks for the category it reduces and the account, with
 * nothing preselected.
 */
@Stable
internal class RefundState(val start: RefundStart, zone: TimeZone, today: LocalDate) {
    private var zone: TimeZone = zone
    private var today: LocalDate = today
    val editing: Transaction? = start.editing
    private val originalMillis: Long? = editing?.epochMillis

    /** The page opened on the form (editing, or "Add refund"), so the picker's back returns to it rather than leaving. */
    val opensOnForm: Boolean = editing != null || start.purchase != null

    var stage by mutableStateOf(if (opensOnForm) RefundStage.FORM else RefundStage.PICK)

    /** The purchase picked, once it is read; [purchaseId] is what survives recreation, and the page reads the purchase again from it. */
    var purchase by mutableStateOf(start.purchase)
        private set
    /** The purchase's id; null with no purchase logged (or before one is picked). */
    var purchaseId by mutableStateOf(editing?.refundOfId ?: start.purchase?.id)
        private set

    var amount by mutableStateOf((editing?.amount ?: start.amount).takeIf { it > 0 }?.let(::centsToInput) ?: "")
    /** The category picked: with no purchase, or for a purchase that has none. A purchase's own category wins ([RefundForm.category]). */
    var categoryId by mutableStateOf(editing?.categoryId)
    var accountId by mutableStateOf(editing?.accountId ?: RefundForm.startAccount(start.purchase))
    var date by mutableStateOf(originalMillis?.let { dateOfMillis(it, zone) } ?: today)
    var note by mutableStateOf((editing?.note ?: start.purchase?.note ?: "").take(InputRules.NOTE_MAX))
        private set

    var field by mutableStateOf<RefundField?>(null)
    /** "What changes" is open to its details. */
    var details by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** The picker's search, and the search of the category and account panels (cleared whenever [field] changes). */
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var calendarMonth by mutableStateOf(YearMonth.from(date))
    /** "Add refund" fills Full once, when the purchase's status is first known; later visits keep what was typed. */
    private var filled by mutableStateOf(editing != null || start.amount > 0)

    private val initial = snapshot()
    private fun snapshot() = listOf(purchaseId, amount, categoryId, accountId, date, note)
    /** True once anything differs from how the page opened (or "Add refund" filled the amount); leaving then asks first. */
    val dirty: Boolean get() = snapshot() != initial || (editing == null && start.purchase != null && cents > 0)

    val cents: Long get() = Money.parseCents(amount) ?: 0L
    /** On the form with a purchase: the purchase card, Full and Partial, and What changes. */
    val linked: Boolean get() = purchaseId != null
    /** The person the money went back to, when the purchase was paid by someone else. */
    val payer: Long? get() = RefundForm.payerOf(purchase)
    /** The category the refund reduces. */
    val reduces: Long? get() = RefundForm.category(purchase, categoryId)

    fun updateClock(zone: TimeZone, today: LocalDate) { this.zone = zone; this.today = today }

    fun typeNote(raw: String) { note = InputRules.typed(raw, InputRules.NOTE_MAX) }

    fun pressKey(key: String) { amount = applyKey(amount, key); error = null }

    /**
     * Picks [p] (its [status] without the refund being edited): its account, note and, for a new refund or another purchase, the amount
     * left (Full). Opens the form on the pad.
     */
    fun pick(p: Transaction, status: RefundStatus) {
        val other = p.id != purchaseId
        purchase = p; purchaseId = p.id
        if (other || (editing == null && accountId == null)) accountId = RefundForm.startAccount(p)
        if (other) note = p.note.take(InputRules.NOTE_MAX)
        if (other || amount.isEmpty()) amount = RefundForm.startAmount(status).takeIf { it > 0 }?.let(::centsToInput) ?: ""
        filled = true
        stage = RefundStage.FORM; field = null; error = null; query = ""
    }

    /** The purchase was read again after recreation (or for "Add refund" and an edit); [status] fills Full once for "Add refund". */
    fun loaded(p: Transaction, status: RefundStatus) {
        if (p.id != purchaseId) return
        purchase = p
        if (!filled) { filled = true; amount = RefundForm.startAmount(status).takeIf { it > 0 }?.let(::centsToInput) ?: "" }
    }

    /** "No purchase logged", or the purchase is gone: the refund only reduces a category, and the account is the person's to pick. */
    fun noPurchase() {
        val was = purchaseId
        purchase = null; purchaseId = null
        if (was != null) {
            // Nothing carried over from a purchase stays as a guess.
            val own = editing?.takeIf { it.refundOfId == null }
            accountId = own?.accountId
            note = own?.note.orEmpty()
            categoryId = own?.categoryId
        }
        stage = RefundStage.FORM; field = if (reduces == null) RefundField.CATEGORY else null; error = null; query = ""
    }

    /** The purchase isn't there any more (deleted elsewhere): the refund stands without one and keeps what was typed. */
    fun purchaseGone() { purchase = null; purchaseId = null }

    /** Full: what is left of the purchase. Partial: the pad, empty. */
    fun full(left: Long) { amount = if (left > 0) centsToInput(left) else ""; field = null; error = null }
    fun partial() { amount = ""; field = null; error = null }

    /** What is still needed (category, then account), or null; an empty amount is said by [problem] when saving. */
    fun next(): RefundField? = when (RefundForm.needs(purchase, categoryId, accountId, cents)) {
        RefundNeed.CATEGORY -> RefundField.CATEGORY
        RefundNeed.ACCOUNT -> RefundField.ACCOUNT
        RefundNeed.AMOUNT, null -> null
    }

    /** After a pick in a panel: the next thing needed, else the pad. */
    fun advance() { error = null; field = next() }

    /** The first problem in reading order, with the panel to open for it (null: the pad); null when the refund can be saved. */
    fun problem(resources: Resources): Pair<RefundField?, String>? {
        InputRules.amountProblem(cents)?.let { return null to it }
        InputRules.noteProblem(note)?.let { return RefundField.NOTE to it }
        return when (RefundForm.needs(purchase, categoryId, accountId, cents)) {
            RefundNeed.CATEGORY -> RefundField.CATEGORY to resources.getString(R.string.entry_pick_category)
            RefundNeed.ACCOUNT -> RefundField.ACCOUNT to resources.getString(R.string.entry_pick_account)
            // An empty amount was already said above.
            RefundNeed.AMOUNT, null -> null
        }
    }

    /** The refund to save. Call only when [problem] is null. The repository splits it like its purchase (`RefundRules.split`). */
    fun toDraft(): EntryDraft = EntryDraft(
        id = editing?.id,
        kind = TxKind.REFUND,
        amount = cents,
        accountId = RefundForm.storedAccount(purchase, accountId),
        toAccountId = null,
        categoryId = reduces,
        personId = null,
        epochMillis = savedMillis(),
        note = InputRules.clean(note),
        refundOfId = purchase?.id,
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

    /** What's typed and showing, as plain strings, so the page survives recreation (the purchase is read again from its id). */
    private fun saved(): List<String> = listOf(
        stage.name, purchaseId?.toString().orEmpty(), amount, categoryId?.toString().orEmpty(), accountId?.toString().orEmpty(),
        date.toEpochDay().toString(), note, field?.name.orEmpty(), details.toString(), query, filled.toString(),
    )

    private fun restore(v: List<String>) {
        if (v.size < SAVED_SIZE) return
        RefundStage.entries.firstOrNull { it.name == v[0] }?.let { stage = it }
        val id = v[1].toLongOrNull()
        if (id != purchaseId) { purchaseId = id; purchase = null }
        amount = v[2]
        categoryId = v[3].toLongOrNull()
        accountId = v[4].toLongOrNull()
        v[5].toLongOrNull()?.let { date = localDateOfEpochDay(it); calendarMonth = YearMonth.from(date) }
        note = v[6].take(InputRules.NOTE_MAX)
        field = RefundField.entries.firstOrNull { it.name == v[7] }
        details = v[8] == "true"
        query = v[9]
        filled = v[10] == "true"
    }

    companion object {
        private const val SAVED_SIZE = 11

        /** Keeps a [RefundState] across recreation: a new one for [start], with what was typed put back. */
        fun saver(start: RefundStart, zone: TimeZone, today: LocalDate): Saver<RefundState, Any> = listSaver(
            save = { it.saved() },
            restore = { v -> RefundState(start, zone, today).also { it.restore(v) } },
        )
    }
}
