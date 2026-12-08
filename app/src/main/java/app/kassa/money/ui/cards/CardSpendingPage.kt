package app.kassa.money.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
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
import app.kassa.money.ui.activity.Chevron
import app.kassa.money.ui.activity.DayHeader
import app.kassa.money.ui.activity.dayLabel
import app.kassa.money.ui.common.CatLine
import app.kassa.money.ui.common.CategoryLines
import app.kassa.money.ui.common.CategoryTiles
import app.kassa.money.ui.common.DateRow
import app.kassa.money.ui.common.Gap
import app.kassa.money.ui.common.HeroFoot
import app.kassa.money.ui.common.HeroLabel
import app.kassa.money.ui.common.HeroRule
import app.kassa.money.ui.common.HeroTone
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.common.PeriodSwitcher
import app.kassa.money.ui.common.SectionHeader
import app.kassa.money.ui.common.SegmentedPill
import app.kassa.money.ui.common.TonalHero
import app.kassa.money.ui.common.TransactionRow
import app.kassa.money.ui.common.figureColor
import app.kassa.money.ui.common.heroInk
import app.kassa.money.ui.common.monthShort
import app.kassa.money.ui.common.shortDate
import app.kassa.money.ui.common.spendingColor
import app.kassa.money.ui.common.spendingText
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.theme.scaledDp
import app.kassa.money.ui.today.BigMoney
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/*
 * "Where it went" on one card: a statement (stepped back from this cycle), the last six statements or chosen dates. Every figure
 * comes from `domain/CardSpending` (statement lines from the card's whole history, spending figures from it as CountedSpending
 * sees it); this file only lays them out. Amounts go through Money.format, so Hide balances masks them; while hidden there are no
 * bars, no shares and no arrows. A category, tile or note opens its own page (CardSpendingEntriesPage).
 */

/** The three views of the switch at the top. */
private const val STATEMENT = 0
private const val SIX_MONTHS = 1
private const val CUSTOM = 2

/** The id the "No category" line uses; no stored category has it. */
private const val NO_CATEGORY = -1L

/**
 * The page. [history] is every entry on the card (from `accountHistory`), null until it has loaded; [start] is the range it opens on.
 * The view, the statement, the chosen dates and the list tab are kept across recreation and while a page above it is open.
 * [onOpenEntries] opens the entries behind a line: from and to (epoch days), a top-level category (null for none) or a note key.
 */
