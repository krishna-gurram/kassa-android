package app.kassa.money.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * One line of text that never ellipsizes: when it is wider than its space it steps its size down (to [minSize] at the least) until it
 * fits, and draws only once it does. For a chart's labels, where several sit side by side in narrow cells and must not overlap.
 */
@Composable
fun FitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, minSize: TextUnit = 8.sp) {
    var size by remember(text, style.fontSize) { mutableStateOf(style.fontSize) }
    var ready by remember(text, style.fontSize) { mutableStateOf(false) }
    Text(
        text, style = style.copy(fontSize = size), color = color, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
        modifier = modifier.drawWithContent { if (ready) drawContent() },
        onTextLayout = { r -> if (r.didOverflowWidth && size.value * 0.9f >= minSize.value) size *= 0.9f else ready = true },
    )
}
