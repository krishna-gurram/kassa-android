package app.kassa.money.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kassa.money.R
import app.kassa.money.data.repo.EntryDraft
import app.kassa.money.domain.AccountType
import app.kassa.money.domain.CardCycle
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.Transaction
import app.kassa.money.domain.TxKind
import app.kassa.money.domain.dateOfMillis
import app.kassa.money.domain.isAfter
import app.kassa.money.domain.isBefore
import app.kassa.money.domain.localDateOfEpochDay
import app.kassa.money.domain.minusDays
import app.kassa.money.domain.toEpochDay
import app.kassa.money.ui.CardSnapshotFor
import app.kassa.money.ui.Ledger
import app.kassa.money.ui.common.AmountField
import app.kassa.money.ui.common.DateRow
import app.kassa.money.ui.common.Gap
import app.kassa.money.ui.common.GlyphBadge
import app.kassa.money.ui.common.PageTop
import app.kassa.money.ui.common.RaisedPanel
import app.kassa.money.ui.common.SectionHeader
import app.kassa.money.ui.common.StatusChip
import app.kassa.money.ui.common.Tone
import app.kassa.money.ui.common.TransactionRow
import app.kassa.money.ui.common.momentOn
import app.kassa.money.ui.common.monthShort
import app.kassa.money.ui.common.plural
import app.kassa.money.ui.common.shortDate
import app.kassa.money.ui.common.swipeShift
import app.kassa.money.ui.common.weekdayDate
import app.kassa.money.ui.entry.Chip
import app.kassa.money.ui.importer.PrimaryButton
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.theme.scaledSp
import kotlinx.datetime.LocalDate

/*
 * Wording follows Money Manager and card issuers:
 * Balance payable = unpaid part of the last statement (the due date applies to it).
 * Outstanding = charges since the statement date (they go on the next statement).
 * Total balance = the two together.
 */


/** Cards with something payable first, by due date; the rest by their next closing date. */
fun cardsByDueDate(ledger: Ledger): List<CardSnapshotFor> {
    val cards = ledger.cards()
    return cards.filter { it.snapshot.payable > 0 }.sortedBy { it.snapshot.due } +
        cards.filter { it.snapshot.payable == 0L }.sortedBy { it.snapshot.nextClose }
}

/**
 * A card figure as shown everywhere: what's owed in ink, a credit (paid past zero) as a green +amount.
 * Nothing is clamped, so 159 paid on 100 payable shows +59 and the total drops by it.
 */
fun cardMoney(v: Long): String = if (v < 0) Money.format(-v, showPlus = true) else Money.format(v)

/** Balance payable: orange while anything is due, green once paid past it, plain at zero. Only payable is orange. */
@Composable
fun payableTint(v: Long): androidx.compose.ui.graphics.Color = cardTint(v, owed = if (v > 0) Kassa.colors.attention else Kassa.colors.ink)

@Composable
fun cardTint(v: Long, owed: androidx.compose.ui.graphics.Color = Kassa.colors.ink): androidx.compose.ui.graphics.Color =
    if (Money.isHidden) Kassa.colors.ink else if (v < 0) Kassa.colors.positive else owed

