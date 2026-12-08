package app.kassa.money.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.ui.LocalSettings
import app.kassa.money.ui.activity.Chevron
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/**
 * The bar at the top of every page: back, then the page's name, then [trailing] and the Hide balances switch. Without
 * [onBack] the space stays empty. [amounts] is false only for pages that show no amounts (most of Settings, forms),
 * so a new page gets the switch by default.
 */
@Composable
fun PageTop(title: String, onBack: (() -> Unit)?, amounts: Boolean = true, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) { Icon(Chevron(left = true), stringResource(R.string.common_back), tint = Kassa.colors.ink) }
        } else {
            Spacer(Modifier.width(4.dp))
        }
        if (subtitle == null) {
            Text(title, style = KassaType.section, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        } else {
            // A small line under the name says whose page it is ("Travel card · 16 Oct – 15 Nov").
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(title, style = KassaType.section, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = KassaType.small, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
        if (amounts) HideBalancesButton()
    }
}

/**
 * The top of a tab: its title, then [trailing] and the Hide balances switch. Every tab that shows amounts uses this, so
 * the switch sits in the same corner everywhere.
 */
@Composable
fun TabTop(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = KassaType.title, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
        HideBalancesButton()
    }
}

/**
 * The eye that hides or shows every amount in the app at once (see Settings.hideAmounts). It shows what the screen is
 * doing now: an open eye while amounts show, a crossed one while they're hidden.
 */
@Composable
fun HideBalancesButton() {
    val settings = LocalSettings.current
    val hidden = settings.hideAmounts
    IconButton(onClick = { settings.chooseHideAmounts(!hidden) }, modifier = Modifier.size(48.dp)) {
        Icon(
            if (hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            if (hidden) stringResource(R.string.common_show_balances) else stringResource(R.string.common_hide_balances),
            tint = Kassa.colors.ink,
        )
    }
}

/** The one summary block on a screen: a tonal hero (see [TonalHero]); grey unless the caller gives it a tone. */
@Composable
fun RaisedPanel(modifier: Modifier = Modifier, tone: HeroTone = HeroTone.GREY, content: @Composable ColumnScope.() -> Unit) {
    TonalHero(tone, modifier, content)
}

enum class Tone { NEUTRAL, ATTENTION, POSITIVE }

/** A small rounded label for state: due soon, paid in full and similar. */
@Composable
fun StatusChip(text: String, tone: Tone = Tone.NEUTRAL) {
    val fg = when (tone) { Tone.NEUTRAL -> Kassa.colors.ink2; Tone.ATTENTION -> Kassa.colors.attention; Tone.POSITIVE -> Kassa.colors.positive }
    val bg = when (tone) { Tone.NEUTRAL -> Kassa.colors.chip; else -> fg.copy(alpha = 0.14f) }
    Box(Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, style = KassaType.tiny, color = fg, maxLines = 1)
    }
}

/**
 * "Are you sure?" before anything that removes or replaces data. The confirm button names the action,
 * the dismiss button keeps things as they are.
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: String = stringResource(R.string.common_cancel),
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Kassa.colors.raised,
        title = { Text(title, style = KassaType.section, color = Kassa.colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = { Text(body, style = KassaType.body, color = Kassa.colors.ink2) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) {
                Text(confirm, style = KassaType.bodyStrong, color = if (destructive) Kassa.colors.attention else Kassa.colors.ink)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss, style = KassaType.bodyStrong, color = Kassa.colors.ink) } },
    )
}

/** What the right pane shows on the unfolded screen before anything is picked. */
@Composable
fun PanePlaceholder(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 120.dp, start = 24.dp, end = 24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = KassaType.body, color = Kassa.colors.ink3)
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = if (n == 1) "1 $one" else "$n $many"

