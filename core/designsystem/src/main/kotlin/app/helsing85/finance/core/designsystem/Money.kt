package app.helsing85.finance.core.designsystem

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Exact text for an amount in minor units: it goes through BigDecimal, never through a floating-point number. */
fun formatMoney(minor: Long, currencyCode: String, exponent: Int, locale: Locale = Locale.getDefault()): String {
    val format = NumberFormat.getCurrencyInstance(locale)
    runCatching { format.currency = Currency.getInstance(currencyCode) }
    format.minimumFractionDigits = exponent
    format.maximumFractionDigits = exponent
    (format as? DecimalFormat)?.isParseBigDecimal = true
    return format.format(BigDecimal.valueOf(minor, exponent))
}

@Composable
fun MoneyText(
    minor: Long,
    currencyCode: String,
    exponent: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    colored: Boolean = true,
    crossedOut: Boolean = false,
) {
    val colors = LocalMoneyColors.current
    val color: Color = when {
        !colored -> LocalContentColor.current
        minor < 0 -> colors.expense
        minor > 0 -> colors.income
        else -> LocalContentColor.current
    }
    Text(
        text = formatMoney(minor, currencyCode, exponent),
        modifier = modifier,
        style = style,
        color = color,
        textDecoration = if (crossedOut) TextDecoration.LineThrough else null,
    )
}

/**
 * An amount on a row of transactions: medium weight, to stand out from the balance below it, with digits of one width,
 * so amounts on a list line up digit by digit.
 */
@Composable
fun rowAmountStyle(): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
