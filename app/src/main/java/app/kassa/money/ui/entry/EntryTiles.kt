package app.kassa.money.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kassa.money.R
import app.kassa.money.ui.common.figureColor
import app.kassa.money.domain.Account
import app.kassa.money.domain.CardSnapshot
import app.kassa.money.domain.Category
import app.kassa.money.domain.Money
import app.kassa.money.domain.TxKind
import app.kassa.money.ui.common.CategoryIconView
import app.kassa.money.ui.common.accountIcon
import app.kassa.money.ui.common.monthShort
import app.kassa.money.ui.common.shortDate
import app.kassa.money.ui.common.shortDateYear
import app.kassa.money.domain.minusDays
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.theme.scaledSp
import kotlinx.datetime.LocalDate

/* The top half of the entry, refund and bill pages: the amount, the tiles that open each input, the note and split buttons, and the note editor. */

/**
 * The amount, big and centred, with the currency symbol in the same size, weight and color, the way banking apps
 * show it. A symbol made of letters (AED) gets a space before the number.
 */
@Composable
internal fun AmountHero(amount: String, income: Boolean, large: Boolean, onClick: () -> Unit) {
    val size = if (large) 60f else 52f
    val color = when { amount.isEmpty() -> Kassa.colors.ink3; income -> Kassa.colors.positive; else -> Kassa.colors.ink }
    val symbol = Money.symbol.let { if (it.last().isLetter()) "$it\u00A0" else it }
    Box(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(top = 8.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            symbol + displayAmount(amount),
            style = KassaType.hero.copy(fontSize = scaledSp(size), letterSpacing = (-1.5).sp),
            color = color, maxLines = 1, softWrap = false,
        )
    }
}

/**
 * A raised tile with a small label over one value; shows "Choose" while [empty]. Outlined while its input is open. Tiles in one row
 * share the tallest one's height (the row is `IntrinsicSize.Min`) and grow with the font, never clip. [onClick] null is a tile that
 * only shows (a refund that went back to the person who paid).
 */