/** A calendar-style date: month over day, orange when due within three days, green once paid in full. */
@Composable
fun DueTile(date: LocalDate, tone: Tone, large: Boolean = false, caption: String? = null) {
    val fg = when (tone) { Tone.ATTENTION -> Kassa.colors.attention; Tone.POSITIVE -> Kassa.colors.positive; Tone.NEUTRAL -> Kassa.colors.ink }
    val bg = when (tone) { Tone.NEUTRAL -> Kassa.colors.ground; else -> fg.copy(alpha = 0.14f) }
    Column(
        Modifier.widthIn(min = if (large) 66.dp else 48.dp).clip(RoundedCornerShape(if (large) 16.dp else 13.dp)).background(bg).padding(vertical = if (large) 8.dp else 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(monthShort(date).uppercase(), maxLines = 1, softWrap = false, style = KassaType.tiny.copy(fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 0.6.sp), color = if (tone == Tone.NEUTRAL) Kassa.colors.ink2 else fg)
        Text(date.dayOfMonth.toString(), style = KassaType.stat.copy(fontSize = scaledSp(if (large) 26f else 19f), lineHeight = scaledSp(if (large) 30f else 22f)), color = fg)
        if (caption != null) Text(caption.uppercase(), style = KassaType.tiny.copy(fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 0.6.sp), color = if (tone == Tone.NEUTRAL) Kassa.colors.ink2 else fg)
    }
}

/** Tone for a card's due date: attention when due soon or late, positive when paid in full. */
fun dueTone(c: CardSnapshotFor, today: LocalDate): Tone {
    val s = c.snapshot
    val days = s.daysUntilDue(today)
    return when {
        s.statementTotal > 0 && s.payable == 0L -> Tone.POSITIVE
        s.payable > 0 && days <= 3 -> Tone.ATTENTION
        else -> Tone.NEUTRAL
    }
}

/**
 * One card. First what you owe and when, then the total and what's outstanding, side by side in equal boxes,
 * then the entries behind each. Edit opens the card's details: name, last 4 digits, days, limit, balance.
 */
@Composable
fun CardPage(
    c: CardSnapshotFor,
    ledger: Ledger,
    contentPadding: PaddingValues,
    onBack: (() -> Unit)?,
    onEdit: (Transaction) -> Unit,
    onPay: () -> Unit,
    onEditCard: () -> Unit,
    /** Every entry on this card, newest first, so older statements can be shown. Falls back to the loaded months. */
    history: List<Transaction> = emptyList(),
    /** Close this card; null where closing isn't offered. */
    closing: app.kassa.money.ui.accounts.AccountClosing? = null,
    /** Opens "Where it went" on a range (`CardSpendingPage`). */
    onSpending: (app.kassa.money.domain.CardSpending.Range) -> Unit = {},
) {
    val s = c.snapshot
    val a = c.account
    val id = a.id
    val dateNote: (Transaction) -> String = { t -> shortDate(dateOf(t, ledger)) }

    // Set further down, where the statement navigator is built; a plain holder so assigning it doesn't recompose.
    val pageShift = remember { arrayOf<(Int) -> Unit>({}) }
    Column(Modifier.fillMaxSize().swipeShift { d -> pageShift[0](d) }.verticalScroll(rememberScrollState()).padding(contentPadding).widthIn(max = 720.dp)) {
        PageTop(a.name + (a.last4?.let { "  ··$it" } ?: ""), onBack) {
            androidx.compose.material3.TextButton(onClick = onEditCard) { Text(stringResource(R.string.cards_edit), style = KassaType.bodyStrong, color = Kassa.colors.ink) }
        }
        RaisedPanel(tone = if (s.payable > 0) app.kassa.money.ui.common.HeroTone.ORANGE else app.kassa.money.ui.common.HeroTone.GREEN) {
            val dueTone = dueTone(c, ledger.today)
            val days = s.daysUntilDue(ledger.today)
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.cards_balance_payable), style = KassaType.tiny, color = Kassa.colors.ink2)
                    app.kassa.money.ui.today.BigMoney(Math.abs(s.balancePayable), sizeSp = 36f, color = payableTint(s.balancePayable))
                    // While hidden the line says only when it is due: "Paid in full", "extra" or "days late" would give the size away.
                    // It opens the last statement on "Where it went".
                    val lastStatementText = stringResource(R.string.cards_spending_open_statement)
                    Row(
                        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(onClickLabel = lastStatementText, role = androidx.compose.ui.semantics.Role.Button) { onSpending(app.kassa.money.domain.CardSpending.LAST_STATEMENT) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            when {
                                Money.isHidden -> stringResource(R.string.cards_due_on, shortDate(s.due))
                                s.balancePayable < 0 -> stringResource(R.string.cards_paid_extra, Money.format(-s.balancePayable))
                                dueTone == Tone.POSITIVE -> stringResource(R.string.cards_paid_in_full)
                                s.payable == 0L -> stringResource(R.string.cards_nothing_due)
                                days < 0 -> stringResource(R.string.cards_days_late, -days)
                                days == 0L -> stringResource(R.string.cards_due_today)
                                days == 1L -> stringResource(R.string.cards_due_tomorrow)
                                else -> stringResource(R.string.cards_due_in_days, days)
                            },
                            style = KassaType.bodyStrong,
                            color = if (Money.isHidden) Kassa.colors.ink2 else when (dueTone) { Tone.ATTENTION -> Kassa.colors.attention; Tone.POSITIVE -> Kassa.colors.positive; Tone.NEUTRAL -> Kassa.colors.ink2 },
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        androidx.compose.material3.Icon(app.kassa.money.ui.activity.Chevron(left = false), null, tint = Kassa.colors.ink3, modifier = Modifier.padding(start = 2.dp).size(18.dp))
                    }
                }
                DueTile(s.due, if (Money.isHidden) Tone.NEUTRAL else dueTone, large = true, caption = stringResource(R.string.cards_due))
            }
            Gap(12)
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box2(Modifier.weight(1f).fillMaxHeight()) {
                    Text(stringResource(R.string.cards_total_balance), style = KassaType.tiny, color = Kassa.colors.ink2)
                    Text(cardMoney(s.totalBalance), style = KassaType.stat, color = cardTint(s.totalBalance), maxLines = 1)
                }
                Box2(Modifier.weight(1f).fillMaxHeight()) {
                    Text(stringResource(R.string.cards_outstanding), style = KassaType.tiny, color = Kassa.colors.ink2)
                    Text(Money.format(s.outstanding), style = KassaType.stat, color = Kassa.colors.ink, maxLines = 1)
                }
            }
            Gap(14)
            PrimaryButton(if (s.payable > 0) stringResource(R.string.cards_pay_amount, Money.format(s.payable)) else stringResource(R.string.cards_record_a_payment), onPay)
        }
        WhereItWentRow { onSpending(app.kassa.money.domain.CardSpending.LAST_STATEMENT) }
        app.kassa.money.ui.accounts.AccountStatus(ledger, a, closing)
        // Statement by statement: 0 is what's charged since the last statement, 1 the last statement, and so on back.
        var back by androidx.compose.runtime.saveable.rememberSaveable(id) { androidx.compose.runtime.mutableIntStateOf(0) }
        val all = (if (history.isNotEmpty()) history else ledger.recent).filter { it.accountId == id || it.toAccountId == id }
        val oldest = all.minOfOrNull { it.epochMillis }?.let { dateOfMillis(it, ledger.zone) }
        val statementDay = a.statementDay ?: 1
        var close = s.lastClose
        repeat((back - 1).coerceAtLeast(0)) { close = app.kassa.money.domain.CardCycle.previousClose(statementDay, close) }
        val open = app.kassa.money.domain.CardCycle.previousClose(statementDay, close)
        val (from, to) = if (back == 0) s.lastClose to ledger.today else open to close
        // A statement runs from its opening statement date up to the day before its own: the statement date starts the next one.
        val list = all.filter { dateOf(it, ledger).let { d -> !d.isBefore(from) && (if (back == 0) !d.isAfter(to) else d.isBefore(to)) } }.sortedByDescending { it.epochMillis }
        val charges = list.filter { it.kind == TxKind.EXPENSE && it.accountId == id }.sumOf { it.amount }
        val credits = list.filter { it.toAccountId == id || (it.kind == TxKind.INCOME && it.accountId == id) }.sumOf { it.amount }
        val canBack = oldest != null && from.isAfter(oldest)
        val shift: (Int) -> Unit = { d -> if (d < 0 && canBack) back++ else if (d > 0 && back > 0) back-- }
        pageShift[0] = shift
        Gap(18)
        Column {
            app.kassa.money.ui.common.PeriodSwitcher(
                if (back == 0) stringResource(R.string.cards_outstanding) else stringResource(R.string.cards_statement_on, shortDate(to)),
                when (back) {
                    0 -> stringResource(R.string.cards_since_closes, shortDate(s.lastClose), shortDate(s.nextClose))
                    1 -> stringResource(R.string.cards_due_on, shortDate(s.due))
                    else -> stringResource(R.string.cards_date_range, shortDate(from), shortDate(to.minusDays(1)))
                },
                canBack, back > 0, onBack = { shift(-1) }, onForward = { shift(1) },
            )
            Row(Modifier.padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.cards_charges_amount, Money.format(charges)), style = KassaType.small, color = Kassa.colors.ink)
                if (credits > 0) Text(stringResource(R.string.cards_payments_amount, Money.format(credits)), style = KassaType.small, color = Kassa.colors.ink2)
                if (back == 1 && !Money.isHidden) Text(if (s.payable > 0) stringResource(R.string.cards_left_to_pay, Money.format(s.payable)) else if (s.balancePayable < 0) stringResource(R.string.cards_paid_extra, Money.format(-s.balancePayable)) else stringResource(R.string.cards_paid_in_full), style = KassaType.small,
                    color = if (s.payable > 0) Kassa.colors.attention else Kassa.colors.positive)
            }
            if (list.isEmpty()) Text(if (back == 0) stringResource(R.string.cards_no_charges_since) else stringResource(R.string.cards_nothing_on_statement), style = KassaType.body, color = Kassa.colors.ink2, modifier = Modifier.padding(vertical = 8.dp))
            list.forEachIndexed { i, t -> TransactionRow(t, ledger, showDivider = i < list.lastIndex, noteOverride = dateNote(t), onClick = onEdit) }
        }
        Gap(24)
    }
}

