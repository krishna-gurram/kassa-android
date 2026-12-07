package app.kassa.money.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.domain.Account
import app.kassa.money.domain.CardCycle
import app.kassa.money.domain.CardSpending
import app.kassa.money.domain.Category
import app.kassa.money.domain.CategoryKind
import app.kassa.money.domain.Money
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.balanceOf
import app.kassa.money.domain.localDateOfEpochDay
import app.kassa.money.domain.toEpochDay
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.CatLine
import app.kassa.money.ui.common.CategoryLines
import app.kassa.money.ui.common.DateRow
import app.kassa.money.ui.common.Gap
import app.kassa.money.ui.common.heroInk
import app.kassa.money.ui.common.HeroLabel
import app.kassa.money.ui.common.HeroRule
import app.kassa.money.ui.common.HeroTone
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.common.SectionHeader
import app.kassa.money.ui.common.TonalHero
import app.kassa.money.ui.common.TransactionRow
import app.kassa.money.ui.common.ValueRow
import app.kassa.money.ui.common.figureColor
import app.kassa.money.ui.common.monthShort
import app.kassa.money.ui.common.shortDate
import app.kassa.money.ui.common.spendingColor
import app.kassa.money.ui.common.spendingText
import app.kassa.money.ui.entry.Chip
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.theme.scaledDp
import kotlinx.datetime.LocalDate

/*
 * "Where it went" on one card: a statement, this cycle, the last six statements or chosen dates. Every figure comes from
 * `domain/CardSpending` (statement lines from the card's whole history, spending figures from it as CountedSpending sees it);
 * this file only lays them out. Amounts go through Money.format, so Hide balances masks them; while hidden there are no bars
 * and no shares.
 */

/**
 * The page. [history] is every entry on the card (from `accountHistory`); [start] is the range it opens on. The range and the
 * category or note picked to list are kept across recreation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardSpendingPage(
    ledger: Ledger,
    card: Account,
    history: List<Transaction>,
    start: CardSpending.Range,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    onEdit: (Transaction) -> Unit,
) {
    var rangeText by rememberSaveable(card.id) { mutableStateOf(CardSpending.encode(start)) }
    var filterText by rememberSaveable(card.id) { mutableStateOf("") }
    val range = CardSpending.decode(rangeText)
    val filter = CardSpending.decodeFilter(filterText)
    val setRange: (CardSpending.Range) -> Unit = { rangeText = CardSpending.encode(it); filterText = "" }
    val toggle: (CardSpending.Filter) -> Unit = { f -> filterText = if (f == filter) "" else CardSpending.encodeFilter(f) }

    val today = ledger.today
    val zone = ledger.zone
    val statementDay = card.statementDay ?: 1
    val counted = remember(history, ledger.loans, ledger.categories) { ledger.counted(history) }
    val span = CardSpending.span(range, statementDay, today)
    val charged = CardSpending.charged(card.id, counted, span, zone)
    val hidden = Money.isHidden

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).widthIn(max = 720.dp)) {
        PageTop(stringResource(R.string.cards_spending_title), onBack)
        FlowRow(Modifier.fillMaxWidth()) {
            Chip(stringResource(R.string.cards_spending_last_statement), selected = range == CardSpending.LAST_STATEMENT) { setRange(CardSpending.LAST_STATEMENT) }
            Chip(stringResource(R.string.cards_spending_this_cycle), selected = range == CardSpending.THIS_CYCLE) { setRange(CardSpending.THIS_CYCLE) }
            Chip(stringResource(R.string.cards_spending_six_months), selected = range == CardSpending.Range.SixMonths) { setRange(CardSpending.Range.SixMonths) }
            Chip(stringResource(R.string.cards_spending_custom), selected = range is CardSpending.Range.Custom) {
                if (range !is CardSpending.Range.Custom) setRange(CardSpending.defaultCustom(today))
            }
        }
        if (range is CardSpending.Range.Custom) CustomDates(range, today, setRange)
        Gap(8)

        when (range) {
            is CardSpending.Range.Statement -> if (range.back >= 1) StatementHero(ledger, card, history, range.back, span) else ChargedHero(charged, stringResource(R.string.cards_spending_since, shortDate(span.from)))
            CardSpending.Range.SixMonths -> {
                val bars = CardSpending.bars(card, counted, today, zone)
                val about = CardSpending.perStatement(bars, CardSpending.oldest(history, zone))
                ChargedHero(charged, stringResource(R.string.cards_spending_dates, shortDate(span.from), shortDate(span.lastDay)), about)
                SectionHeader(stringResource(R.string.cards_spending_statements))
                StatementBars(bars, hidden) { back -> setRange(CardSpending.Range.Statement(back)) }
            }
            is CardSpending.Range.Custom -> ChargedHero(charged, stringResource(R.string.cards_spending_dates, shortDate(span.from), shortDate(span.lastDay)))
        }

        if (range is CardSpending.Range.Statement) AddsUp(CardSpending.addsUp(card, history, span, zone), current = range.back == 0)

        val lines = CardSpending.byCategory(card.id, counted, span, ledger.categories, zone)
        if (lines.isEmpty()) {
            Text(stringResource(R.string.cards_spending_nothing), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            SectionHeader(stringResource(R.string.cards_spending_by_category))
            val noCategory = Category(id = NO_CATEGORY, name = stringResource(R.string.cards_spending_no_category), kind = CategoryKind.EXPENSE, color = Kassa.colors.ink3.toArgb())
            val catLines = lines.map { l ->
                val c = l.categoryId?.let { ledger.categoryById[it] } ?: noCategory
                val note = if (hidden) pluralStringResource(R.plurals.cards_spending_count, l.count, l.count)
                else pluralStringResource(R.plurals.cards_spending_share_count, l.count, (l.permille + 5) / 10, l.count)
                CatLine(c, l.amount, null, null, note = note)
            }
            CategoryLines(catLines, bars = !hidden) { c -> toggle(CardSpending.Filter.Category(c.id.takeIf { it != NO_CATEGORY })) }
            (filter as? CardSpending.Filter.Category)?.let { f ->
                FilteredEntries(ledger, CardSpending.entries(card.id, counted, span, ledger.categories, zone, f), onEdit) { filterText = "" }
            }

            val biggest = CardSpending.biggest(card.id, counted, span, zone)
            if (biggest.isNotEmpty()) SectionHeader(stringResource(R.string.cards_spending_biggest))
            biggest.forEachIndexed { i, t -> TransactionRow(t, ledger, showDivider = i < biggest.lastIndex, onClick = onEdit, showDate = true) }

            val often = CardSpending.mostOften(card.id, counted, span, zone)
            if (often.isNotEmpty()) {
                SectionHeader(stringResource(R.string.cards_spending_most_often))
                often.forEach { g -> NoteRow(g, selected = filter == CardSpending.Filter.Note(g.key)) { toggle(CardSpending.Filter.Note(g.key)) } }
                (filter as? CardSpending.Filter.Note)?.let { f ->
                    FilteredEntries(ledger, CardSpending.entries(card.id, counted, span, ledger.categories, zone, f), onEdit) { filterText = "" }
                }
            }
        }
        Gap(24)
    }
}

/** The id the "No category" line uses; no stored category has it. */
private const val NO_CATEGORY = -1L