@Composable
internal fun Tile(label: String, on: Boolean, empty: Boolean, modifier: Modifier, onClick: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.fillMaxHeight().heightIn(min = 56.dp).clip(shape).background(Kassa.colors.raised)
            .border(1.5.dp, if (on) Kassa.colors.ink else Color.Transparent, shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(label, style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (empty) Text(stringResource(R.string.entry_choose), style = KassaType.bodyStrong, color = Kassa.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else content()
    }
}

/** The tile's one value line: semibold, ellipsized. */
@Composable
internal fun TileValue(text: String, color: Color = Kassa.colors.ink) {
    Text(text, style = KassaType.bodyStrong, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A small line under a tile's value (a subcategory, a card's last 4, what is due). */
@Composable
internal fun TileNote(text: String, color: Color = Kassa.colors.ink3) {
    Text(text, style = KassaType.tiny.copy(fontSize = 11.sp), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun CategoryTile(top: Category?, sub: Category?, on: Boolean, modifier: Modifier, label: String = stringResource(R.string.entry_category), onClick: () -> Unit) {
    Tile(label, on, empty = top == null, modifier = modifier, onClick = onClick) {
        if (top != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIconView(top.icon, Color(top.color), 18, fallback = top.name.take(1))
                Text(top.name, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
            }
            if (sub != null) TileNote(sub.name)
        }
    }
}

/** An account tile: the name, then the last 4 or, for a card when [showDue], what is payable. */
@Composable
internal fun AccountTile(
    label: String, account: Account?, cards: Map<Long, CardSnapshot>, showDue: Boolean, twoLines: Boolean,
    on: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    Tile(label, on, empty = account == null, modifier = modifier, onClick = onClick) {
        if (account != null) {
            Text(account.name, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = if (twoLines) 2 else 1, overflow = TextOverflow.Ellipsis)
            val due = cards[account.id]?.payable ?: 0L
            if (showDue && due > 0) TileNote(stringResource(R.string.entry_amount_due, Money.format(due)), color = figureColor(Kassa.colors.attention))
            else account.last4?.takeIf { it.isNotBlank() }?.let { TileNote("··$it") }
        }
    }
}

/** The date tile: Today, Yesterday, or the date as the phone writes it. */
@Composable
internal fun DateTile(date: LocalDate, today: LocalDate, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Tile(stringResource(R.string.entry_date), on, empty = false, modifier = modifier, onClick = onClick) {
        TileValue(dayName(date, today))
    }
}

/** "Today", "Yesterday", or the date as the phone writes it (with the year when it isn't this year). */
@Composable
internal fun dayName(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.entry_today)
    today.minusDays(1) -> stringResource(R.string.entry_yesterday)
    else -> if (date.year == today.year) shortDate(date) else shortDateYear(date)
}

/**
 * The note (or a bill's name) as a raised 48dp field with a pencil, at rest: tapping it starts typing ([NoteEditor] takes over). The
 * text is what was typed, or [hint].
 */
@Composable
internal fun NoteButton(value: String, hint: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.heightIn(min = 48.dp).clip(shape).background(Kassa.colors.raised).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Edit, null, tint = Kassa.colors.ink2, modifier = Modifier.size(16.dp))
        Text(
            value.ifEmpty { hint }, style = KassaType.body, color = if (value.isEmpty()) Kassa.colors.ink3 else Kassa.colors.ink,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** The compact Split button beside the note: "Split", or "Split · 3" once shared (you and two people). Outlined while the split is open. */
@Composable
internal fun SplitButton(count: Int, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(shape).background(Kassa.colors.raised)
            .border(1.5.dp, if (on) Kassa.colors.ink else Color.Transparent, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Group, null, tint = Kassa.colors.ink2, modifier = Modifier.size(16.dp))
        Text(
            if (count > 1) stringResource(R.string.entry_split_count, count) else stringResource(R.string.entry_split),
            style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/**
 * While the note is typed the pad and tiles step aside: one summary line ([summary] on the left, the amount on the right), the note
 * field focused at the top with a Done action, and a hint that the pad comes back. The suggestions sit above the keyboard
 * ([NoteSuggestionRow] through [EntryBody]).
 */
@Composable
internal fun NoteEditor(
    summary: String, amount: String, income: Boolean, value: String, onChange: (String) -> Unit, hint: String,
    requester: FocusRequester, onDone: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(summary, style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(
            amount, style = KassaType.stat, color = if (income) Kassa.colors.positive else Kassa.colors.ink, maxLines = 1, softWrap = false,
        )
    }
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = KassaType.body.copy(color = Kassa.colors.ink, fontSize = 16.sp),
        cursorBrush = SolidColor(Kassa.colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(requester),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(Kassa.colors.raised).border(2.dp, Kassa.colors.ink, shape).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                    if (value.isEmpty()) Text(hint, style = KassaType.body.copy(fontSize = 16.sp), color = Kassa.colors.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                Box(
                    Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.entry_done), style = KassaType.bodyStrong, color = Kassa.colors.positive) }
            }
        },
    )
    Text(stringResource(R.string.entry_pad_comes_back), style = KassaType.small, color = Kassa.colors.ink2, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
}

/**
 * A raised line under the note that opens one input in the panel: a small label, a title and an optional line under it. The Split
 * line, a refund's "Refund for" and an expense's Refunds line are all this.
 */
@Composable
internal fun LineRow(label: String, title: String, sub: String?, subColor: Color = Kassa.colors.ink2, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp).clip(shape).background(Kassa.colors.raised)
            .border(1.5.dp, if (on) Kassa.colors.ink else Color.Transparent, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = KassaType.tiny.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = Kassa.colors.ink2, maxLines = 2,
            modifier = Modifier.widthIn(min = 44.dp, max = 96.dp).padding(end = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = KassaType.bodyStrong.copy(fontSize = 14.sp), color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = KassaType.tiny, color = subColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Expense, income, refund or transfer; without Refund when [refund] is false (an entry being edited keeps its page). */
@Composable
internal fun KindSwitch(selected: TxKind, refund: Boolean = true, onSelect: (TxKind) -> Unit, modifier: Modifier) {
    val options = listOfNotNull(
        TxKind.EXPENSE to stringResource(R.string.entry_expense), TxKind.INCOME to stringResource(R.string.entry_income),
        if (refund) TxKind.REFUND to stringResource(R.string.entry_refund_kind) else null, TxKind.TRANSFER to stringResource(R.string.entry_transfer),
    )
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(Kassa.colors.chip).padding(3.dp)) {
        options.forEach { (kind, label) ->
            val on = kind == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(9.dp))
                    .background(if (on) Kassa.colors.raised else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(kind) },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = KassaType.bodyStrong, color = if (on) Kassa.colors.ink else Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