@Composable
fun CardSpendingPage(
    ledger: Ledger,
    card: Account,
    history: List<Transaction>?,
    start: CardSpending.Range,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    onEdit: (Transaction) -> Unit,
    onOpenEntries: (fromDay: Long, toDay: Long, categoryId: Long?, noteKey: String?) -> Unit,
) {
    val today = ledger.today
    val firstCustom = (start as? CardSpending.Range.Custom) ?: CardSpending.defaultCustom(today)
    var mode by rememberSaveable(card.id) {
        mutableIntStateOf(when (start) { is CardSpending.Range.Statement -> STATEMENT; CardSpending.Range.SixMonths -> SIX_MONTHS; is CardSpending.Range.Custom -> CUSTOM })
    }
    var back by rememberSaveable(card.id) { mutableIntStateOf((start as? CardSpending.Range.Statement)?.back?.coerceAtLeast(0) ?: 1) }
    var customFrom by rememberSaveable(card.id) { mutableLongStateOf(firstCustom.fromDay) }
    var customTo by rememberSaveable(card.id) { mutableLongStateOf(firstCustom.toDay) }
    var listTab by rememberSaveable(card.id) { mutableIntStateOf(0) }

    if (history == null) {
        // Nothing is laid out until the card's entries are read, so a restored scroll position is not lost to a short page.
        Column(Modifier.fillMaxSize().padding(contentPadding).widthIn(max = 720.dp)) {
            PageTop(stringResource(R.string.cards_spending_title), onBack, subtitle = card.name)
        }
        return
    }

    val zone = ledger.zone
    val statementDay = card.statementDay ?: 1
    val counted = remember(history, ledger.loans, ledger.categories) { ledger.counted(history) }
    val oldestBack = remember(history, today) { CardSpending.oldestBack(statementDay, today, CardSpending.oldest(history, zone)) }
    // The statement shown, kept inside what the card has (a deleted first entry can shorten the stepper).
    val shownBack = back.coerceIn(0, oldestBack)
    val range: CardSpending.Range = when (mode) {
        SIX_MONTHS -> CardSpending.Range.SixMonths
        CUSTOM -> CardSpending.custom(customFrom, customTo)
        else -> CardSpending.Range.Statement(shownBack)
    }
    val span = CardSpending.span(range, statementDay, today)
    val hidden = Money.isHidden
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Where the viewport and the "By category" header sit on screen, for "All N" to scroll to the list. Not state: only a tap reads them.
    val tops = remember { FloatArray(2) }

    Column(
        Modifier.fillMaxSize().onGloballyPositioned { tops[0] = it.positionInRoot().y }.verticalScroll(scroll)
            .padding(contentPadding).widthIn(max = 720.dp),
    ) {
        PageTop(stringResource(R.string.cards_spending_title), onBack, subtitle = card.name)
        SegmentedPill(
            listOf(stringResource(R.string.cards_spending_statement), stringResource(R.string.cards_spending_six_months), stringResource(R.string.cards_spending_custom)),
            mode,
        ) { mode = it }
        Gap(8)

        when (mode) {
            STATEMENT -> {
                StatementStepper(shownBack, oldestBack, span) { back = it }
                Gap(4)
                StatementHero(ledger, card, history, shownBack, span)
            }
            SIX_MONTHS -> {
                val bars = CardSpending.bars(card, counted, today, zone)
                SixMonthsHero(CardSpending.charged(card.id, counted, span, zone).net, span, bars, CardSpending.perStatement(bars, CardSpending.oldest(history, zone)))
                Gap(12)
                StatementBars(bars, selected = shownBack.coerceAtLeast(1), hidden) { b -> back = b; mode = STATEMENT }
            }
            else -> {
                CustomDates(customFrom, customTo, today) { from, to -> customFrom = from; customTo = to }
                Gap(12)
                CustomHero(CardSpending.charged(card.id, counted, span, zone), span)
            }
        }

        val lines = CardSpending.byCategory(card.id, counted, span, ledger.categories, zone)
        val open: (Long?, String?) -> Unit = { categoryId, noteKey -> onOpenEntries(span.from.toEpochDay(), span.lastDay.toEpochDay(), categoryId, noteKey) }
        if (lines.isEmpty()) {
            Text(stringResource(R.string.cards_spending_nothing), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            val noCategory = Category(id = NO_CATEGORY, name = stringResource(R.string.cards_spending_no_category), kind = CategoryKind.EXPENSE, color = Kassa.colors.ink3.toArgb())
            val noneName = noCategory.name
            val top = lines.filter { it.amount > 0 }.take(3).map { l -> l.categoryId?.let { ledger.categoryById[it] } to l.amount }
            if (top.isNotEmpty()) {
                SectionHeader(
                    stringResource(R.string.cards_spending_where_charges_went), stringResource(R.string.cards_spending_all, lines.size),
                    onClick = { scope.launch { scroll.animateScrollTo((scroll.value + tops[1] - tops[0]).roundToInt().coerceAtLeast(0)) } },
                )
                CategoryTiles(top, noneName) { c -> open(c?.id, null) }
            }

            SectionHeader(stringResource(R.string.cards_spending_by_category), modifier = Modifier.onGloballyPositioned { tops[1] = it.positionInRoot().y })
            val catLines = lines.map { l ->
                val c = l.categoryId?.let { ledger.categoryById[it] } ?: noCategory
                val note = if (hidden) pluralStringResource(R.plurals.cards_spending_count, l.count, l.count)
                else pluralStringResource(R.plurals.cards_spending_share_count, l.count, (l.permille + 5) / 10, l.count)
                CatLine(c, l.amount, null, null, note = note)
            }
            CategoryLines(catLines, bars = !hidden, chevrons = true) { c -> open(c.id.takeIf { it != NO_CATEGORY }, null) }

            BiggestAndOften(
                ledger,
                biggest = CardSpending.biggest(card.id, counted, span, zone),
                often = CardSpending.mostOften(card.id, counted, span, zone),
                tab = listTab, onTab = { listTab = it }, onEdit = onEdit,
            ) { key -> open(null, key) }
        }
        Gap(24)
    }
}

/** "‹ 16 Oct – 15 Nov ›": the statement shown, stepping back to the card's first one and forward to this cycle. */
@Composable
private fun StatementStepper(back: Int, oldestBack: Int, span: CardSpending.Span, onBack: (Int) -> Unit) {
    val label = if (back == 0) stringResource(R.string.cards_spending_until_today, shortDate(span.from))
    else stringResource(R.string.cards_spending_dates, shortDate(span.from), shortDate(span.lastDay))
    val sub = when (back) {
        0 -> stringResource(R.string.cards_spending_this_cycle)
        1 -> stringResource(R.string.cards_spending_last_statement)
        else -> null
    }
    PeriodSwitcher(
        label, sub, canBack = back < oldestBack, canForward = back > 0,
        onBack = { onBack(back + 1) }, onForward = { onBack(back - 1) },
        backLabel = stringResource(R.string.cards_spending_previous_statement),
        forwardLabel = stringResource(R.string.cards_spending_next_statement),
    )
}

/**
 * A statement, or this cycle so far: the balance (orange while the last statement is still payable), a bar of how it adds up, the lines
 * as a key, the total, then the due date and how it compares with the statement before.
 */
@Composable
private fun StatementHero(ledger: Ledger, card: Account, history: List<Transaction>, back: Int, span: CardSpending.Span) {
    val a = CardSpending.addsUp(card, history, span, ledger.zone)
    // Only the last statement can still be due; older ones are history, and this cycle has no statement yet.
    val payable = if (back == 1 && history.isNotEmpty()) {
        CardCycle.snapshot(card, history, ledger.today, ledger.zone, balance = ledger.accounts.balances[card.id] ?: balanceOf(card, history)).payable
    } else 0L
    val tint = if (payable > 0) payableTint(a.total) else cardTint(a.total)
    val vs = CardSpending.vsLastStatement(card, history, back, ledger.today, ledger.zone)
    TonalHero(if (payable > 0) HeroTone.ORANGE else HeroTone.GREY) {
        HeroLabel(stringResource(if (back == 0) R.string.cards_spending_so_far else R.string.cards_spending_statement_balance))
        BigMoney(Math.abs(a.total), sizeSp = 36f, color = tint)
        if (!Money.isHidden) AddsUpBar(CardSpending.parts(a))
        Gap(6)
        KeyLine(Kassa.colors.ink3, stringResource(R.string.cards_spending_left_from_last), cardMoney(a.start), cardTint(a.start))
        KeyLine(Kassa.colors.ink, stringResource(R.string.cards_spending_charges_count, a.chargeCount), Money.format(a.charges))
        // Money back and payments are in your favour: green, never a minus.
        if (a.refundCount > 0) KeyLine(Kassa.colors.positive, stringResource(R.string.cards_spending_refunds_count, a.refundCount), Money.format(a.refunds), figureColor(Kassa.colors.positive))
        KeyLine(Kassa.colors.positive, stringResource(R.string.cards_spending_payments_count, a.paymentCount), Money.format(a.payments), figureColor(Kassa.colors.positive))
        if (a.other != 0L) KeyLine(Kassa.colors.ink2, stringResource(R.string.cards_spending_other_changes), cardMoney(a.other), cardTint(a.other))
        HeroRule()
        KeyLine(null, stringResource(if (back == 0) R.string.cards_spending_total_balance else R.string.cards_spending_statement_balance), cardMoney(a.total), tint, strong = true)
        // While hidden a change gives the size or direction away, so it is left out.
        val change = vs?.takeIf { !Money.isHidden }?.let { v ->
            when {
                v > 0 -> stringResource(R.string.cards_spending_up, Money.format(v))
                v < 0 -> stringResource(R.string.cards_spending_down, Money.format(-v))
                else -> Money.format(0)
            }
        }
        val dueLabel = stringResource(R.string.cards_spending_due)
        val vsLabel = stringResource(R.string.cards_spending_vs_last)
        if (back >= 1 || change != null) {
            HeroRule()
            when {
                back >= 1 && change != null -> HeroFoot(dueLabel, shortDate(CardSpending.dueOf(card, back, ledger.today)), vsLabel, change)
                back >= 1 -> HeroFoot(dueLabel, shortDate(CardSpending.dueOf(card, back, ledger.today)))
                change != null -> HeroFoot(vsLabel, change)
            }
        }
    }
}

/** One rounded track split by how big each line of a statement is: what was left in ink3, charges in ink, money back and payments green. */
@Composable
private fun AddsUpBar(parts: List<Pair<CardSpending.Part, Long>>) {
    if (parts.isEmpty()) return
    val k = Kassa.colors
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(8.dp).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.forEach { (part, size) ->
            val color = when (part) {
                CardSpending.Part.START -> k.ink3
                CardSpending.Part.CHARGES -> k.ink
                CardSpending.Part.REFUNDS, CardSpending.Part.PAYMENTS -> k.positive
                CardSpending.Part.OTHER -> k.ink2
            }
            Box(Modifier.weight(size.toFloat()).fillMaxHeight().background(color))
        }
    }
}