/** A label and a value on one line, like Settings rows. With [onClick] it shows a chevron and opens a page. */
@Composable
fun ValueRow(label: String, value: String, color: androidx.compose.ui.graphics.Color = Kassa.colors.ink, onClick: (() -> Unit)? = null, last: Boolean = false) {
    Column(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = KassaType.body, color = Kassa.colors.ink, modifier = Modifier.weight(1f))
            Text(value, style = KassaType.bodyStrong, color = color)
            if (onClick != null) Icon(Chevron(left = false), null, tint = Kassa.colors.ink3, modifier = Modifier.padding(start = 6.dp))
        }
        if (!last) androidx.compose.material3.HorizontalDivider(color = Kassa.colors.line)
    }
}

/**
 * A period with arrows at the edges and its label centred: months on Activity and accounts, statements on cards. With
 * [onLabel] the label is tappable and shows a small down arrow (it opens a picker).
 */
@Composable
fun PeriodSwitcher(
    label: String, sub: String?, canBack: Boolean, canForward: Boolean, onBack: () -> Unit, onForward: () -> Unit, onLabel: (() -> Unit)? = null,
    /** What the arrows say to TalkBack; "Previous" and "Next" unless the page names what they step through ("Previous statement"). */
    backLabel: String? = null, forwardLabel: String? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SwitchArrow(left = true, enabled = canBack, onClick = onBack, label = backLabel)
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .then(if (onLabel != null) Modifier.clickable(onClickLabel = stringResource(R.string.common_choose_month), role = androidx.compose.ui.semantics.Role.Button, onClick = onLabel) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = KassaType.section, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (onLabel != null) Icon(app.kassa.money.ui.activity.ChevronDown(), null, tint = Kassa.colors.ink, modifier = Modifier.padding(start = 2.dp).size(20.dp))
            }
            if (sub != null) Text(sub, style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1)
        }
        SwitchArrow(left = false, enabled = canForward, onClick = onForward, label = forwardLabel)
    }
}

/** A plain chevron in a 48dp touch target; dimmed when there's nowhere to go. */
@Composable
private fun SwitchArrow(left: Boolean, enabled: Boolean, onClick: () -> Unit, label: String? = null) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(Chevron(left = left), label ?: if (left) stringResource(R.string.common_previous) else stringResource(R.string.common_next), tint = if (enabled) Kassa.colors.ink else Kassa.colors.ink3.copy(alpha = 0.4f))
    }
}

/** Swipe left or right across the content to step [onShift] by -1 (back in time) or +1. */
fun Modifier.swipeShift(onShift: (Int) -> Unit): Modifier = this.pointerInput(onShift) {
    var dx = 0f
    detectHorizontalDragGestures(
        onDragStart = { dx = 0f },
        onDragEnd = { if (dx > 120f) onShift(-1) else if (dx < -120f) onShift(1) },
        onHorizontalDrag = { _, d -> dx += d },
    )
}

/**
 * Items top to bottom, as many as fit whole in the height it's given; the rest are left out rather than cut
 * or scrolled. Gives Overview and Insights a screen that fills without scrolling on any screen size.
 */
@Composable
fun FitColumn(modifier: Modifier = Modifier, spacing: androidx.compose.ui.unit.Dp = 0.dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier.clipToBounds()) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val placed = mutableListOf<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (m in measurables) {
            val p = m.measure(loose)
            val need = used + (if (placed.isEmpty()) 0 else gap) + p.height
            if (constraints.hasBoundedHeight && need > constraints.maxHeight) break
            used = need; placed += p
        }
        val h = if (constraints.hasBoundedHeight) maxOf(constraints.minHeight, used) else used
        layout(constraints.maxWidth, h) {
            var y = 0
            placed.forEachIndexed { i, p -> if (i > 0) y += gap; p.place(0, y); y += p.height }
        }
    }
}

/** Tall enough to lay a tab out to fit the screen instead of scrolling it (the cover screen in landscape isn't). */
val FIT_MIN_HEIGHT = 560.dp