/** From and To, each the usual date row (Today, Yesterday, another day on the calendar). */
@Composable
private fun CustomDates(r: CardSpending.Range.Custom, today: LocalDate, onChange: (CardSpending.Range) -> Unit) {
    val from = localDateOfEpochDay(r.fromDay)
    val to = localDateOfEpochDay(r.toDay)
    Text(stringResource(R.string.cards_spending_from), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    DateRow(from, today, max = to) { d -> onChange(CardSpending.custom(d.toEpochDay(), r.toDay)) }
    Text(stringResource(R.string.cards_spending_to), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    DateRow(to, today, min = from) { d -> onChange(CardSpending.custom(r.fromDay, d.toEpochDay())) }
}

/** A statement: what it came to (orange while the last one is still payable), its dates and its due date. */
@Composable
private fun StatementHero(ledger: Ledger, card: Account, history: List<Transaction>, back: Int, span: CardSpending.Span) {
    val total = CardSpending.addsUp(card, history, span, ledger.zone).total
    // Only the last statement can still be due; older ones are history.
    val payable = if (back == 1 && history.isNotEmpty()) {
        CardCycle.snapshot(card, history, ledger.today, ledger.zone, balance = ledger.accounts.balances[card.id] ?: balanceOf(card, history)).payable
    } else 0L
    val due = CardSpending.dueOf(card, back, ledger.today)
    TonalHero(if (payable > 0) HeroTone.ORANGE else HeroTone.GREY) {
        HeroLabel(stringResource(R.string.cards_spending_statement))
        app.kassa.money.ui.today.BigMoney(Math.abs(total), sizeSp = 36f, color = if (payable > 0) payableTint(total) else cardTint(total))
        HeroRule()
        HeroText(stringResource(R.string.cards_spending_statement_dates, shortDate(span.from), shortDate(span.lastDay)))
        HeroText(stringResource(R.string.cards_spending_due, shortDate(due)))
    }
}

/** What was charged less refunds, grey: this cycle, six months or chosen dates. [about] is the average statement, for six months. */
@Composable
private fun ChargedHero(charged: CardSpending.Charged, sub: String, about: Long? = null) {
    TonalHero(HeroTone.GREY) {
        HeroLabel(stringResource(R.string.cards_spending_charged))
        // Refunds past what was charged are in your favour: green, never a minus.
        app.kassa.money.ui.today.BigMoney(Math.abs(charged.net), sizeSp = 36f, color = spendingColor(charged.net))
        HeroText(sub)
        HeroRule()
        HeroText(pluralStringResource(R.plurals.cards_spending_count, charged.chargeCount, charged.chargeCount))
        if (charged.refunds > 0) HeroText(stringResource(R.string.cards_spending_refunds_back, spendingText(-charged.refunds)))
        if (about != null) HeroText(stringResource(R.string.cards_spending_about, Money.format(about)))
    }
}

/** A small line of a hero, in the hero's ink. */
@Composable
private fun HeroText(text: String) {
    Text(text, style = KassaType.small, color = heroInk(), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** How a statement (or this cycle) adds up, line by line, to the figure the card page shows. Interest and fees are charges. */
@Composable
private fun AddsUp(a: CardSpending.AddsUp, current: Boolean) {
    SectionHeader(stringResource(R.string.cards_spending_adds_up))
    ValueRow(stringResource(R.string.cards_spending_left_from_last), cardMoney(a.start), cardTint(a.start))
    ValueRow(stringResource(R.string.cards_spending_charges_count, a.chargeCount), Money.format(a.charges))
    if (a.refundCount > 0) ValueRow(stringResource(R.string.cards_spending_refunds_count, a.refundCount), spendingText(-a.refunds), spendingColor(-a.refunds))
    if (a.paymentCount > 0) ValueRow(stringResource(R.string.cards_spending_payments_count, a.paymentCount), Money.format(a.payments))
    if (a.other != 0L) ValueRow(stringResource(R.string.cards_spending_other_changes), cardMoney(a.other), cardTint(a.other))
    ValueRow(
        stringResource(if (current) R.string.cards_spending_total_balance else R.string.cards_spending_statement_balance),
        cardMoney(a.total), cardTint(a.total), last = true,
    )
}

/**
 * One bar per statement, oldest first, each a 48dp-wide target that opens that statement. The chart's height follows the font
 * size ([scaledDp]); each bar reads as words ("Statement 16 Oct – 15 Nov, $273.00"). While hidden the bars are left out and only
 * the masked figures and months stay.
 */
@Composable
private fun StatementBars(bars: List<CardSpending.StatementBar>, hidden: Boolean, onOpen: (Int) -> Unit) {
    val max = (bars.maxOfOrNull { it.charged } ?: 0L).coerceAtLeast(1L)
    val chart = scaledDp(110.dp)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEach { b ->
            val words = stringResource(R.string.cards_spending_bar, shortDate(b.span.from), shortDate(b.span.lastDay), Money.format(b.charged))
            Column(
                Modifier.weight(1f).widthIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { onOpen(b.back) }
                    .clearAndSetSemantics { contentDescription = words; role = Role.Button }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Money.format(b.charged, wholeDollars = true), style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Box(Modifier.fillMaxWidth().height(chart).padding(horizontal = 6.dp), contentAlignment = Alignment.BottomCenter) {
                    if (!hidden && b.charged > 0) {
                        val share = (b.charged.toFloat() / max).coerceIn(0.03f, 1f)
                        Box(Modifier.fillMaxWidth().fillMaxHeight(share).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(Kassa.colors.ink2))
                    }
                }
                Text(monthShort(b.span.lastDay), style = KassaType.tiny, color = Kassa.colors.ink, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** One note the card was used for often: the note and how many times, then the total. Tapping lists its charges. */
@Composable
private fun NoteRow(g: CardSpending.NoteGroup, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) Kassa.colors.chip else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(g.name, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pluralStringResource(R.plurals.cards_spending_times, g.count, g.count), style = KassaType.small, color = Kassa.colors.ink2, maxLines = 1)
        }
        Text(Money.format(g.total), style = KassaType.bodyStrong, color = figureColor(Kassa.colors.ink), maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
}

/** The entries of the picked category or note, newest first, with "Show all" to put the list away. */
@Composable
private fun FilteredEntries(ledger: Ledger, list: List<Transaction>, onEdit: (Transaction) -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(14.dp)).background(Kassa.colors.raised).padding(horizontal = 10.dp, vertical = 4.dp)) {
        list.forEachIndexed { i, t -> TransactionRow(t, ledger, showDivider = i < list.lastIndex, onClick = onEdit, showDate = true) }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClear),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.cards_spending_show_all), style = KassaType.bodyStrong, color = Kassa.colors.ink) }
    }
}
