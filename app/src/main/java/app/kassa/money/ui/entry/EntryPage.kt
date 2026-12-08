package app.kassa.money.ui.entry

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kassa.money.R
import app.kassa.money.domain.AmountPad
import app.kassa.money.data.repo.EntryDraft
import app.kassa.money.domain.CardSnapshot
import app.kassa.money.domain.Category
import app.kassa.money.domain.CategoryKind
import app.kassa.money.domain.Money
import app.kassa.money.domain.RefundStatus
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.YearMonth
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.ConfirmDialog
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/**
 * The add and edit page. The kind chips, the amount big at the top, then one row of three tiles (category, account, date; for a
 * transfer from, to and date) and one row with the note and a compact Split button. The pad keeps its full height under them.
 * Tapping a tile opens its input in one panel at the bottom (see EntryPanels.kt); picking moves on to the next empty one, so a new
 * entry is a few taps without scrolling. Tapping the note hides the pad and the tiles behind one summary line while the keyboard is
 * up ([NoteEditor]); Done, back or closing the keyboard brings the pad back. Editing opens the same page filled in, with the panel
 * closed. Leaving with unsaved changes asks first. A refund has its own page ([RefundPage]): the Refund chip opens it.
 *
 * What's typed and the rules for saving live in [EntryState]; this file only lays the page out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryPage(
    ledger: Ledger,
    start: EntryStart,
    contentPadding: PaddingValues,
    loadNotes: suspend (TxKind) -> List<String>,
    onSave: (EntryDraft) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit,
    /** The Refund chip on a new entry: the refund page, carrying the amount typed so far. */
    onRefund: (Long) -> Unit = {},
    /** "Add refund" on an expense: opens a new refund linked to it. */
    onAddRefund: (Transaction) -> Unit = {},
    /** Opens another entry (one of an expense's refunds). */
    onOpenEntry: (Long) -> Unit = {},
) {
    val s = rememberSaveable(saver = EntryState.saver(start, ledger.zone, ledger.today)) { EntryState(start, ledger.zone, ledger.today) }
    // Left open past midnight, or carried to another time zone: "today" and the zone follow the phone.
    LaunchedEffect(ledger.zone, ledger.today) { s.updateClock(ledger.zone, ledger.today) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var calculating by rememberCalculatorOpen()
    val leave: () -> Unit = { if (s.dirty) confirmDiscard = true else onBack() }
    BackHandler(enabled = s.dirty) { confirmDiscard = true }
    // Typing the note: back (once the keyboard is down) brings the pad back before it leaves the page.
    BackHandler(enabled = s.field == Field.NOTE) { s.field = null }

    val focus = LocalFocusManager.current
    val noteFocus = remember { FocusRequester() }
    LaunchedEffect(s.field) {
        s.query = ""; s.searching = false
        if (s.field == Field.NOTE) runCatching { noteFocus.requestFocus() } else focus.clearFocus()
    }
    ClosesWithKeyboard(s.field == Field.NOTE) { s.field = null }
    LaunchedEffect(s.kind) { notes = if (s.kind == TxKind.TRANSFER) emptyList() else loadNotes(s.kind) }

    val accountChoices = remember(s.kind, ledger.recent.size, ledger.accounts.accounts) { openAccounts(ledger) }
    val toChoices = remember(ledger.recent.size, ledger.accounts.accounts) { openAccounts(ledger) }
    val cards = remember(ledger) { ledger.cards().associate { it.account.id to it.snapshot } }
    val toCard = if (s.kind == TxKind.TRANSFER) s.toAccountId?.let { cards[it] } else null
    // The expense being edited, while it is still an expense: its refunds and "Add refund".
    val asPurchase = s.editing?.takeIf { it.kind == TxKind.EXPENSE && s.kind == TxKind.EXPENSE }

    val resources = LocalContext.current.resources
    val save: () -> Unit = {
        val problem = s.problem(resources)
        if (problem != null) { s.field = problem.first; s.error = problem.second } else onSave(s.toDraft())
    }
    val saveLabel = when {
        s.editing != null -> stringResource(R.string.entry_save)
        s.kind == TxKind.INCOME -> stringResource(R.string.entry_add_income)
        s.kind == TxKind.TRANSFER -> if (toCard != null) stringResource(R.string.entry_record_card_payment) else stringResource(R.string.entry_add_transfer)
        else -> stringResource(R.string.entry_add_expense)
    }
    val title = when {
        s.editing != null -> when (s.kind) {
            TxKind.INCOME -> stringResource(R.string.entry_edit_income); TxKind.TRANSFER -> stringResource(R.string.entry_edit_transfer)
            else -> stringResource(R.string.entry_edit_expense)
        }
        start.prefill != null -> stringResource(R.string.entry_review_entry)
        else -> stringResource(R.string.entry_new_entry)
    }

    if (calculating) CalculatorSheet(s.amount, onUse = { s.amount = AmountPad.typedOf(it); s.error = null; calculating = false }, onDismiss = { calculating = false })
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        // No balances here (typed amounts are never masked), and the one ink button is the one under the pad.
        PageTop(title, onBack = leave, amounts = false) {
            if (s.editing != null) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.entry_delete), color = Kassa.colors.attention, style = KassaType.bodyStrong)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            val panel: @Composable (Modifier) -> Unit = { m ->
                Panel(m) {
                    when (s.field) {
                        // The pad is the resting state: with nothing else open, it stays up with the save button under it.
                        Field.AMOUNT, null -> AmountPanel(s, toCard, saveLabel, save, onCalculator = { calculating = true })
                        Field.CATEGORY -> CategoryPanel(s, ledger, wide)
                        Field.SUB -> {
                            val top = s.categoryId?.let { ledger.categoryById[it] }?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
                            if (top == null) s.field = Field.CATEGORY else SubcategoryPanel(s, ledger, top, wide)
                        }
                        Field.ACCOUNT, Field.TO -> AccountPanel(s, accountChoices, toChoices, cards, wide, app.kassa.money.ui.common.recentAccountIds(ledger))
                        Field.DATE -> DatePanel(s, ledger.today)
                        Field.SPLIT -> SplitPanel(s, ledger)
                        Field.NOTE -> NotePanel(s, ledger, notes)
                        Field.REFUNDS -> {
                            if (asPurchase == null) s.field = null
                            else RefundsPanel(asPurchase, ledger, onAdd = { onAddRefund(asPurchase) }, onOpen = onOpenEntry, onDone = { s.field = null })
                        }
                    }
                }
            }
            // The pad keeps its full height and the form scrolls above it; the note's suggestions sit just above the keyboard.
            val padShowing = s.field == null || s.field == Field.AMOUNT || (s.field == Field.SPLIT && s.editingShare != null)
            val suggestions = if (s.field == Field.NOTE) noteSuggestions(notes, s.note, ledger, s.kind, s.categoryId) else emptyList()
            EntryBody(
                wide = wide, maxHeight = maxHeight, padShowing = padShowing, showForm = wide || !s.searching,
                form = {
                    if (s.field == Field.NOTE) EntryNoteEditor(s, ledger, noteFocus)
                    else EntryForm(s, ledger, cards, toCard, onRefund, asPurchase)
                },
                panel = panel,
                aboveKeyboard = if (s.field == Field.NOTE) {
                    { NoteSuggestionRow(suggestions) { text -> s.pickNote(text, ledger.recent.firstOrNull { it.note == text && it.kind == s.kind }?.categoryId) } }
                } else null,
            )
        }
    }

    val editing = s.editing
    if (confirmDelete && editing != null) ConfirmDialog(
        title = stringResource(R.string.entry_delete_entry_title),
        // A purchase's refunds stay as refunds without a purchase (the repository clears their link in the same transaction).
        body = if (editing.kind == TxKind.EXPENSE && ledger.refundsByPurchase[editing.id] != null)
            stringResource(R.string.entry_refund_delete_purchase_body, editing.note.ifBlank { stringResource(R.string.entry_this_entry) }, Money.format(editing.amount))
        else stringResource(R.string.entry_delete_entry_body, editing.note.ifBlank { stringResource(R.string.entry_this_entry) }, Money.format(editing.amount)),
        confirm = stringResource(R.string.entry_delete), dismiss = stringResource(R.string.entry_keep_it),
        onConfirm = { onDelete(editing.id) }, onDismiss = { confirmDelete = false },
    )
    if (confirmDiscard) ConfirmDialog(
        title = if (editing != null) stringResource(R.string.entry_discard_changes_title) else stringResource(R.string.entry_discard_entry_title),
        body = if (editing != null) stringResource(R.string.entry_entry_stays_body) else stringResource(R.string.entry_nothing_saved_body),
        confirm = stringResource(R.string.entry_discard), dismiss = stringResource(R.string.entry_keep_editing),
        onConfirm = onBack, onDismiss = { confirmDiscard = false },
    )
}

