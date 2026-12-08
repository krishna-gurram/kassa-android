package app.kassa.money.ui.entry

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.domain.AmountPad
import app.kassa.money.data.repo.EntryDraft
import app.kassa.money.domain.AccountKindFilter
import app.kassa.money.domain.CategoryKind
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.Period
import app.kassa.money.domain.RefundForm
import app.kassa.money.domain.RefundPicking
import app.kassa.money.domain.RefundRules
import app.kassa.money.domain.Spending
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.YearMonth
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.AccountPickerPanel
import app.kassa.money.ui.common.CategoryBadge
import app.kassa.money.ui.common.CategoryPickerPanel
import app.kassa.money.ui.common.ConfirmDialog
import app.kassa.money.ui.common.EntryRow
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.common.SubcategoryPickerPanel
import app.kassa.money.ui.common.monthLabel
import app.kassa.money.ui.common.recentAccountIds
import app.kassa.money.ui.common.spendingText
import app.kassa.money.ui.importer.PrimaryButton
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/**
 * A refund's own page (see `RefundRules` and `RefundForm`). New from Add, it opens on the purchase picker: search, "No purchase
 * logged", then the purchases of the last 60 days, newest first (a search reaches older ones; fully refunded ones are left out).
 * Picking a purchase opens the form: the purchase card with Change, the amount (green; it starts as what is left, Full), Full or
 * Partial, Credited to (the purchase's account, changeable) and Date, one "What changes" line that opens to the details, the pad and
 * Save refund. Its category and note come from the purchase. "No purchase logged" opens the form with Reduces, Credited to (nothing
 * picked), Date and a note instead. An expense's "Add refund" opens the form with it picked; a refund opened from a list opens its
 * form to edit or delete.
 *
 * What's typed lives in [RefundState] (with a saver); the rules are in :domain. The tiles open the same panels as the entry page.
 */
