package app.kassa.money.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kassa.money.R
import app.kassa.money.domain.AmountPad
import app.kassa.money.domain.Calculator
import app.kassa.money.domain.InputRules
import app.kassa.money.domain.Money
import app.kassa.money.domain.NumberText
import app.kassa.money.ui.importer.PrimaryButton
import app.kassa.money.ui.theme.Kassa
import app.kassa.money.ui.theme.KassaType
import app.kassa.money.ui.theme.scaledSp

/**
 * Whether the pad's calculator is open, kept across rotating and folding like the page's own typed amount. The entry, refund and
 * bill pages each hold one and show [CalculatorSheet] while it is open.
 */
@Composable
internal fun rememberCalculatorOpen() = rememberSaveable { mutableStateOf(false) }

/**
 * The calculator over the number pad: the expression, its result, the keys (digits, the decimal mark, + − × ÷, C, %, ⌫ and =) and
 * "Use <amount>". It opens on [typed] (what the pad has, with a point). [onUse] gets the result in cents; ✕ or dismissing changes
 * nothing. Every rule is [Calculator]; a typed amount is never masked, so the figures here ignore Hide balances like the pad's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalculatorSheet(typed: String, onUse: (Long) -> Unit, onDismiss: () -> Unit) {
    var expr by rememberSaveable { mutableStateOf(Calculator.start(typed)) }
    val result = Calculator.evaluate(expr)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Kassa.colors.raised,
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 640.dp).align(Alignment.CenterHorizontally).verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
        ) {
            val closeText = stringResource(R.string.entry_calc_close)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Close, closeText, tint = Kassa.colors.ink) }
                Text(stringResource(R.string.entry_calc_title), style = KassaType.section, color = Kassa.colors.ink, modifier = Modifier.padding(start = 4.dp))
            }
            Text(
                Calculator.display(expr).ifEmpty { " " }, style = KassaType.small, color = Kassa.colors.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Text(
                when (result.problem) {
                    Calculator.Problem.DIVIDE_BY_ZERO -> "—"
                    else -> typedText(result.cents ?: 0L)
                },
                style = KassaType.hero.copy(fontSize = scaledSp(40f)),
                color = if ((result.cents ?: 0L) < 0) Kassa.colors.attention else Kassa.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
            val why = when (result.problem) {
                Calculator.Problem.DIVIDE_BY_ZERO -> stringResource(R.string.entry_calc_divide_by_zero)
                Calculator.Problem.NEGATIVE -> stringResource(R.string.entry_calc_negative)
                Calculator.Problem.ZERO -> stringResource(R.string.entry_calc_zero)
                Calculator.Problem.TOO_LARGE -> stringResource(R.string.entry_calc_too_large, typedText(InputRules.AMOUNT_MAX))
                Calculator.Problem.EMPTY, null -> null
            }
            Text(
                why ?: " ", style = KassaType.small, color = Kassa.colors.attention, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            CalculatorKeys(Modifier.padding(top = 8.dp)) { k -> expr = Calculator.press(expr, k) }
            Box(Modifier.padding(top = 12.dp)) {
                val cents = result.cents
                if (result.usable && cents != null) PrimaryButton(stringResource(R.string.entry_calc_use, typedText(cents))) { onUse(cents) }
                else PrimaryButton(stringResource(R.string.entry_calc_use_nothing), enabled = false) {}
            }
        }
    }
}

/** A worked-out amount the way the entry page shows what is typed: the symbol in front, the phone's marks, a minus when below zero. */
private fun typedText(cents: Long): String {
    val body = Money.symbol + AmountPad.display(AmountPad.typedOf(if (cents < 0) -cents else cents))
    return if (cents < 0) "−$body" else body
}

/** The calculator's keys, four columns: C ⌫ % ÷ / 7 8 9 × / 4 5 6 − / 1 2 3 + / . 0 and a wide =. */
@Composable
private fun CalculatorKeys(modifier: Modifier, onKey: (String) -> Unit) {
    val rows = listOf(
        listOf("C", "del", "%", "/"),
        listOf("7", "8", "9", "*"),
        listOf("4", "5", "6", "-"),
        listOf("1", "2", "3", "+"),
        listOf(".", "0", "="),
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(Modifier.height(KEY_HEIGHT), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k -> CalcKey(k, if (k == "=") 2f else 1f, onKey) }
            }
        }
    }
}

@Composable
private fun RowScope.CalcKey(key: String, weight: Float, onKey: (String) -> Unit) {
    val operator = key in setOf("/", "*", "-", "+", "%", "C", "del")
    val equals = key == "="
    val label = when (key) {
        "/" -> "÷"; "*" -> "×"; "-" -> "−"; "del" -> "⌫"; "." -> NumberText.decimalMark().toString()
        else -> key
    }
    val description = when (key) {
        "/" -> stringResource(R.string.entry_calc_divide)
        "*" -> stringResource(R.string.entry_calc_times)
        "-" -> stringResource(R.string.entry_calc_minus)
        "+" -> stringResource(R.string.entry_calc_plus)
        "%" -> stringResource(R.string.entry_calc_percent)
        "C" -> stringResource(R.string.entry_calc_clear)
        "=" -> stringResource(R.string.entry_calc_equals)
        "del" -> stringResource(R.string.entry_delete_key)
        "." -> stringResource(R.string.entry_decimal_mark)
        else -> null
    }
    Box(
        Modifier.weight(weight).fillMaxHeight().clip(RoundedCornerShape(12.dp))
            .background(if (equals) Kassa.colors.ink else if (operator) Kassa.colors.chip else Kassa.colors.ground)
            .clickable(role = Role.Button) { onKey(key) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = KassaType.body.copy(fontSize = scaledSp(24f), fontWeight = FontWeight.Medium),
            color = if (equals) Kassa.colors.onInk else Kassa.colors.ink, textAlign = TextAlign.Center,
            modifier = if (description != null) Modifier.clearAndSetSemantics { contentDescription = description } else Modifier,
        )
    }
}
