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
 * The refund parts of the entry page (see `RefundRules`): an expense's Refunds line and panel. A refund itself has its own page
 * (RefundPage). Rules live in :domain; these only lay them out.
 */

private fun dayText(t: Transaction, ledger: Ledger): String =
    dateOfMillis(t.epochMillis, ledger.zone).let { d -> if (d.year == ledger.today.year) shortDate(d) else shortDateYear(d) }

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