@Composable
fun RefundPage(
    ledger: Ledger,
    start: RefundStart,
    contentPadding: PaddingValues,
    loadNotes: suspend () -> List<String>,
    /** Reads one entry: the purchase again after recreation, or when it is older than the ledger's window. */
    loadEntry: suspend (Long) -> Transaction?,
    /** The expenses the picker chooses from. */
    loadCandidates: suspend () -> List<Transaction>,
    onSave: (EntryDraft) -> Unit,
    onDelete: (Long) -> Unit,
    /** Expense, Income or Transfer on the picker: the entry page in this page's place, with the amount typed so far. */
    onKind: (TxKind, Long) -> Unit,
    onBack: () -> Unit,
) {
    val s = rememberSaveable(saver = RefundState.saver(start, ledger.zone, ledger.today)) { RefundState(start, ledger.zone, ledger.today) }
    LaunchedEffect(ledger.zone, ledger.today) { s.updateClock(ledger.zone, ledger.today) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { notes = loadNotes() }

    // The purchase, read again from its id (after recreation, or for an edit). Gone: the refund stands without one.
    LaunchedEffect(s.purchaseId) {
        val id = s.purchaseId ?: return@LaunchedEffect
        val p = s.purchase?.takeIf { it.id == id } ?: loadEntry(id)
        if (p == null || p.kind != TxKind.EXPENSE) s.purchaseGone() else s.loaded(p, ledger.refundStatus(p, exceptId = s.editing?.id))
    }

    val leave: () -> Unit = { if (s.dirty) confirmDiscard = true else onBack() }
    // Back from the form of a new refund returns to the picker; from a picker reached by Change, to the form.
    val back: () -> Unit = {
        when {
            s.field != null -> s.field = null
            s.stage == RefundStage.FORM && !s.opensOnForm -> { s.stage = RefundStage.PICK; s.query = "" }
            s.stage == RefundStage.PICK && s.opensOnForm -> s.stage = RefundStage.FORM
            else -> leave()
        }
    }
    BackHandler(enabled = s.dirty || s.field != null || s.stage == RefundStage.FORM && !s.opensOnForm || s.stage == RefundStage.PICK && s.opensOnForm) { back() }

    val focus = LocalFocusManager.current
    val noteFocus = remember { FocusRequester() }
    LaunchedEffect(s.field) {
        s.searching = false
        if (s.stage == RefundStage.FORM) s.query = ""
        if (s.field == RefundField.NOTE) runCatching { noteFocus.requestFocus() } else focus.clearFocus()
    }
    ClosesWithKeyboard(s.field == RefundField.NOTE) { s.field = null }

    val title = when {
        s.stage == RefundStage.PICK -> stringResource(R.string.entry_refund_for)
        s.editing != null -> stringResource(R.string.entry_refund_edit)
        else -> stringResource(R.string.entry_refund_kind)
    }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        PageTop(title, onBack = back) {
            if (s.editing != null && s.stage == RefundStage.FORM) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.entry_delete), color = Kassa.colors.attention, style = KassaType.bodyStrong)
            }
        }
        when (s.stage) {
            RefundStage.PICK -> PurchasePicker(s, ledger, loadCandidates, onKind)
            RefundStage.FORM -> RefundFormBody(s, ledger, notes, noteFocus, onSave)
        }
    }

    val editing = s.editing
    if (confirmDelete && editing != null) ConfirmDialog(
        title = stringResource(R.string.entry_delete_entry_title),
        body = stringResource(R.string.entry_delete_entry_body, editing.note.ifBlank { stringResource(R.string.entry_this_entry) }, Money.format(editing.amount)),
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

private fun dayOf(t: Transaction, ledger: Ledger) = dateOfMillis(t.epochMillis, ledger.zone)

/* ---------- the picker ---------- */

/**
 * The picker that opens first: the kind chips (a new refund only), search, "No purchase logged", then the recent purchases
 * (`RefundPicking.recent`).
 */
@Composable
private fun PurchasePicker(s: RefundState, ledger: Ledger, loadCandidates: suspend () -> List<Transaction>, onKind: (TxKind, Long) -> Unit) {
    var expenses by remember { mutableStateOf<List<Transaction>?>(null) }
    LaunchedEffect(Unit) { expenses = loadCandidates() }
    val loaded = expenses
    val queryCents = Money.parseCents(s.query.trim())?.takeIf { it > 0 } ?: 0L
    val day = if (s.editing != null) s.date else ledger.today
    val result = remember(loaded, ledger.refunds, ledger.categories, s.query, day) {
        RefundPicking.recent(loaded.orEmpty(), ledger.refunds, ledger.categories, day, s.query, queryCents, ledger.zone, editingRefundId = s.editing?.id)
    }
    val people = ledger.people.people.associateBy { it.id }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        if (!s.opensOnForm) item(key = "kinds") {
            KindSwitch(TxKind.REFUND, onSelect = { k -> if (k != TxKind.REFUND) onKind(k, s.cents) }, modifier = Modifier.fillMaxWidth())
        }
        item(key = "search") { PickerSearch(s.query, { s.query = it }) }
        item(key = "none") { NoPurchaseRow { s.noPurchase() } }
        item(key = "head") {
            Text(
                stringResource(R.string.entry_refund_recent_purchases), style = KassaType.label, color = Kassa.colors.ink2,
                modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 4.dp),
            )
        }
        if (loaded != null && result.rows.isEmpty()) item(key = "nomatch") {
            Text(stringResource(R.string.entry_refund_no_match), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp))
        }
        items(result.rows, key = { it.purchase.id }) { row ->
            PurchaseRow(row, ledger, people.mapValues { it.value.name }, picked = row.purchase.id == s.purchaseId) {
                s.pick(row.purchase, row.status)
            }
        }
        item(key = "foot") {
            Text(
                pluralStringResource(R.plurals.entry_refund_picker_foot, RefundRules.PICKER_DAYS, RefundRules.PICKER_DAYS),
                style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 16.dp, bottom = 24.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
}

@Composable
private fun PickerSearch(query: String, onQuery: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = query, onValueChange = { onQuery(InputRules.typed(it, InputRules.NAME_LIMIT)) }, singleLine = true,
        textStyle = KassaType.body.copy(color = Kassa.colors.ink),
        cursorBrush = SolidColor(Kassa.colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(Kassa.colors.raised).border(1.dp, Kassa.colors.line, shape).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Search, null, tint = Kassa.colors.ink2, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f).padding(start = 10.dp)) {
                    if (query.isEmpty()) Text(stringResource(R.string.entry_refund_search_purchases), style = KassaType.body, color = Kassa.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.entry_clear_search), tint = Kassa.colors.ink3, modifier = Modifier.size(18.dp))
                } else Spacer(Modifier.size(12.dp))
            }
        },
    )
}