/** "Where it went": the one way into the card's spending page, under the hero and its Pay button. */
@Composable
private fun WhereItWentRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.cards_spending_title), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.cards_spending_row_detail), style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.material3.Icon(app.kassa.money.ui.activity.Chevron(left = false), null, tint = Kassa.colors.ink3)
    }
}

/** A quieter box inside the raised panel. */
@Composable
private fun Box2(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Kassa.colors.raised.copy(alpha = 0.55f)).padding(12.dp)) { content() }
}

private fun dateOf(t: Transaction, ledger: Ledger) = dateOfMillis(t.epochMillis, ledger.zone)

/** The card's own default payment account, if you set one and it's still open. Nothing else is guessed. */
private fun defaultPayFrom(c: CardSnapshotFor, ledger: Ledger): Long? =
    c.account.payFromId?.takeIf { id -> ledger.accounts.accounts.any { it.id == id && it.isActive } }

/** Record a card payment: balance payable, total balance or another amount, from any account, on any date. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PaySheet(c: CardSnapshotFor, ledger: Ledger, onDismiss: () -> Unit, onPay: (EntryDraft) -> Unit) {
    val s = c.snapshot
    val total = s.totalBalance
    var option by rememberSaveable { mutableStateOf(if (s.payable > 0) "payable" else if (total > 0) "total" else "other") }
    var other by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf(defaultPayFrom(c, ledger)) }
    var dateDay by rememberSaveable { mutableStateOf(ledger.today.toEpochDay()) }
    val date = localDateOfEpochDay(dateDay)
    var error by remember { mutableStateOf<String?>(null) }
    val amount = when (option) { "payable" -> s.payable; "total" -> total; else -> Money.parseCents(other) ?: 0 }
    var amountProblem by remember { mutableStateOf<String?>(null) }
    val pickPaidFromText = stringResource(R.string.cards_pick_paid_from)
    val sources = ledger.accounts.accounts.filter { it.isActive && it.type in setOf(AccountType.CHECKING, AccountType.SAVINGS, AccountType.CASH) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Kassa.colors.raised) {
        app.kassa.money.ui.common.AccountPickerHost(sources, Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp).widthIn(max = 640.dp)) {
            Text(stringResource(R.string.cards_pay_account, c.account.name), style = KassaType.section, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.cards_amount), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            if (s.payable > 0) Option(stringResource(R.string.cards_option_balance_payable, Money.format(s.payable)), stringResource(R.string.cards_due_on, weekdayDate(s.due)), option == "payable") { option = "payable" }
            if (total > 0) Option(
                stringResource(R.string.cards_option_total_balance, Money.format(total)),
                if (s.outstanding > 0 && s.payable > 0) stringResource(R.string.cards_payable_plus_outstanding, Money.format(s.outstanding)) else stringResource(R.string.cards_everything_owed),
                option == "total",
            ) { option = "total" }
            Option(stringResource(R.string.cards_other_amount), stringResource(R.string.cards_partial_or_extra), option == "other") { option = "other" }
            if (option == "other") AmountField(
                other, { other = it; amountProblem = null }, stringResource(R.string.cards_amount), Modifier.fillMaxWidth().padding(top = 8.dp), problem = amountProblem,
            )
            app.kassa.money.ui.common.AccountChoiceRow(
                stringResource(R.string.cards_pay_from), from, sources, { id -> from = id; error = null }, modifier = Modifier.padding(top = 16.dp),
                recentIds = app.kassa.money.ui.common.recentAccountIds(ledger),
            )
            Text(stringResource(R.string.cards_date), style = KassaType.tiny, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            DateRow(date, ledger.today) { dateDay = it.toEpochDay() }
            error?.let { Text(it, style = KassaType.small, color = Kassa.colors.attention) }
            Gap(12)
            PrimaryButton(if (amount > 0) stringResource(R.string.cards_record_amount_payment, Money.format(amount)) else stringResource(R.string.cards_enter_an_amount)) {
                amountProblem = InputRules.amountProblem(amount)
                error = if (from == null) pickPaidFromText else null
                if (amountProblem == null && error == null) onPay(
                    EntryDraft(
                        id = null, kind = TxKind.TRANSFER, amount = amount, accountId = from, toAccountId = c.account.id,
                        categoryId = null, personId = null,
                        epochMillis = momentOn(date, ledger.today, ledger.zone),
                        note = "Card payment", splitWith = emptyList(),
                    )
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cards_cancel), color = Kassa.colors.ink2) }
        }
    }
}

@Composable
private fun Option(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) Kassa.colors.ink else Kassa.colors.line, shape)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(title, style = KassaType.bodyStrong, color = Kassa.colors.ink)
        Text(sub, style = KassaType.small, color = Kassa.colors.ink2)
    }
}
