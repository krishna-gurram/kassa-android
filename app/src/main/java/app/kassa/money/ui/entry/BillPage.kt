package app.kassa.money.ui.entry

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.BoxWithConstraints
import app.kassa.money.R
import app.kassa.money.domain.AccountType
import app.kassa.money.domain.Category
import app.kassa.money.domain.CategoryKind
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.Recurring
import app.kassa.money.domain.RecurringRules
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.domain.plusDays
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.AccountPickerPanel
import app.kassa.money.ui.common.CategoryPickerPanel
import app.kassa.money.ui.common.SubcategoryPickerPanel
import app.kassa.money.ui.common.CategoryIconView
import app.kassa.money.ui.common.ConfirmDialog
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.importer.PrimaryButton
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

private enum class BillField { AMOUNT, CATEGORY, SUB, ACCOUNT, DAY, NAME }

/**
 * Add or edit a recurring bill. Built like the entry page: the amount on top, tiles for category, account and day,
 * the bill's name under them, and one panel at the bottom for whichever is open. The amount is optional: left empty,
 * the bill is estimated each month from the last three entries with the same name and category.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillPage(
    ledger: Ledger,
    bill: Recurring?,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    onSave: (Recurring) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val existing = bill?.takeIf { it.id != 0L }
    var amount by remember { mutableStateOf(bill?.fixedAmount?.let { centsToInput(it) } ?: "") }
    var categoryId by remember { mutableStateOf(bill?.categoryId?.takeIf { ledger.categoryById[it] != null }) }
    // Nothing guesses an account: a new bill starts with none.
    var accountId by remember { mutableStateOf(bill?.accountId?.takeIf { ledger.accountById[it] != null }) }
    var day by remember { mutableStateOf(bill?.dayOfMonth ?: minOf(ledger.today.dayOfMonth, 28)) }
    var name by remember { mutableStateOf(bill?.name ?: "") }
    var active by remember { mutableStateOf(bill?.active ?: true) }
    var error by remember { mutableStateOf<String?>(null) }
    var calculating by rememberCalculatorOpen()
    if (calculating) CalculatorSheet(amount, onUse = { amount = centsToInput(it); error = null; calculating = false }, onDismiss = { calculating = false })
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    // A new bill starts on its name, unless it came filled in (from a suggestion), when it starts on what's missing.
    var field by remember { mutableStateOf(if (existing == null && bill?.name.isNullOrBlank()) BillField.NAME else null) }
    val initial = remember { listOf(amount, categoryId, accountId, day, name, active) }
    val dirty = listOf(amount, categoryId, accountId, day, name, active) != initial
    val leave: () -> Unit = { if (dirty) confirmDiscard = true else onBack() }
    BackHandler(enabled = dirty) { confirmDiscard = true }

    var categoryQuery by remember { mutableStateOf("") }
    var accountFilter by remember { mutableStateOf(app.kassa.money.domain.AccountKindFilter.ALL) }
    val focus = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(field) { categoryQuery = ""; if (field == BillField.NAME) runCatching { nameFocus.requestFocus() } else focus.clearFocus() }
    // Typing the name works like the entry page's note: back or closing the keyboard brings the pad back.
    BackHandler(enabled = field == BillField.NAME) { field = null }
    ClosesWithKeyboard(field == BillField.NAME) { field = null }

    val cents = Money.parseCents(amount) ?: 0L
    val cat = categoryId?.let { ledger.categoryById[it] }
    val topCat = cat?.let { c -> c.parentId?.let { ledger.categoryById[it] } ?: c }
    val accountChoices = remember(ledger.recent.size, ledger.accounts.accounts.size) { openAccounts(ledger) }
    val cards = remember(ledger) { ledger.cards().associate { it.account.id to it.snapshot } }
    val estimate = if (cents > 0 || name.isBlank() || categoryId == null) null else RecurringRules.estimate(
        Recurring(name = name.trim(), categoryId = categoryId!!, accountId = accountId ?: 0, dayOfMonth = day, fixedAmount = null),
        ledger.recent, ledger.today.plusDays(1), ledger.zone,
    )

    fun missing(): BillField? = when {
        name.isBlank() -> BillField.NAME
        categoryId == null -> BillField.CATEGORY
        accountId == null -> BillField.ACCOUNT
        else -> null
    }

    fun advance() { error = null; field = missing() }

    val pickCategoryText = stringResource(R.string.entry_pick_category)
    val pickAccountText = stringResource(R.string.entry_pick_account)

    fun save() {
        val problem = InputRules.nameProblem(name, "bill")?.let { BillField.NAME to it } ?: when {
            categoryId == null -> BillField.CATEGORY to pickCategoryText
            accountId == null -> BillField.ACCOUNT to pickAccountText
            else -> null
        }
        if (problem != null) { field = problem.first; error = problem.second; return }
        val base = bill ?: Recurring(name = "", categoryId = 0, accountId = 0, dayOfMonth = day, fixedAmount = null)
        onSave(base.copy(name = InputRules.clean(name), categoryId = categoryId!!, accountId = accountId!!, dayOfMonth = day, fixedAmount = cents.takeIf { it > 0 }, active = active))
    }

    val saveLabel = if (existing != null) stringResource(R.string.entry_save_changes) else stringResource(R.string.entry_add_bill)

    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        PageTop(if (existing != null) stringResource(R.string.entry_edit_bill) else stringResource(R.string.entry_new_bill), onBack = leave, amounts = false) {
            if (existing != null) TextButton(onClick = { confirmDelete = true }) { Text(stringResource(R.string.entry_delete), color = Kassa.colors.attention, style = KassaType.bodyStrong) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 600.dp

            val nameSuggestions = if (field != BillField.NAME) emptyList() else ledger.recent.asSequence()
                .filter { it.kind == TxKind.EXPENSE && it.note.isNotBlank() && (categoryId == null || it.categoryId == categoryId) }
                .filter { name.isBlank() || it.note.contains(name.trim(), ignoreCase = true) }
                .groupingBy { it.note.trim() }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key }
                .filter { it != name.trim() }
            val pickName: (String) -> Unit = { picked ->
                name = picked.take(InputRules.NAME_LIMIT)
                if (categoryId == null) ledger.recent.firstOrNull { it.note.trim() == picked && it.kind == TxKind.EXPENSE }?.let { last ->
                    categoryId = last.categoryId
                    day = minOf(dateOfMillis(last.epochMillis, ledger.zone).dayOfMonth, 31)
                }
                advance()
            }
            val dayText = stringResource(R.string.entry_bill_day, day)
            val form: @Composable ColumnScope.() -> Unit = {
                if (field == BillField.NAME) {
                    NoteEditor(
                        summary = listOfNotNull(topCat?.name, accountId?.let { ledger.accountById[it]?.name }, dayText).joinToString(" · "),
                        amount = if (cents > 0) Money.symbol.let { if (it.last().isLetter()) "$it\u00A0" else it } + displayAmount(amount) else "",
                        income = false, value = name, onChange = { name = InputRules.typed(it, InputRules.NAME_LIMIT); error = null },
                        hint = stringResource(R.string.entry_bill_name_hint), requester = nameFocus, onDone = { advance() },
                    )
                    error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention, modifier = Modifier.padding(top = 6.dp)) }
                } else {
                AmountHero(amount, income = false, large = wide) { field = BillField.AMOUNT }
                Text(
                    when {
                        cents > 0 -> stringResource(R.string.entry_same_every_month)
                        estimate != null -> stringResource(R.string.entry_estimated_amount, Money.format(estimate))
                        else -> stringResource(R.string.entry_estimated_from_last)
                    },
                    style = KassaType.tiny, color = Kassa.colors.ink2, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryTile(topCat, cat?.takeIf { it.parentId != null }, on = field == BillField.CATEGORY || field == BillField.SUB, modifier = Modifier.weight(1.2f)) { field = BillField.CATEGORY }
                    AccountTile(stringResource(R.string.entry_paid_with), ledger.accountById[accountId], cards, showDue = false, twoLines = false, on = field == BillField.ACCOUNT, modifier = Modifier.weight(1.2f)) { field = BillField.ACCOUNT }
                    Tile(stringResource(R.string.entry_every_month), on = field == BillField.DAY, empty = false, modifier = Modifier.weight(0.85f), onClick = { field = BillField.DAY }) {
                        TileValue(dayText)
                    }
                }
                NoteButton(name, stringResource(R.string.entry_bill_name_hint), Modifier.fillMaxWidth().padding(top = 8.dp)) { field = BillField.NAME }
                if (existing != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (active) stringResource(R.string.entry_active) else stringResource(R.string.entry_paused), style = KassaType.body, color = Kassa.colors.ink, modifier = Modifier.weight(1f))
                    Switch(active, { active = it }, colors = SwitchDefaults.colors(checkedTrackColor = Kassa.colors.ink, checkedThumbColor = Kassa.colors.onInk))
                }
                error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention, modifier = Modifier.padding(top = 6.dp)) }
                }
            }

            val panel: @Composable (Modifier) -> Unit = { m ->
                Panel(m) {
                    when (field) {
                        BillField.AMOUNT, null -> {
                            QuickButton(stringResource(R.string.entry_estimate_each_month), on = amount.isEmpty(), modifier = Modifier.fillMaxWidth()) { amount = ""; error = null }
                            NumberPad(Modifier, onCalculator = { calculating = true }) { k -> amount = applyKey(amount, k); error = null }
                            val next = missing()
                            if (next != null) PrimaryButton(
                                when (next) { BillField.NAME -> stringResource(R.string.entry_next_name); BillField.CATEGORY -> stringResource(R.string.entry_next_category); else -> stringResource(R.string.entry_next_paid_with) },
                            ) { error = null; field = next }
                            else PrimaryButton(saveLabel, ::save)
                        }
                        BillField.CATEGORY -> CategoryPickerPanel(
                            ledger.categories, CategoryKind.EXPENSE, categoryId, categoryQuery, { categoryQuery = it }, {}, wide, onDone = { field = null },
                            onPick = { id -> categoryId = id; advance() },
                            onOpenSubcategories = { c -> categoryId = c.id; error = null; field = BillField.SUB },
                        )
                        BillField.SUB -> {
                            val t = topCat
                            if (t == null) { field = BillField.CATEGORY } else {
                                SubcategoryPickerPanel(
                                    ledger.categories, t, categoryId, wide, onBack = { field = BillField.CATEGORY }, onDone = { field = null },
                                    onPick = { id -> categoryId = id; advance() },
                                )
                            }
                        }
                        BillField.ACCOUNT -> {
                            AccountPickerPanel(
                                accountChoices, accountId, emptySet(), app.kassa.money.ui.common.recentAccountIds(ledger), categoryQuery, { categoryQuery = it }, {},
                                accountFilter, { accountFilter = it }, wide, onDone = { field = null },
                            ) { id -> accountId = id; advance() }
                        }
                        BillField.DAY -> {
                            PanelTitle(stringResource(R.string.entry_day_of_month)) { field = null }
                            // No gaps: each day's cell is the 48dp target, and the picked circle sits inside it.
                            LazyVerticalGrid(GridCells.Fixed(7), Modifier.weight(1f)) {
                                items((1..31).toList(), key = { it }) { d ->
                                    val sel = d == day
                                    Box(
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { day = d; advance() }
                                            .semantics { selected = sel },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(Modifier.size(38.dp).clip(CircleShape).background(if (sel) Kassa.colors.ink else Color.Transparent), contentAlignment = Alignment.Center) {
                                            Text(d.toString(), style = KassaType.body.copy(fontWeight = FontWeight.Medium), color = if (sel) Kassa.colors.onInk else Kassa.colors.ink)
                                        }
                                    }
                                }
                            }
                            if (day > 28) Text(stringResource(R.string.entry_shorter_months), style = KassaType.tiny, color = Kassa.colors.ink3)
                        }
                        // Beside the form on a wide screen; the names used before sit above the keyboard (NoteSuggestionRow).
                        BillField.NAME -> {
                            PanelTitle(stringResource(R.string.entry_name)) { advance() }
                            if (nameSuggestions.isEmpty()) Text(stringResource(R.string.entry_bill_name_help), style = KassaType.small, color = Kassa.colors.ink3, modifier = Modifier.padding(4.dp))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // The pad keeps its full height; the form scrolls above it (EntryBody, as on the entry page).
            EntryBody(
                wide = wide, maxHeight = maxHeight, padShowing = field == null || field == BillField.AMOUNT, form = form, panel = panel,
                aboveKeyboard = if (field == BillField.NAME) { { NoteSuggestionRow(nameSuggestions, pickName) } } else null,
            )
        }
    }

    if (confirmDelete && existing != null) ConfirmDialog(
        title = stringResource(R.string.entry_delete_named_title, existing.name),
        body = stringResource(R.string.entry_delete_bill_body),
        confirm = stringResource(R.string.entry_delete), dismiss = stringResource(R.string.entry_keep_it),
        onConfirm = { onDelete(existing.id) }, onDismiss = { confirmDelete = false },
    )
    if (confirmDiscard) ConfirmDialog(
        title = if (existing != null) stringResource(R.string.entry_discard_changes_title) else stringResource(R.string.entry_discard_bill_title),
        body = if (existing != null) stringResource(R.string.entry_bill_stays_body) else stringResource(R.string.entry_nothing_saved_body),
        confirm = stringResource(R.string.entry_discard), dismiss = stringResource(R.string.entry_keep_editing),
        onConfirm = onBack, onDismiss = { confirmDiscard = false },
    )
}
