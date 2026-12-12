package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.util.Currency

/** The calculator button for the end of an amount field. */
@Composable
fun CalculatorButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(Icons.Filled.Calculate, contentDescription = stringResource(R.string.calculator)) }
}

/**
 * A small calculator for an amount field, as the old app had: it starts from the field's amount ([initial]), and OK
 * gives the result rounded half up to [currencyCode]'s decimals, written with the language's decimal separator. A
 * negative result cannot be used, because amounts are typed without a sign.
 */
@Composable
fun CalculatorDialog(initial: String, currencyCode: String, onResult: (String) -> Unit, onDismiss: () -> Unit) {
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    var expression by rememberSaveable { mutableStateOf(initial.filter { it.isDigit() || it == '.' || it == ',' || CalculatorMath.isOperator(it) }.replace('.', separator).replace(',', separator)) }
    val decimals = runCatching { Currency.getInstance(currencyCode).defaultFractionDigits }.getOrNull()?.takeIf { it >= 0 } ?: 2
    val value = CalculatorMath.evaluate(expression)
    val result = value?.let { CalculatorMath.rounded(it, decimals) }
    fun typed(number: BigDecimal) = number.toPlainString().replace('.', separator)

    fun press(key: Char) {
        expression = when {
            // An operator replaces one just typed, so a slip is corrected by typing the right one.
            CalculatorMath.isOperator(key) && expression.lastOrNull()?.let(CalculatorMath::isOperator) == true ->
                if (key == CalculatorMath.MINUS && expression.last() != CalculatorMath.MINUS) expression + key else expression.dropLast(1) + key
            CalculatorMath.isOperator(key) && expression.isEmpty() && key != CalculatorMath.MINUS -> expression
            else -> expression + key
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Calculate, contentDescription = null) },
        title = { Text(stringResource(R.string.calculator)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    expression.ifEmpty { "0" },
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    when {
                        result == null -> " "
                        result.signum() < 0 -> stringResource(R.string.calculator_negative)
                        else -> "= ${typed(result)} $currencyCode"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result != null && result.signum() < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth(),
                )
                val rows = listOf(
                    listOf("7", "8", "9", CalculatorMath.DIVIDE.toString()),
                    listOf("4", "5", "6", CalculatorMath.TIMES.toString()),
                    listOf("1", "2", "3", CalculatorMath.MINUS.toString()),
                    listOf("0", separator.toString(), "=", CalculatorMath.PLUS.toString()),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Key("C", Modifier.weight(1f)) { expression = "" }
                    OutlinedButton(onClick = { expression = expression.dropLast(1) }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = stringResource(R.string.calculator_delete))
                    }
                }
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { key ->
                            when {
                                key == "=" -> Key(key, Modifier.weight(1f), tonal = true) { value?.let { expression = typed(it.stripTrailingZeros().let { v -> if (v.scale() < 0) v.setScale(0) else v }) } }
                                key.length == 1 && CalculatorMath.isOperator(key[0]) -> Key(key, Modifier.weight(1f), tonal = true) { press(key[0]) }
                                else -> Key(key, Modifier.weight(1f)) { press(key[0]) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { result?.let { onResult(typed(it)) } },
                enabled = result != null && result.signum() >= 0,
            ) { Text(stringResource(R.string.choice_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.choice_cancel)) } },
    )
}

@Composable
private fun RowScope.Key(label: String, modifier: Modifier, tonal: Boolean = false, onClick: () -> Unit) {
    if (tonal) {
        FilledTonalButton(onClick = onClick, modifier = modifier.height(48.dp)) { Text(label, style = MaterialTheme.typography.titleMedium) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.height(48.dp)) { Text(label, style = MaterialTheme.typography.titleMedium) }
    }
}