/**
 * Calls [onClosed] when the soft keyboard goes down while [active] (the note is being typed), so dismissing the keyboard brings the
 * pad back. Only a keyboard that was seen up and then went down counts: with a hardware keyboard it never shows, and nothing happens.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClosesWithKeyboard(active: Boolean, onClosed: () -> Unit) {
    val imeUp = WindowInsets.isImeVisible
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(active, imeUp) {
        when {
            !active -> seen = false
            imeUp -> seen = true
            seen -> { seen = false; onClosed() }
        }
    }
}

/** The note being typed: "<category> · <account> · <date>" and the amount on one line, then the focused field ([NoteEditor]). */
@Composable
private fun EntryNoteEditor(s: EntryState, ledger: Ledger, noteFocus: FocusRequester) {
    val category = s.categoryId?.let { ledger.categoryById[it] }
    val people = ledger.people.people.associateBy { it.id }
    val parts = if (s.kind == TxKind.TRANSFER) listOfNotNull(
        listOfNotNull(ledger.accountById[s.accountId]?.name, ledger.accountById[s.toAccountId]?.name).takeIf { it.isNotEmpty() }?.joinToString(" → "),
        dayName(s.date, ledger.today),
    ) else listOfNotNull(
        category?.name,
        if (s.someoneElsePaid) people[s.paidBy]?.name else ledger.accountById[s.accountId]?.name,
        dayName(s.date, ledger.today),
    )
    NoteEditor(
        summary = parts.joinToString(" · "),
        amount = Money.symbol.let { if (it.last().isLetter()) "$it\u00A0" else it } + displayAmount(s.amount),
        income = s.kind == TxKind.INCOME,
        value = s.note, onChange = s::typeNote,
        hint = if (s.kind == TxKind.TRANSFER) stringResource(R.string.entry_add_a_note) else stringResource(R.string.entry_merchant_or_note),
        requester = noteFocus, onDone = { s.field = null },
    )
}

