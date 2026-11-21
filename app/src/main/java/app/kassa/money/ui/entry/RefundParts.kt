package app.kassa.money.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.domain.Money
import app.kassa.money.domain.Period
import app.kassa.money.domain.RefundPicking
import app.kassa.money.domain.RefundRules
import app.kassa.money.domain.RefundStatus
import app.kassa.money.domain.Spending
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.CategoryBadge
import app.kassa.money.ui.common.EntryRow
import app.kassa.money.ui.common.SectionHeader
import app.kassa.money.ui.common.TransactionRow
import app.kassa.money.ui.common.figureColor
import app.kassa.money.ui.common.monthLabel
import app.kassa.money.ui.common.shortDate
import app.kassa.money.ui.common.shortDateYear
import app.kassa.money.ui.common.spendingText
import app.kassa.money.ui.importer.SecondaryButton
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/*
 * The refund parts of the entry page (see `RefundRules`): a refund's "Refund for" line and its purchase picker, the "What changes"
 * lines, and an expense's Refunds line and panel. Rules live in :domain; these only lay them out.
 */

private fun dayText(t: Transaction, ledger: Ledger): String =
    dateOfMillis(t.epochMillis, ledger.zone).let { d -> if (d.year == ledger.today.year) shortDate(d) else shortDateYear(d) }

/** A refund's "Refund for" line: the purchase it is linked to, "No purchase logged", or a nudge to pick one. */
@Composable
internal fun RefundForRow(s: EntryState, purchase: Transaction?, ledger: Ledger) {
    val label = stringResource(R.string.entry_refund_for)
    when {
        purchase != null -> {
            val cat = purchase.categoryId?.let { ledger.categoryById[it] }
            // What can be refunded is the whole amount charged; a split one also says your share.
            val sub = if (purchase.categoryAmount != purchase.amount)
                stringResource(R.string.entry_refund_for_sub_split, dayText(purchase, ledger), Money.format(purchase.amount), Money.format(purchase.categoryAmount))
            else stringResource(R.string.entry_refund_for_sub, dayText(purchase, ledger), Money.format(purchase.amount))
            LineRow(
                label, purchase.note.ifBlank { cat?.name ?: stringResource(R.string.common_uncategorized) },
                sub = sub,
                on = s.field == Field.PURCHASE, onClick = { s.field = Field.PURCHASE },
            )
        }
        s.forPurchase -> LineRow(label, stringResource(R.string.entry_refund_a_purchase), sub = stringResource(R.string.entry_refund_pick_hint),
            on = s.field == Field.PURCHASE, onClick = { s.field = Field.PURCHASE })
        else -> LineRow(label, stringResource(R.string.entry_refund_no_purchase), sub = stringResource(R.string.entry_refund_reduces_only),
            on = s.field == Field.PURCHASE, onClick = { s.field = Field.PURCHASE })
    }
}

/**
 * What saving the refund changes: its top-level category's spending for the budget month it posts in, before and after, its
 * account's balance (what is owed, on a card or debt), and that it is not income. Over-refunding is allowed; a quiet line says so.
 */
@Composable
internal fun WhatChanges(s: EntryState, ledger: Ledger, status: RefundStatus?, purchase: Transaction?) {
    val top = Spending.topOf(s.categoryId, ledger.categoryById) ?: return
    if (s.cents <= 0) return
    val period = Period.containing(s.date, ledger.monthStartDay)
    val editingId = s.editing?.id
    val others = ledger.counted.filter { it.id != editingId }
    val spent = Spending.byTopCategory(others, ledger.categoryById, period.start, period.endInclusive, ledger.zone)[top.id] ?: 0L
    val account = s.accountId?.let { ledger.accountById[it] }
    val stored = ledger.accounts.balances[account?.id] ?: 0L
    val balance = stored - (s.editing?.takeIf { it.accountId == account?.id }?.let { if (RefundRules.isRefund(it)) it.amount else 0L } ?: 0L)
    // Spending drops by your part only when the purchase was split (RefundRules.split).
    val myPart = RefundRules.split(purchase, ledger.people.loans, s.cents).myPart
    val effect = RefundRules.effect(spent, balance, s.cents, myPart)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(stringResource(R.string.entry_refund_what_changes), style = KassaType.label, color = Kassa.colors.ink2)
        // While hidden, no before and after: an arrow between two masks would still say which way a figure moved.
        if (!Money.isHidden) ChangeLine(
            stringResource(R.string.entry_refund_category_month, top.name, monthLabel(period.yearMonth)),
            stringResource(R.string.entry_refund_before_after, spendingText(effect.categoryBefore), spendingText(effect.categoryAfter)),
        )
        if (account != null && !Money.isHidden) {
            val debt = account.type.isDebt
            ChangeLine(
                stringResource(if (debt) R.string.entry_refund_owed_on else R.string.entry_refund_balance_of, account.name),
                // A debt shows what is owed, never with a minus; a bank shows its balance.
                stringResource(
                    R.string.entry_refund_before_after,
                    Money.format(if (debt) -effect.balanceBefore else effect.balanceBefore),
                    Money.format(if (debt) -effect.balanceAfter else effect.balanceAfter),
                ),
            )
        }
        Text(stringResource(R.string.entry_refund_not_income), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 2.dp))
        if (status != null && RefundRules.isOverLeft(s.cents, status) && !Money.isHidden) Text(
            stringResource(R.string.entry_refund_over_left, Money.format(status.left)),
            style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ChangeLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(label, style = KassaType.small, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value, style = KassaType.small, color = Kassa.colors.ink, maxLines = 1)
    }
}

