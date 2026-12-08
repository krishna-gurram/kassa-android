package app.kassa.money.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.domain.Category
import app.kassa.money.domain.Money
import app.kassa.money.domain.OverviewTiles
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType

/**
 * The top categories as tinted tiles, each as wide as its share of the ones shown (`domain/OverviewTiles`, with a floor so a small one
 * still shows its name and amount; equal while Hide balances is on): a stripe of the category's color, its icon, name and amount. Two
 * categories may share a color; the tiles keep them apart. Overview's spending and income and a card's "Where it went" use it. A null
 * category is entries with none, named [noneName]. [onTap] gets the tile's category.
 */
@Composable
fun CategoryTiles(top: List<Pair<Category?, Long>>, noneName: String, modifier: Modifier = Modifier, onTap: (Category?) -> Unit) {
    val weights = OverviewTiles.weights(top.map { it.second }, Money.isHidden)
    val none = Kassa.colors.ink3
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        top.forEachIndexed { i, (c, amt) ->
            val color = c?.let { Color(it.color) } ?: none
            val name = c?.name ?: noneName
            Row(
                Modifier.weight(weights[i] / 1000f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .background(color.copy(alpha = 0.18f)).clickable(role = Role.Button) { onTap(c) },
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(color))
                Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryIconView(c?.icon, color, 30, fallback = name.take(1))
                        Text(name, style = KassaType.tiny, color = Kassa.colors.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
                    }
                    Text(Money.format(amt, wholeDollars = true), style = KassaType.bodyStrong, color = Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
