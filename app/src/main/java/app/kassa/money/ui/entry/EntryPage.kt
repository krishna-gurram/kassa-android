package app.kassa.money.ui.entry

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
 * The add and edit page. The amount sits big at the top, then three tiles (category, account, date; for a transfer
 * from, to and date), a note and the split line. Tapping any of them opens its input in one panel at the bottom
 * (see EntryPanels.kt). Picking moves on to the next empty one, so a new entry is a few taps without scrolling.
 * Editing opens the same page filled in, with the panel closed. Leaving with unsaved changes asks first.
 *
 * What's typed and the rules for saving live in [EntryState]; this file only lays the page out.
 */
@Composable
fun EntryPage(
    ledger: Ledger,
    start: EntryStart,
    contentPadding: PaddingValues,
    loadNotes: suspend (TxKind) -> List<String>,
    onSave: (EntryDraft) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit,
    /** Reads one entry (a refund's purchase, which may be older than the ledger's window). */
    loadEntry: suspend (Long) -> Transaction? = { null },
    /** The expenses a refund's purchase picker chooses from. */
    loadCandidates: suspend () -> List<Transaction> = { emptyList() },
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
    val leave: () -> Unit = { if (s.dirty) confirmDiscard = true else onBack() }
    BackHandler(enabled = s.dirty) { confirmDiscard = true }

    val focus = LocalFocusManager.current
    val noteFocus = remember { FocusRequester() }
    LaunchedEffect(s.field) {
        s.query = ""; s.searching = false
        if (s.field == Field.NOTE) runCatching { noteFocus.requestFocus() } else focus.clearFocus()
    }
    LaunchedEffect(s.kind) { notes = if (s.kind == TxKind.TRANSFER) emptyList() else loadNotes(s.kind) }

    val accountChoices = remember(s.kind, ledger.recent.size, ledger.accounts.accounts) { openAccounts(ledger) }
    val toChoices = remember(ledger.recent.size, ledger.accounts.accounts) { openAccounts(ledger) }
    val cards = remember(ledger) { ledger.cards().associate { it.account.id to it.snapshot } }
    val toCard = if (s.kind == TxKind.TRANSFER) s.toAccountId?.let { cards[it] } else null
    // A refund's purchase, read again whenever the link changes (it may be older than the ledger's window).
    var purchase by remember { mutableStateOf<Transaction?>(null) }
    LaunchedEffect(s.refundOfId) { purchase = s.refundOfId?.let { id -> start.refundOf?.takeIf { it.id == id } ?: loadEntry(id) } }
    val refundFor = purchase?.takeIf { s.kind == TxKind.REFUND && it.id == s.refundOfId }
    val refundStatus = refundFor?.let { ledger.refundStatus(it, exceptId = s.editing?.id) }
    // The expense being edited, while it is still an expense: its refunds and "Add refund".
    val asPurchase = s.editing?.takeIf { it.kind == TxKind.EXPENSE && s.kind == TxKind.EXPENSE }

    val resources = LocalContext.current.resources
    val save: () -> Unit = {
        val problem = s.problem(resources)
        if (problem != null) { s.field = problem.first; s.error = problem.second } else onSave(s.toDraft())
    }
    val saveLabel = when {
        s.editing != null -> stringResource(R.string.entry_save_changes)
        s.kind == TxKind.INCOME -> stringResource(R.string.entry_add_income)
        s.kind == TxKind.TRANSFER -> if (toCard != null) stringResource(R.string.entry_record_card_payment) else stringResource(R.string.entry_record_transfer)
        s.kind == TxKind.REFUND -> stringResource(R.string.entry_refund_save)
        else -> stringResource(R.string.entry_add_expense)
    }
    val title = when {
        s.editing != null -> when (s.kind) {
            TxKind.INCOME -> stringResource(R.string.entry_edit_income); TxKind.TRANSFER -> stringResource(R.string.entry_edit_transfer)
            TxKind.REFUND -> stringResource(R.string.entry_refund_edit); else -> stringResource(R.string.entry_edit_expense)
        }
        start.refundOf != null -> stringResource(R.string.entry_refund_add)
        start.prefill != null -> stringResource(R.string.entry_review_entry)
        else -> stringResource(R.string.entry_new_entry)
    }

    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        // No balances here (typed amounts are never masked), and the one ink button is the one under the pad.
        PageTop(title, onBack = leave, amounts = false) {
            if (s.editing != null) TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.entry_delete), color = Kassa.colors.attention, style = KassaType.bodyStrong) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            val panel: @Composable (Modifier) -> Unit = { m ->
                Panel(m) {
                    when (s.field) {
                        // The pad is the resting state: with nothing else open, it stays up with the save button under it.
                        Field.AMOUNT, null -> AmountPanel(s, toCard, saveLabel, save, refundStatus)
                        Field.CATEGORY -> CategoryPanel(s, ledger, wide)
                        Field.SUB -> {
                            val top = s.categoryId?.let { ledger.categoryById[it] }?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
                            if (top == null) s.field = Field.CATEGORY else SubcategoryPanel(s, ledger, top, wide)
                        }
                        Field.ACCOUNT, Field.TO -> AccountPanel(s, accountChoices, toChoices, cards, wide, app.kassa.money.ui.common.recentAccountIds(ledger))
                        Field.DATE -> DatePanel(s, ledger.today)
                        Field.SPLIT -> SplitPanel(s, ledger)
                        Field.NOTE -> NotePanel(s, ledger, notes)
                        Field.PURCHASE -> {
                            if (s.kind != TxKind.REFUND) s.field = null else PurchasePanel(s, ledger, loadCandidates)
                        }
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
                form = { EntryForm(s, ledger, cards, toCard, wide, noteFocus, refundFor, refundStatus, asPurchase) },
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

/** The top half: kind, amount, the three tiles, the note and the split line. */
@Composable
private fun EntryForm(
    s: EntryState, ledger: Ledger, cards: Map<Long, CardSnapshot>, toCard: CardSnapshot?, wide: Boolean, noteFocus: FocusRequester,
    refundFor: Transaction?, refundStatus: RefundStatus?, asPurchase: Transaction?,
) {
    val category = s.categoryId?.let { ledger.categoryById[it] }
    val topCategory = category?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
    val people = ledger.people.people.associateBy { it.id }

    KindSwitch(s.kind, onSelect = { s.switchKind(it, ledger.accountById) }, modifier = Modifier.fillMaxWidth())
    // Money back reads green, like income.
    AmountHero(s.amount, income = s.kind == TxKind.INCOME || s.kind == TxKind.REFUND, large = wide) { s.field = Field.AMOUNT }
    if (s.kind == TxKind.TRANSFER && s.toAccountId != null) {
        Text(if (toCard != null) stringResource(R.string.entry_card_payment) else stringResource(R.string.entry_transfer), style = KassaType.tiny, color = Kassa.colors.ink2,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s.kind == TxKind.TRANSFER) {
            AccountTile(stringResource(R.string.entry_from), ledger.accountById[s.accountId], cards, showDue = true, twoLines = true, on = s.field == Field.ACCOUNT, modifier = Modifier.weight(1f)) { s.field = Field.ACCOUNT }
            Text("→", style = KassaType.body, color = Kassa.colors.ink3)
            AccountTile(stringResource(R.string.entry_to), ledger.accountById[s.toAccountId], cards, showDue = true, twoLines = true, on = s.field == Field.TO, modifier = Modifier.weight(1f)) { s.field = Field.TO }
        } else {
            CategoryTile(
                topCategory, category?.takeIf { it.parentId != null }, on = s.field == Field.CATEGORY || s.field == Field.SUB, modifier = Modifier.weight(1.15f),
                label = if (s.kind == TxKind.REFUND) stringResource(R.string.entry_refund_reduces) else stringResource(R.string.entry_category),
            ) { s.field = Field.CATEGORY }
            if (s.someoneElsePaid) Tile(stringResource(R.string.entry_paid_by), on = s.field == Field.SPLIT, empty = false, modifier = Modifier.weight(1.15f), onClick = { s.field = Field.SPLIT }) {
                Text(people[s.paidBy]?.name ?: stringResource(R.string.entry_someone), style = KassaType.bodyStrong.copy(fontSize = 14.sp), color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.entry_not_your_account), style = KassaType.tiny.copy(fontSize = 11.sp), color = Kassa.colors.ink3, maxLines = 1)
            }
            else AccountTile(
                when (s.kind) {
                    TxKind.INCOME -> stringResource(R.string.entry_into)
                    TxKind.REFUND -> stringResource(R.string.entry_refund_credited_to)
                    else -> stringResource(R.string.entry_paid_with)
                }, ledger.accountById[s.accountId], cards,
                showDue = s.kind == TxKind.EXPENSE, twoLines = false, on = s.field == Field.ACCOUNT, modifier = Modifier.weight(1.15f),
            ) { s.field = Field.ACCOUNT }
        }
        DateTile(s.date, on = s.field == Field.DATE, modifier = Modifier.weight(0.7f)) { s.calendarMonth = YearMonth.from(s.date); s.field = Field.DATE }
    }
    NoteRow(
        s.note, s::typeNote, focused = s.field == Field.NOTE,
        hint = if (s.kind == TxKind.TRANSFER) stringResource(R.string.entry_add_a_note) else stringResource(R.string.entry_merchant_or_note),
        requester = noteFocus,
        onFocused = { s.field = Field.NOTE },
        onDone = { s.field = null },
    )
    if (s.kind == TxKind.EXPENSE && ledger.people.people.any { !it.archived } || s.shared) SplitRow(
        who = if (s.shared) (listOf(stringResource(R.string.entry_you)) + s.splitPeople.map { people[it]?.name ?: "?" }).joinToString(", ") else stringResource(R.string.entry_just_you),
        mine = if (s.shared) s.myShare else null, on = s.field == Field.SPLIT,
    ) { s.field = Field.SPLIT; s.editingShare = null }
    if (s.kind == TxKind.REFUND) {
        RefundForRow(s, refundFor, ledger)
        WhatChanges(s, ledger, refundStatus, refundFor)
    }
    if (asPurchase != null) RefundsLine(ledger.refundStatus(asPurchase), on = s.field == Field.REFUNDS) { s.field = Field.REFUNDS }
    s.error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention, modifier = Modifier.padding(top = 6.dp)) }
}