/** "No purchase logged": a dashed card, first in the list. */
@Composable
private fun NoPurchaseRow(onClick: () -> Unit) {
    val line = Kassa.colors.ink3
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
            .drawBehind {
                drawRoundRect(
                    line, cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Kassa.colors.chip), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Add, null, tint = Kassa.colors.ink2, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(R.string.entry_refund_no_purchase), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.entry_refund_no_purchase_hint), style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * One purchase: its note (or category), "<date> · <account>" (or who paid it), "split, your share X" when split and "X left" once partly
 * refunded; the whole amount charged on the right. Outlined while it is the one picked.
 */
@Composable
private fun PurchaseRow(row: RefundPicking.Row, ledger: Ledger, people: Map<Long, String>, picked: Boolean, onClick: () -> Unit) {
    val t = row.purchase
    val cat = t.categoryId?.let { ledger.categoryById[it] }
    val parent = cat?.parentId?.let { ledger.categoryById[it] }
    val catName = cat?.name ?: stringResource(R.string.common_uncategorized)
    val whoPaid = RefundForm.payerOf(t)?.let { p -> stringResource(R.string.entry_refund_paid_by_name, people[p] ?: stringResource(R.string.entry_someone)) }
    val parts = listOfNotNull(
        shortDay(dayOf(t, ledger), ledger),
        whoPaid ?: t.accountId?.let { ledger.accountById[it]?.name },
        if (row.status.isSplit) stringResource(R.string.entry_refund_row_split, Money.format(row.status.share)) else null,
        if (row.status.hasRefunds) stringResource(R.string.entry_refund_row_left, Money.format(row.status.left)) else null,
    )
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().clip(shape).border(1.5.dp, if (picked) Kassa.colors.ink else androidx.compose.ui.graphics.Color.Transparent, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
    ) {
        EntryRow(
            badge = { CategoryBadge(parent ?: cat, size = 36) },
            title = t.note.ifBlank { catName }, subtitle = parts.joinToString(" · "),
            amount = Money.format(row.status.paid),
        )
    }
}

@Composable
private fun shortDay(d: kotlinx.datetime.LocalDate, ledger: Ledger): String =
    if (d.year == ledger.today.year) app.kassa.money.ui.common.shortDate(d) else app.kassa.money.ui.common.shortDateYear(d)

/* ---------- the form ---------- */

@Composable
private fun RefundFormBody(s: RefundState, ledger: Ledger, notes: List<String>, noteFocus: FocusRequester, onSave: (EntryDraft) -> Unit) {
    val resources = LocalContext.current.resources
    val cards = remember(ledger) { ledger.cards().associate { it.account.id to it.snapshot } }
    val accounts = remember(ledger.recent.size, ledger.accounts.accounts) { openAccounts(ledger) }
    val purchase = s.purchase
    val status = purchase?.let { ledger.refundStatus(it, exceptId = s.editing?.id) }
    val save: () -> Unit = {
        val problem = s.problem(resources)
        if (problem != null) { s.field = problem.first; s.error = problem.second } else onSave(s.toDraft())
    }
    val next = s.next()
    val nextLabel = when (next) {
        RefundField.CATEGORY -> stringResource(R.string.entry_refund_next_reduces)
        RefundField.ACCOUNT -> stringResource(R.string.entry_refund_next_credited)
        else -> null
    }
    var calculating by rememberCalculatorOpen()
    if (calculating) CalculatorSheet(s.amount, onUse = { s.amount = AmountPad.typedOf(it); s.error = null; calculating = false }, onDismiss = { calculating = false })
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val panel: @Composable (Modifier) -> Unit = { m ->
            Panel(m) {
                when (s.field) {
                    null -> {
                        NumberPad(Modifier, onCalculator = { calculating = true }, onKey = s::pressKey)
                        if (nextLabel != null) PrimaryButton(nextLabel) { s.error = null; s.field = next }
                        else PrimaryButton(stringResource(R.string.entry_refund_save), save)
                    }
                    RefundField.CATEGORY -> CategoryPickerPanel(
                        ledger.categories, CategoryKind.EXPENSE, s.categoryId, s.query, { s.query = it }, { s.searching = it }, wide,
                        onDone = { s.field = null },
                        onPick = { id -> s.categoryId = id; s.advance() },
                        onOpenSubcategories = { c -> s.categoryId = c.id; s.error = null; s.field = RefundField.SUB },
                    )
                    RefundField.SUB -> {
                        val top = s.categoryId?.let { ledger.categoryById[it] }?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
                        if (top == null) s.field = RefundField.CATEGORY
                        else SubcategoryPickerPanel(
                            ledger.categories, top, s.categoryId, wide, onBack = { s.field = RefundField.CATEGORY }, onDone = { s.field = null },
                            onPick = { id -> s.categoryId = id; s.advance() },
                        )
                    }
                    RefundField.ACCOUNT -> {
                        var filter by remember { mutableStateOf(AccountKindFilter.ALL) }
                        AccountPickerPanel(
                            accounts, s.accountId, emptySet(), recentAccountIds(ledger), s.query, { s.query = it }, { s.searching = it },
                            filter, { filter = it }, wide, onDone = { s.field = null },
                        ) { id -> s.accountId = id; s.advance() }
                    }
                    RefundField.DATE -> DatePickerPanel(s.date, ledger.today, s.calendarMonth, onMonth = { s.calendarMonth = it }, onDone = { s.field = null }) { d ->
                        s.date = d; s.error = null; s.field = null
                    }
                    RefundField.NOTE -> {
                        PanelTitle(stringResource(R.string.entry_note)) { s.field = null }
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        val padShowing = s.field == null
        val noting = s.field == RefundField.NOTE
        val suggestions = if (noting) notes.filter { s.note.isBlank() || (it.contains(s.note.trim(), ignoreCase = true) && !it.equals(s.note.trim(), ignoreCase = true)) }.take(6) else emptyList()
        EntryBody(
            wide = wide, maxHeight = maxHeight, padShowing = padShowing, showForm = wide || !s.searching,
            form = {
                if (noting) NoteEditor(
                    summary = listOfNotNull(
                        s.reduces?.let { ledger.categoryById[it]?.name }, s.accountId?.let { ledger.accountById[it]?.name }, dayName(s.date, ledger.today),
                    ).joinToString(" · "),
                    amount = Money.symbol.let { if (it.last().isLetter()) "$it " else it } + displayAmount(s.amount), income = true,
                    value = s.note, onChange = s::typeNote, hint = stringResource(R.string.entry_add_a_note), requester = noteFocus,
                    onDone = { s.field = null },
                )
                else FormTop(s, ledger, cards, purchase, status)
            },
            panel = panel,
            aboveKeyboard = if (noting) { { NoteSuggestionRow(suggestions) { text -> s.typeNote(text); s.field = null } } } else null,
        )
    }
}

/** The form above the pad: the purchase card (or "No purchase logged"), the amount, Full or Partial, the tiles, the note and What changes. */
@Composable
private fun FormTop(s: RefundState, ledger: Ledger, cards: Map<Long, app.kassa.money.domain.CardSnapshot>, purchase: Transaction?, status: app.kassa.money.domain.RefundStatus?) {
    val people = ledger.people.people.associateBy { it.id }
    if (s.linked) PurchaseCard(purchase, ledger) { s.stage = RefundStage.PICK }
    else NoPurchaseCard { s.stage = RefundStage.PICK }
    AmountHero(s.amount, income = true, large = false) { s.field = null }
    if (status != null && status.left > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val full = RefundForm.isFull(s.cents, status)
        QuickButton(stringResource(R.string.entry_refund_full, Money.format(status.left)), on = full, modifier = Modifier.weight(1f)) { s.full(status.left) }
        QuickButton(stringResource(R.string.entry_refund_partial), on = !full, modifier = Modifier.weight(1f)) { s.partial() }
    }
    val top = Spending.topOf(s.reduces, ledger.categoryById)
    val chosen = s.reduces?.let { ledger.categoryById[it] }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        // A purchase brings its category; only without one (no purchase logged, or a purchase with none) is it asked for.
        if (purchase?.categoryId == null) CategoryTile(
            top, chosen?.takeIf { it.parentId != null }, on = s.field == RefundField.CATEGORY || s.field == RefundField.SUB,
            modifier = Modifier.weight(1.2f), label = stringResource(R.string.entry_refund_reduces),
        ) { s.field = RefundField.CATEGORY }
        val payer = s.payer
        if (payer != null) Tile(stringResource(R.string.entry_refund_went_back_to), on = false, empty = false, modifier = Modifier.weight(1.2f), onClick = null) {
            TileValue(people[payer]?.name ?: stringResource(R.string.entry_someone))
            TileNote(stringResource(R.string.entry_not_your_account))
        }
        else AccountTile(
            stringResource(R.string.entry_refund_credited_to), s.accountId?.let { ledger.accountById[it] }, cards, showDue = false, twoLines = false,
            on = s.field == RefundField.ACCOUNT, modifier = Modifier.weight(1.2f),
        ) { s.field = RefundField.ACCOUNT }
        DateTile(s.date, ledger.today, on = s.field == RefundField.DATE, modifier = Modifier.weight(0.85f)) { s.calendarMonth = YearMonth.from(s.date); s.field = RefundField.DATE }
    }
    if (!s.linked) NoteButton(s.note, stringResource(R.string.entry_add_a_note), Modifier.fillMaxWidth().padding(top = 8.dp)) { s.field = RefundField.NOTE }
    if (s.linked) WhatChanges(s, ledger, purchase, status)
    else if (top != null) Text(
        stringResource(R.string.entry_refund_lowers, top.name, monthLabel(Period.containing(s.date, ledger.monthStartDay).yearMonth)),
        style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 10.dp, start = 4.dp),
    )
    s.error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention, modifier = Modifier.padding(top = 6.dp)) }
}