/** The top half at rest: kind, amount, the three tiles, the note and Split, and an expense's Refunds line. */
@Composable
private fun EntryForm(
    s: EntryState, ledger: Ledger, cards: Map<Long, CardSnapshot>, toCard: CardSnapshot?, onRefund: (Long) -> Unit, asPurchase: Transaction?,
) {
    val category = s.categoryId?.let { ledger.categoryById[it] }
    val topCategory = category?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
    val people = ledger.people.people.associateBy { it.id }

    // An entry being edited stays an expense, income or transfer; a new one can become a refund, which has its own page.
    KindSwitch(
        s.kind, refund = s.editing == null, modifier = Modifier.fillMaxWidth(),
        onSelect = { k -> if (k == TxKind.REFUND) onRefund(s.cents) else s.switchKind(k, ledger.accountById) },
    )
    AmountHero(s.amount, income = s.kind == TxKind.INCOME, large = false) { s.field = Field.AMOUNT }
    if (s.kind == TxKind.TRANSFER && s.toAccountId != null) {
        Text(if (toCard != null) stringResource(R.string.entry_card_payment) else stringResource(R.string.entry_transfer), style = KassaType.tiny, color = Kassa.colors.ink2,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s.kind == TxKind.TRANSFER) {
            AccountTile(stringResource(R.string.entry_from), ledger.accountById[s.accountId], cards, showDue = true, twoLines = true, on = s.field == Field.ACCOUNT, modifier = Modifier.weight(1.2f)) { s.field = Field.ACCOUNT }
            AccountTile(stringResource(R.string.entry_to), ledger.accountById[s.toAccountId], cards, showDue = true, twoLines = true, on = s.field == Field.TO, modifier = Modifier.weight(1.2f)) { s.field = Field.TO }
        } else {
            CategoryTile(topCategory, category?.takeIf { it.parentId != null }, on = s.field == Field.CATEGORY || s.field == Field.SUB, modifier = Modifier.weight(1.2f)) { s.field = Field.CATEGORY }
            if (s.someoneElsePaid) Tile(stringResource(R.string.entry_paid_by), on = s.field == Field.SPLIT, empty = false, modifier = Modifier.weight(1.2f), onClick = { s.field = Field.SPLIT }) {
                TileValue(people[s.paidBy]?.name ?: stringResource(R.string.entry_someone))
                TileNote(stringResource(R.string.entry_not_your_account))
            }
            else AccountTile(
                if (s.kind == TxKind.INCOME) stringResource(R.string.entry_into) else stringResource(R.string.entry_paid_with),
                ledger.accountById[s.accountId], cards,
                showDue = s.kind == TxKind.EXPENSE, twoLines = false, on = s.field == Field.ACCOUNT, modifier = Modifier.weight(1.2f),
            ) { s.field = Field.ACCOUNT }
        }
        DateTile(s.date, ledger.today, on = s.field == Field.DATE, modifier = Modifier.weight(0.85f)) { s.calendarMonth = YearMonth.from(s.date); s.field = Field.DATE }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NoteButton(
            s.note, if (s.kind == TxKind.TRANSFER) stringResource(R.string.entry_add_a_note) else stringResource(R.string.entry_merchant_or_note),
            Modifier.weight(1f),
        ) { s.field = Field.NOTE }
        if (s.kind == TxKind.EXPENSE && ledger.people.people.any { !it.archived } || s.shared) {
            SplitButton(if (s.shared) s.splitPeople.size + 1 else 0, on = s.field == Field.SPLIT) { s.field = Field.SPLIT; s.editingShare = null }
        }
    }
    if (asPurchase != null) RefundsLine(ledger.refundStatus(asPurchase), on = s.field == Field.REFUNDS) { s.field = Field.REFUNDS }
    s.error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention, modifier = Modifier.padding(top = 6.dp)) }
}
