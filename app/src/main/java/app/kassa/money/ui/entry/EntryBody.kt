package app.kassa.money.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/**
 * The body of the entry and bill pages under their top bar: the form (amount, tiles, note...) and the bottom panel.
 *
 * - While the pad shows ([padShowing]) it keeps its full height ([KEY_HEIGHT] rows): on a phone the panel takes only what it needs
 *   and the form takes what is left and scrolls, so details, a split line or a refund's lines never squash the keys.
 * - Other panels (category, account, date grids) fill the rest under a form of at most half the height, which scrolls.
 * - [aboveKeyboard] (the note's suggestions while the note is typed) sits at the very bottom; the page's `imePadding` puts it just
 *   above the soft keyboard. On a phone it replaces the panel.
 * - From 600dp the form is on the left (scrolling) and the panel on the right at full height.
 * [showForm] false hides the form on a phone while a panel searches, so its results have room.
 */
@Composable
internal fun EntryBody(
    wide: Boolean,
    maxHeight: Dp,
    padShowing: Boolean,
    showForm: Boolean = true,
    form: @Composable ColumnScope.() -> Unit,
    panel: @Composable (Modifier) -> Unit,
    aboveKeyboard: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        if (wide) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxHeight().verticalScroll(rememberScrollState()), content = form)
                panel(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp))
            }
        } else {
            val fixedBottom = padShowing || aboveKeyboard != null
            if (showForm) {
                val m = if (fixedBottom) Modifier.weight(1f) else Modifier.heightIn(max = maxHeight / 2)
                Column(m.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    form()
                    Spacer(Modifier.height(10.dp))
                }
            } else if (fixedBottom) {
                Spacer(Modifier.weight(1f))
            }
            if (aboveKeyboard == null) panel(if (padShowing) Modifier.fillMaxWidth() else Modifier.weight(1f).fillMaxWidth())
        }
        aboveKeyboard?.invoke()
    }
}

/**
 * Notes used before, as one row that scrolls sideways, pinned just above the soft keyboard while the note field has focus (see
 * [EntryBody]). Each is a 48dp pill; long notes ellipsize. Nothing shows when there is nothing to offer.
 */
@Composable
internal fun NoteSuggestionRow(suggestions: List<String>, onPick: (String) -> Unit) {
    if (suggestions.isEmpty()) return
    LazyRow(
        Modifier.fillMaxWidth().background(Kassa.colors.raised).padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(suggestions, key = { it }) { text ->
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(max = 240.dp).clip(RoundedCornerShape(50)).background(Kassa.colors.ground)
                    .clickable(role = Role.Button) { onPick(text) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