/** The purchase at the top of the form: its note, "<date> · <category> · paid X" (and your share when split), and Change. */
@Composable
private fun PurchaseCard(purchase: Transaction?, ledger: Ledger, onChange: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 56.dp).clip(shape).background(Kassa.colors.raised).border(1.dp, Kassa.colors.line, shape)
            .clickable(role = Role.Button, onClick = onChange).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            if (purchase == null) Text("…", style = KassaType.bodyStrong, color = Kassa.colors.ink3)
            else {
                val cat = purchase.categoryId?.let { ledger.categoryById[it] }
                val catName = cat?.name ?: stringResource(R.string.common_uncategorized)
                val day = shortDay(dayOf(purchase, ledger), ledger)
                Text(purchase.note.ifBlank { catName }, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (purchase.categoryAmount != purchase.amount)
                        stringResource(R.string.entry_refund_card_sub_split, day, catName, Money.format(purchase.amount), Money.format(purchase.categoryAmount))
                    else stringResource(R.string.entry_refund_card_sub, day, catName, Money.format(purchase.amount)),
                    style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(stringResource(R.string.entry_refund_change), style = KassaType.bodyStrong, color = Kassa.colors.positive)
    }
}

/** "No purchase logged" at the top of the form, with Pick one (back to the picker). */
@Composable
private fun NoPurchaseCard(onPick: () -> Unit) {
    val line = Kassa.colors.ink3
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .drawBehind {
                drawRoundRect(
                    line, cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(role = Role.Button, onClick = onPick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.entry_refund_no_purchase), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.entry_refund_pick_one), style = KassaType.bodyStrong, color = Kassa.colors.positive, modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * One "What changes" line: "<category> · <month>  before → after" (no arrow or figures while hidden), which opens to the details: your
 * share, each person's "owes you less" part (or what you owe the payer less), the account before and after, "Not counted as income."
 */
@Composable
private fun WhatChanges(s: RefundState, ledger: Ledger, purchase: Transaction?, status: app.kassa.money.domain.RefundStatus?) {
    val top = Spending.topOf(s.reduces, ledger.categoryById) ?: return
    val period = Period.containing(s.date, ledger.monthStartDay)
    val editingId = s.editing?.id
    val spent = Spending.byTopCategory(ledger.counted.filter { it.id != editingId }, ledger.categoryById, period.start, period.endInclusive, ledger.zone)[top.id] ?: 0L
    val account = s.accountId?.takeIf { s.payer == null }?.let { ledger.accountById[it] }
    val stored = ledger.accounts.balances[account?.id] ?: 0L
    val balance = stored - (s.editing?.takeIf { it.accountId == account?.id && account != null }?.amount ?: 0L)
    val preview = RefundRules.preview(purchase, ledger.people.loans, s.cents, spent, balance)
    val effect = preview.effect
    val hidden = Money.isHidden
    val names = ledger.people.people.associateBy({ it.id }, { it.name })
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp).clip(shape).background(Kassa.colors.chip)
            .clickable(role = Role.Button) { s.details = !s.details }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.entry_refund_category_month, top.name, monthLabel(period.yearMonth)),
            style = KassaType.small, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        // While hidden, no before and after: an arrow between two masks would still say which way a figure moved.
        if (!hidden && s.cents > 0) Text(
            stringResource(R.string.entry_refund_before_after, spendingText(effect.categoryBefore), spendingText(effect.categoryAfter)),
            style = KassaType.small, color = Kassa.colors.ink, maxLines = 1, modifier = Modifier.padding(start = 10.dp),
        )
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        Text(stringResource(if (s.details) R.string.entry_refund_less else R.string.entry_refund_details), style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(start = 8.dp))
    }
    if (!s.details) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (preview.split.split) DetailLine(stringResource(R.string.entry_refund_your_part), Money.format(preview.split.myPart))
        val payer = preview.split.payer
        preview.split.lines.forEach { (person, amount) ->
            val name = names[person] ?: stringResource(R.string.entry_someone)
            if (payer != null) DetailLine(stringResource(R.string.entry_refund_you_owe_less, name), Money.format(amount))
            else DetailLine(stringResource(R.string.entry_refund_owes_less, name), Money.format(-amount))
        }
        if (account != null && !hidden && s.cents > 0) {
            val debt = account.type.isDebt
            // A debt shows what is owed, never with a minus; a bank shows its balance.
            DetailLine(
                stringResource(if (debt) R.string.entry_refund_owed_on else R.string.entry_refund_balance_of, account.name),
                stringResource(
                    R.string.entry_refund_before_after,
                    Money.format(if (debt) -effect.balanceBefore else effect.balanceBefore),
                    Money.format(if (debt) -effect.balanceAfter else effect.balanceAfter),
                ),
            )
        }
        Text(stringResource(R.string.entry_refund_not_income), style = KassaType.small, color = Kassa.colors.ink2)
        if (status != null && RefundRules.isOverLeft(s.cents, status) && !hidden) Text(
            stringResource(R.string.entry_refund_over_left, Money.format(status.left)), style = KassaType.small, color = Kassa.colors.ink2,
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value, style = KassaType.small, color = Kassa.colors.ink, maxLines = 1)
    }
}