/**
 * "Refund for": A purchase or No purchase logged, and the purchase picker (`RefundPicking`): the refund's own account and the last
 * 60 days by default, a chip for every account and any date, search over note, category and amount, best match first, partly
 * refunded purchases saying what is left, and a count of the fully refunded ones left out.
 */
@Composable
internal fun ColumnScope.PurchasePanel(s: EntryState, ledger: Ledger, loadCandidates: suspend () -> List<Transaction>) {
    var expenses by remember { mutableStateOf<List<Transaction>?>(null) }
    LaunchedEffect(Unit) { expenses = loadCandidates() }
    if (s.forPurchase) PanelSearch(s.query, { s.query = it }, stringResource(R.string.entry_refund_search_hint), { s.searching = it }, onDone = { s.field = null })
    else PanelTitle(stringResource(R.string.entry_refund_for), onDone = { s.advance() })
    val account = s.accountId?.let { ledger.accountById[it] }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Chip(stringResource(R.string.entry_refund_a_purchase), selected = s.forPurchase, small = true) { s.forPurchase = true; s.error = null }
        Chip(stringResource(R.string.entry_refund_no_purchase), selected = !s.forPurchase, small = true) { s.noPurchase(); s.advance() }
        if (s.forPurchase) {
            Chip(
                if (account != null) pluralStringResource(R.plurals.entry_refund_scope_account, RefundRules.PICKER_DAYS, account.name, RefundRules.PICKER_DAYS)
                else pluralStringResource(R.plurals.entry_refund_scope_days, RefundRules.PICKER_DAYS, RefundRules.PICKER_DAYS),
                selected = !s.everything, small = true, outlined = true,
            ) { s.everything = false }
            Chip(stringResource(R.string.entry_refund_scope_all), selected = s.everything, small = true, outlined = true) { s.everything = true }
        }
    }
    if (!s.forPurchase) {
        Text(stringResource(R.string.entry_refund_reduces_only), style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(4.dp))
        return
    }
    val loaded = expenses
    val queryCents = Money.parseCents(s.query.trim())?.takeIf { it > 0 } ?: 0L
    val result = remember(loaded, ledger.refunds, ledger.categories, s.accountId, s.date, s.cents, s.note, s.query, s.everything) {
        RefundPicking.candidates(
            loaded.orEmpty(), ledger.refunds, ledger.categories, s.accountId, s.date, s.cents, s.note, s.query, queryCents, s.everything,
            ledger.zone, editingRefundId = s.editing?.id,
        )
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        if (loaded != null && result.rows.isEmpty()) item(key = "none") {
            Text(stringResource(R.string.entry_refund_no_match), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 16.dp, horizontal = 4.dp))
        }
        items(result.rows, key = { it.purchase.id }) { row ->
            if (row.purchase.id == result.best) Text(stringResource(R.string.entry_refund_best_match), style = KassaType.label, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
            PurchaseLine(row, ledger, picked = row.purchase.id == s.refundOfId) { s.linkPurchase(row.purchase); s.advance() }
        }
        if (result.hiddenFullyRefunded > 0) item(key = "hidden") {
            Text(
                pluralStringResource(R.plurals.entry_refund_hidden_full, result.hiddenFullyRefunded, result.hiddenFullyRefunded),
                style = KassaType.tiny, color = Kassa.colors.ink3, modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            )
        }
    }
}

