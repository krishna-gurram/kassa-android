package app.kassa.money.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.domain.Budgets
import app.kassa.money.domain.Category
import app.kassa.money.domain.CategoryKind
import app.kassa.money.domain.Money
import app.kassa.money.domain.Period
import app.kassa.money.domain.Spending
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.domain.isAfter
import app.kassa.money.domain.isBefore
import app.kassa.money.domain.minusWeeks
import app.kassa.money.domain.plusDays
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import kotlinx.datetime.LocalDate

/*
 * The one way the app lists categories with amounts: Overview's spending page, Insights, Activity's month pane.
 * Change it here and it changes everywhere.
 */

/** One line: what was spent (or received), and what it's measured against (a budget, or last week) when there is one. */
/** What the small text after a line's amount says: "of <budget>" or "last wk <amount>". */
enum class RefKind { BUDGET, LAST_WEEK }

/** [note] is a small line under the name (a card's spending page puts the share and the count of charges there). */
data class CatLine(val category: Category, val spent: Long, val ref: Long?, val refKind: RefKind?, val refAmount: Long = 0L, val note: String? = null)

/** Top categories in use. Archived ones are left out unless they have entries in the period being shown. */
private fun top(ledger: Ledger) = ledger.categories.filter { it.parentId == null }

private fun List<CatLine>.dropIdleArchived() = filter { !it.category.hidden || it.spent > 0 }

/** Every visible expense category in a budget month, largest first, against that month's budget. [txs] defaults to the loaded months. */
fun monthLines(ledger: Ledger, period: Period = ledger.period, txs: List<Transaction> = ledger.counted): List<CatLine> {
    val to = if (ledger.today in period) ledger.today else period.endInclusive
    val spent = Spending.byTopCategory(txs, ledger.categoryById, period.start, to, ledger.zone)
    return top(ledger).filter { it.kind == CategoryKind.EXPENSE }
        .map { c ->
            val b = Budgets.amountFor(c.id, period.yearMonth, ledger.budgets)?.takeIf { it > 0 }
            CatLine(c, spent[c.id] ?: 0L, b, b?.let { RefKind.BUDGET }, b ?: 0L)
        }
        .dropIdleArchived()
        .sortedWith(compareByDescending<CatLine> { it.spent }.thenBy { it.category.sortOrder })
}

/**
 * Every visible expense category in the week starting [start], largest first, against the week before: up to the
 * same day for this week, the whole week for a past one. [txs] must cover both weeks.
 */
fun weekLines(ledger: Ledger, start: LocalDate = ledger.weekStart, txs: List<Transaction> = ledger.counted): List<CatLine> {
    val end = minOf(start.plusDays(6), ledger.today)
    val (from, to) = app.kassa.money.domain.Patterns.samePointBefore(start, end, start.minusWeeks(1))
    val now = Spending.byTopCategory(txs, ledger.categoryById, start, end, ledger.zone)
    val before = Spending.byTopCategory(txs, ledger.categoryById, from, to, ledger.zone)
    return top(ledger).filter { it.kind == CategoryKind.EXPENSE }
        .map { c -> val b = before[c.id] ?: 0L; CatLine(c, now[c.id] ?: 0L, b.takeIf { it > 0 }, RefKind.LAST_WEEK, b) }
        .dropIdleArchived()
        .sortedWith(compareByDescending<CatLine> { it.spent }.thenBy { it.category.sortOrder })
}

/** Every visible income category between two dates, largest first. Income has nothing to measure against. */
fun incomeLines(ledger: Ledger, from: LocalDate, to: LocalDate, txs: List<Transaction> = ledger.counted): List<CatLine> {
    val got = HashMap<Long, Long>()
    for (t in txs) {
        if (t.kind != TxKind.INCOME) continue
        val d = dateOfMillis(t.epochMillis, ledger.zone)
        if (d.isBefore(from) || d.isAfter(to)) continue
        val c = Spending.topOf(t.categoryId, ledger.categoryById) ?: continue
        got[c.id] = (got[c.id] ?: 0) + t.amount
    }
    return top(ledger).filter { it.kind == CategoryKind.INCOME }
        .map { CatLine(it, got[it.id] ?: 0L, null, null) }
        .dropIdleArchived()
        .sortedWith(compareByDescending<CatLine> { it.spent }.thenBy { it.category.sortOrder })
}

/**
 * Lines with one rule: the bar is how much of the reference is used, orange past it. Without one, it's relative to the largest.
 * [bars] false leaves the bars out (a page that hides them while balances are hidden).
 */
@Composable
fun CategoryLines(lines: List<CatLine>, onOpen: (Category) -> Unit) = CategoryLines(lines, bars = true, onOpen = onOpen)

@Composable
fun CategoryLines(lines: List<CatLine>, bars: Boolean, chevrons: Boolean = false, onOpen: (Category) -> Unit) {
    val max = (lines.maxOfOrNull { it.spent } ?: 0L).coerceAtLeast(1L)
    lines.forEach { l -> CategoryBar(l.category, l.spent, l.ref ?: max, l.refKind, l.refAmount, over = l.ref != null && l.spent > l.ref, note = l.note, bar = bars, chevron = chevrons) { onOpen(l.category) } }
}

/** Lines with spending first, then a "No spending yet" group, for the full lists. */
@Composable
fun CategoryLinesAll(lines: List<CatLine>, emptyTitle: String, onOpen: (Category) -> Unit) {
    val (some, none) = lines.partition { it.spent > 0 }
    CategoryLines(some, onOpen)
    if (none.isNotEmpty()) {
        SectionHeader(emptyTitle)
        CategoryLines(none, onOpen)
    }
}

/** One category: name and amount, then a bar of how much of [ref] is used. Past it, the bar and amount turn orange. */
@Composable
fun CategoryBar(c: Category, spent: Long, ref: Long, refKind: RefKind?, refAmount: Long, over: Boolean, note: String? = null, bar: Boolean = true, chevron: Boolean = false, onClick: () -> Unit) {
    val color = if (over) figureColor(Kassa.colors.attention) else Color(c.color)
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(c, size = 26)
            Text(c.name, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
            Text(spendingText(spent, wholeDollars = true), style = KassaType.bodyStrong, color = spendingColor(spent, figureColor(if (over) Kassa.colors.attention else Kassa.colors.ink)))
            if (refKind != null) Text(" " + stringResource(if (refKind == RefKind.BUDGET) R.string.common_of_amount else R.string.common_last_week_amount, Money.format(refAmount, wholeDollars = true)), style = KassaType.tiny, color = Kassa.colors.ink2)
            // A line that opens its own page says so.
            if (chevron) androidx.compose.material3.Icon(app.kassa.money.ui.activity.Chevron(left = false), null, tint = Kassa.colors.ink3, modifier = Modifier.padding(start = 4.dp).size(18.dp))
        }
        if (note != null) Text(note, style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 34.dp, top = 2.dp))
        if (bar) Box(Modifier.padding(start = 34.dp, top = 6.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Kassa.colors.track)) {
            Box(Modifier.fillMaxWidth((spent.toFloat() / ref.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
        }
    }
}
