package app.helsing85.finance.feature.transactions

import app.helsing85.finance.core.model.TransactionStatus
import app.helsing85.finance.core.designsystem.statusName
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.NavKey
import app.helsing85.finance.core.data.LedgerKey
import app.helsing85.finance.core.designsystem.DateField
import app.helsing85.finance.core.designsystem.MoneyText
import app.helsing85.finance.core.designsystem.rowAmountStyle
import app.helsing85.finance.core.domain.ReconcileAction
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.serialization.Serializable



/** Reconciling one account against a statement. */
@Serializable
data class ReconcileRouteKey(val accountId: Long) : NavKey

/** A line to tick, with what the list shows of it. */
@Immutable
data class ReconcileRow(
    val key: LedgerKey,
    val date: LocalDate,
    val title: String?,
    val amountMinor: Long,
    val status: app.helsing85.finance.core.model.TransactionStatus,
    val ticked: Boolean,
)

@Immutable
data class ReconcileUiState(
    val accountName: String,
    val currencyCode: String,
    val exponent: Int,
    val upTo: LocalDate,
    val rows: List<ReconcileRow>,
    /** The sum of the ticked lines shown. */
    val tickedMinor: Long,
)

class ReconcileActions(
    val onClose: () -> Unit = {},
    val onUpTo: (LocalDate) -> Unit = {},
    val onTick: (LedgerKey) -> Unit = {},
    val onApply: (ReconcileAction) -> Unit = {},
    /** Opens a line's transaction in the editor, to correct a mistake; the marks stay. */
    val onOpen: (txnId: Long) -> Unit = {},
)

@Composable
fun ReconcileRoute(key: ReconcileRouteKey, onClose: () -> Unit, onOpen: (accountId: Long, txnId: Long) -> Unit = { _, _ -> }) {
    val viewModel = hiltViewModel<ReconcileViewModel, ReconcileViewModel.Factory>(key = "reconcile ${key.accountId}") { it.create(key.accountId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) { if (done) onClose() }
    ReconcileScreen(state, ReconcileActions(onClose, viewModel::setUpTo, viewModel::tick, viewModel::apply) { onOpen(key.accountId, it) })
}

private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconcileScreen(state: ReconcileUiState?, actions: ReconcileActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.reconcile_title))
                        state?.let { Text(it.accountName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.editor_close)) }
                },
            )
        },
        bottomBar = {
            if (state != null && state.rows.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(onClick = { actions.onApply(ReconcileAction.SETTLE) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.reconcile_settle))
                        }
                        Button(onClick = { actions.onApply(ReconcileAction.RECONCILE) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.reconcile_reconcile))
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (state == null) return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
        // The date and the total stay in view while the list scrolls, so each mark or correction shows in the total at once.
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField(stringResource(R.string.reconcile_up_to), state.upTo, actions.onUpTo, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.reconcile_ticked), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                MoneyText(state.tickedMinor, state.currencyCode, state.exponent, style = MaterialTheme.typography.titleMedium)
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f)) {
            item {
                Text(
                    stringResource(R.string.reconcile_hint),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.rows.isEmpty()) {
                item { Text(stringResource(R.string.reconcile_nothing), Modifier.padding(16.dp)) }
            }
            items(state.rows, key = { "${it.key.txnId}/${it.key.isIncoming}/${it.key.transferId}" }) { row ->
                // The mark switches the line between unreconciled and cleared (an empty tick, as on the account's list);
                // the rest of the row opens the transaction to correct it.
                Row(
                    Modifier.fillMaxWidth().clickable { actions.onOpen(row.key.txnId) }.padding(end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val markName = statusName(if (row.ticked) TransactionStatus.CLEARED else TransactionStatus.UNRECONCILED)
                    IconButton(
                        onClick = { actions.onTick(row.key) },
                        modifier = Modifier.padding(start = 4.dp).semantics { stateDescription = markName },
                    ) {
                        Icon(
                            if (row.ticked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            contentDescription = stringResource(R.string.reconcile_mark),
                            tint = if (row.ticked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(dateFormat.format(row.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(row.title ?: stringResource(R.string.reconcile_no_payee), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MoneyText(row.amountMinor, state.currencyCode, state.exponent, style = rowAmountStyle())
                }
            }
        }
        }
    }
}