/** One purchase in the picker: what was paid (or, once partly refunded, what is left of it), outlined when it is the one linked. */
@Composable
private fun PurchaseLine(row: RefundPicking.Row, ledger: Ledger, picked: Boolean, onClick: () -> Unit) {
    val t = row.purchase
    val cat = t.categoryId?.let { ledger.categoryById[it] }
    val parent = cat?.parentId?.let { ledger.categoryById[it] }
    val catName = cat?.name ?: stringResource(R.string.common_uncategorized)
    val acct = t.accountId?.let { ledger.accountById[it]?.name }
    val subtitle = if (row.status.hasRefunds) stringResource(R.string.entry_refund_left_of, dayText(t, ledger), Money.format(row.status.left), Money.format(row.status.paid))
    else listOfNotNull(dayText(t, ledger), catName, acct).joinToString(" · ")
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().clip(shape).border(1.5.dp, if (picked) Kassa.colors.ink else Color.Transparent, shape).clickable(onClick = onClick).padding(horizontal = 6.dp)) {
        EntryRow(
            badge = { CategoryBadge(parent ?: cat, size = 34) },
            title = t.note.ifBlank { catName }, subtitle = subtitle,
            amount = Money.format(row.status.left), showDivider = false,
        )
    }
}

/** An expense's Refunds line: "Add refund" with its hint, or the net cost and how much was refunded. */
@Composable
internal fun RefundsLine(status: RefundStatus, on: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.entry_refund_refunds)
    if (!status.hasRefunds) LineRow(label, stringResource(R.string.entry_refund_add), sub = stringResource(R.string.entry_refund_add_hint), on = on, onClick = onClick)
    else LineRow(
        label, stringResource(R.string.entry_refund_net_cost_is, netText(status)),
        sub = stringResource(R.string.entry_refund_refunded_of, Money.format(status.refunded), Money.format(status.paid)),
        on = on, onClick = onClick,
    )
}

/** A purchase's net cost: ink, and with a plus only when refunds came to more than was paid (no plus while hidden: the mask has no sign). */
private fun netText(status: RefundStatus): String =
    if (status.inFavour) Money.format(-status.net, showPlus = true) else Money.format(status.net)

/**
 * An expense's refunds: the net cost (ink; green with a plus only past what was paid), a bar of how much came back (not while hidden),
 * what was paid and when, each refund (tap to open it), and Add refund.
 */
@Composable
internal fun ColumnScope.RefundsPanel(purchase: Transaction, ledger: Ledger, onAdd: () -> Unit, onOpen: (Long) -> Unit, onDone: () -> Unit) {
    val status = ledger.refundStatus(purchase)
    val list = RefundRules.refundsOf(purchase.id, ledger.refunds)
    PanelTitle(stringResource(R.string.entry_refund_refunds), onDone = onDone)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        if (status.hasRefunds) {
            Text(stringResource(R.string.entry_refund_net_cost), style = KassaType.tiny, color = Kassa.colors.ink2)
            Text(netText(status), style = KassaType.stat, color = if (status.inFavour) figureColor(Kassa.colors.positive) else Kassa.colors.ink, maxLines = 1)
            // Hidden: the bar would give the size away.
            if (!Money.isHidden) {
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Kassa.colors.track)) {
                    Box(Modifier.fillMaxWidth(status.refundedPermille / 1000f).fillMaxHeight().clip(RoundedCornerShape(50)).background(Kassa.colors.positive))
                }
            }
            Text(
                stringResource(R.string.entry_refund_refunded_of, Money.format(status.refunded), Money.format(status.paid)),
                style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(stringResource(R.string.entry_refund_paid), style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.entry_refund_paid_on, Money.format(status.paid), dayText(purchase, ledger)), style = KassaType.small, color = Kassa.colors.ink, maxLines = 1)
            }
            SectionHeader(stringResource(R.string.entry_refund_refunds), top = 12.dp)
            list.forEachIndexed { i, r -> TransactionRow(r, ledger, showDivider = i < list.lastIndex, onClick = { onOpen(it.id) }, showDate = true) }
        } else {
            Text(stringResource(R.string.entry_refund_add_hint), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 8.dp))
        }
    }
    SecondaryButton(stringResource(if (status.hasRefunds) R.string.entry_refund_add_another else R.string.entry_refund_add), onAdd)
}