/** A line of the hero's key: a small swatch of its colour in the bar (none for the total), the label, and the figure on the right. */
@Composable
private fun KeyLine(swatch: Color?, label: String, value: String, valueColor: Color = Kassa.colors.ink, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (swatch != null && !Money.isHidden) Box(Modifier.padding(end = 8.dp).size(8.dp).clip(CircleShape).background(swatch))
        Text(label, style = if (strong) KassaType.bodyStrong else KassaType.small, color = if (strong) Kassa.colors.ink else heroInk(), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(value, style = KassaType.bodyStrong, color = valueColor, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Six statements: what was charged less refunds, about how much a statement comes to, and the highest one. */
@Composable
private fun SixMonthsHero(net: Long, span: CardSpending.Span, bars: List<CardSpending.StatementBar>, perStatement: Long?) {
    TonalHero(HeroTone.GREY) {
        HeroLabel(stringResource(R.string.cards_spending_charged_dates, shortDate(span.from), shortDate(span.lastDay)))
        // Refunds past what was charged are in your favour: green, never a minus.
        BigMoney(Math.abs(net), sizeSp = 36f, color = spendingColor(net))
        val highest = CardSpending.highest(bars)
        val perLabel = stringResource(R.string.cards_spending_per_statement)
        val highLabel = stringResource(R.string.cards_spending_highest)
        val highValue = highest?.let { stringResource(R.string.cards_spending_highest_value, monthShort(it.span.lastDay), Money.format(it.charged)) }
        if (perStatement != null || highValue != null) {
            HeroRule()
            when {
                perStatement != null && highValue != null -> HeroFoot(perLabel, Money.format(perStatement), highLabel, highValue)
                perStatement != null -> HeroFoot(perLabel, Money.format(perStatement))
                highValue != null -> HeroFoot(highLabel, highValue)
            }
        }
    }
}

/** Chosen dates: what was charged less refunds, how many charges and the refunds. */
@Composable
private fun CustomHero(charged: CardSpending.Charged, span: CardSpending.Span) {
    TonalHero(HeroTone.GREY) {
        HeroLabel(stringResource(R.string.cards_spending_charged_dates, shortDate(span.from), shortDate(span.lastDay)))
        BigMoney(Math.abs(charged.net), sizeSp = 36f, color = spendingColor(charged.net))
        HeroRule()
        val charges = stringResource(R.string.cards_spending_charges)
        if (charged.refundCount > 0) HeroFoot(charges, charged.chargeCount.toString(), stringResource(R.string.cards_spending_refunds), Money.format(charged.refunds))
        else HeroFoot(charges, charged.chargeCount.toString())
    }
}

/** From and To, each the usual date row (Today, Yesterday, another day on the calendar). */
@Composable
private fun CustomDates(fromDay: Long, toDay: Long, today: LocalDate, onChange: (Long, Long) -> Unit) {
    val r = CardSpending.custom(fromDay, toDay)
    val from = localDateOfEpochDay(r.fromDay)
    val to = localDateOfEpochDay(r.toDay)
    Text(stringResource(R.string.cards_spending_from), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    DateRow(from, today, max = to) { d -> onChange(d.toEpochDay(), r.toDay) }
    Text(stringResource(R.string.cards_spending_to), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    DateRow(to, today, min = from) { d -> onChange(r.fromDay, d.toEpochDay()) }
}

/**
 * One bar per statement, oldest first, each a 48dp-wide target that opens that statement. The [selected] statement's bar is ink, the
 * rest track colour; a statement with nothing charged draws a small stub. The chart's height follows the font size ([scaledDp]); each
 * bar reads as words ("Statement 16 Oct – 15 Nov, $273.00"). While hidden the bars are left out and only the masked figures and months stay.
 */
@Composable
private fun StatementBars(bars: List<CardSpending.StatementBar>, selected: Int, hidden: Boolean, onOpen: (Int) -> Unit) {
    val max = (bars.maxOfOrNull { it.charged } ?: 0L).coerceAtLeast(1L)
    val chart = scaledDp(110.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEach { b ->
            val words = stringResource(R.string.cards_spending_bar, shortDate(b.span.from), shortDate(b.span.lastDay), Money.format(b.charged))
            val on = b.back == selected
            val color = if (on) Kassa.colors.ink else Kassa.colors.track
            Column(
                Modifier.weight(1f).widthIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { onOpen(b.back) }
                    .clearAndSetSemantics { contentDescription = words; role = Role.Button; this.selected = on }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(chart).padding(horizontal = 6.dp), contentAlignment = Alignment.BottomCenter) {
                    if (!hidden) {
                        val share = if (b.charged > 0) (b.charged.toFloat() / max).coerceIn(0.03f, 1f) else 0f
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            // The figure sits just above its bar.
                            Text(Money.format(b.charged, wholeDollars = true), style = KassaType.tiny, color = if (on) Kassa.colors.ink else Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 4.dp))
                            if (share > 0f) Box(Modifier.fillMaxWidth().height(chart * share * 0.8f).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(color))
                            else Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(color))
                        }
                    } else {
                        Text(Money.format(b.charged, wholeDollars = true), style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1, textAlign = TextAlign.Center)
                    }
                }
                Text(monthShort(b.span.lastDay), style = KassaType.tiny, color = Kassa.colors.ink, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** The biggest charges and what the card was used for most often, as two tabs in one spot (one header when only one has rows). */
@Composable
private fun BiggestAndOften(
    ledger: Ledger,
    biggest: List<Transaction>,
    often: List<CardSpending.NoteGroup>,
    tab: Int,
    onTab: (Int) -> Unit,
    onEdit: (Transaction) -> Unit,
    onNote: (String) -> Unit,
) {
    if (biggest.isEmpty() && often.isEmpty()) return
    val shown = when {
        often.isEmpty() -> 0
        biggest.isEmpty() -> 1
        else -> tab
    }
    if (biggest.isNotEmpty() && often.isNotEmpty()) {
        Gap(20)
        SegmentedPill(listOf(stringResource(R.string.cards_spending_biggest), stringResource(R.string.cards_spending_most_often)), shown, onSelect = onTab)
        Gap(4)
    } else {
        SectionHeader(stringResource(if (shown == 0) R.string.cards_spending_biggest else R.string.cards_spending_most_often))
    }
    if (shown == 0) biggest.forEachIndexed { i, t -> TransactionRow(t, ledger, showDivider = i < biggest.lastIndex, onClick = onEdit, showDate = true) }
    else often.forEachIndexed { i, g -> NoteRow(g, last = i == often.lastIndex) { onNote(g.key) } }
}

/** One note the card was used for often: "<note> · N times", then the total and a chevron. It opens that note's charges. */
@Composable
private fun NoteRow(g: CardSpending.NoteGroup, last: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.cards_spending_note_times, g.count, g.name, g.count), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(Money.format(g.total), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            Icon(Chevron(left = false), null, tint = Kassa.colors.ink3, modifier = Modifier.padding(start = 4.dp).size(18.dp))
        }
        if (!last) androidx.compose.material3.HorizontalDivider(color = Kassa.colors.line)
    }
}

/**
 * The charges behind one line of "Where it went": one top-level category ([categoryId], null with no [noteKey] for entries with no
 * category) or one note ([noteKey]) on [card] from [fromDay] to [toDay]. A grey hero with what it came to, how many entries, its share
 * of what was charged and, for a statement, the same line on the statement before; then the entries by day, each opening its entry.
 */
@Composable
fun CardSpendingEntriesPage(
    ledger: Ledger,
    card: Account,
    history: List<Transaction>?,
    fromDay: Long,
    toDay: Long,
    categoryId: Long?,
    noteKey: String?,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    onEdit: (Transaction) -> Unit,
) {
    val zone = ledger.zone
    val span = CardSpending.spanOf(fromDay, toDay)
    val filter: CardSpending.Filter = if (noteKey != null) CardSpending.Filter.Note(noteKey) else CardSpending.Filter.Category(categoryId)
    val counted = remember(history, ledger.loans, ledger.categories) { history?.let { ledger.counted(it) } }
    val title = when {
        noteKey != null -> counted?.let { CardSpending.noteName(card.id, it, span, zone, noteKey) } ?: noteKey
        else -> categoryId?.let { ledger.categoryById[it]?.name } ?: stringResource(R.string.cards_spending_no_category)
    }
    val subtitle = stringResource(R.string.cards_spending_entries_sub, card.name, shortDate(span.from), shortDate(span.lastDay))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).widthIn(max = 720.dp)) {
        PageTop(title, onBack, subtitle = subtitle)
        if (counted != null) EntriesBody(ledger, card, counted, span, filter, onEdit)
        Gap(24)
    }
}

/** The entries page under its top bar, once the card's entries are read. */
@Composable
private fun EntriesBody(ledger: Ledger, card: Account, counted: List<Transaction>, span: CardSpending.Span, filter: CardSpending.Filter, onEdit: (Transaction) -> Unit) {
    val zone = ledger.zone
    Column {
        val picked = CardSpending.picked(card.id, counted, span, ledger.categories, zone, filter)
        val last = CardSpending.lastStatementAmount(card, counted, span, ledger.categories, zone, filter, ledger.today)
        TonalHero(HeroTone.GREY) {
            HeroLabel(stringResource(R.string.cards_spending_spent))
            BigMoney(Math.abs(picked.amount), sizeSp = 36f, color = spendingColor(picked.amount))
            HeroRule()
            val entriesLabel = stringResource(R.string.cards_spending_entries)
            // A share would give the size away while hidden.
            if (!Money.isHidden && picked.amount > 0) {
                HeroFoot(entriesLabel, picked.count.toString(), stringResource(R.string.cards_spending_share), stringResource(R.string.cards_spending_percent, (picked.permille + 5) / 10))
            } else {
                HeroFoot(entriesLabel, picked.count.toString())
            }
            if (last != null) {
                Gap(4)
                HeroFoot(stringResource(R.string.cards_spending_last_statement), spendingText(last))
            }
        }
        val days = CardSpending.byDay(card.id, CardSpending.entries(card.id, counted, span, ledger.categories, zone, filter), zone)
        if (days.isEmpty()) {
            Text(stringResource(R.string.cards_spending_nothing_listed), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 16.dp))
        }
        days.forEach { d ->
            DayHeader(dayLabel(d.day, ledger.today), spendingText(d.amount))
            d.entries.forEachIndexed { i, t -> TransactionRow(t, ledger, showDivider = i < d.entries.lastIndex, onClick = onEdit) }
        }
    }
}
