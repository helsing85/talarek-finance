package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.model.TransactionStatus

/**
 * A transaction's status beside its amount: an outlined tick when cleared, a filled one when reconciled, nothing when
 * unreconciled. A void amount is struck through by [MoneyText] instead.
 */
@Composable
fun StatusMark(status: TransactionStatus, modifier: Modifier = Modifier) {
    when (status) {
        TransactionStatus.CLEARED -> Icon(
            Icons.Outlined.CheckCircle,
            contentDescription = stringResource(R.string.status_cleared),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.size(16.dp),
        )
        TransactionStatus.RECONCILED -> Icon(
            Icons.Filled.CheckCircle,
            contentDescription = stringResource(R.string.status_reconciled),
            tint = MaterialTheme.colorScheme.primary,
            modifier = modifier.size(16.dp),
        )
        TransactionStatus.UNRECONCILED, TransactionStatus.VOID -> Unit
    }
}

/**
 * Each status's own icon, wherever a status is chosen (the editor's switch, search's filters): an empty circle for
 * unreconciled, the lists' outlined and filled ticks, and a crossed circle for void.
 */
fun statusIcon(status: TransactionStatus): ImageVector = when (status) {
    TransactionStatus.UNRECONCILED -> Icons.Outlined.RadioButtonUnchecked
    TransactionStatus.CLEARED -> Icons.Outlined.CheckCircle
    TransactionStatus.RECONCILED -> Icons.Filled.CheckCircle
    TransactionStatus.VOID -> Icons.Outlined.Block
}

/** A status in words, the same on every screen. */
@Composable
fun statusName(status: TransactionStatus): String = stringResource(
    when (status) {
        TransactionStatus.UNRECONCILED -> R.string.status_unreconciled
        TransactionStatus.CLEARED -> R.string.status_cleared
        TransactionStatus.RECONCILED -> R.string.status_reconciled
        TransactionStatus.VOID -> R.string.status_void
    },
)

/**
 * The amount column of a transaction's row: the [StatusMark] at the right of the date's line, so the marks stand in one
 * column whatever the amounts' widths, and the amount below it, beside the payee, struck through when void.
 */
@Composable
fun AmountWithStatus(
    minor: Long,
    currencyCode: String,
    exponent: Int,
    status: TransactionStatus,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.End) {
        Box(contentAlignment = Alignment.CenterEnd) {
            // An empty date line keeps the height when there is no mark.
            DotText("", null)
            StatusMark(status)
        }
        MoneyText(minor, currencyCode, exponent, style = rowAmountStyle(), crossedOut = status == TransactionStatus.VOID)
    }
}

/**
 * The balance after a row, under its [AmountWithStatus]: small and grey. Only the amount shows; a screen reader still
 * says what it is.
 */
@Composable
fun RowBalance(balanceMinor: Long, currencyCode: String, exponent: Int, modifier: Modifier = Modifier) {
    val balance = formatMoney(balanceMinor, currencyCode, exponent)
    val spoken = stringResource(R.string.row_balance_after, balance)
    Text(
        balance,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { contentDescription = spoken },
    )
}
