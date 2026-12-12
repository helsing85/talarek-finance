package app.helsing85.finance.feature.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.AccountsOverview
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.data.CatalogRepository
import app.helsing85.finance.core.data.CatalogResult
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.designsystem.AccountTypeIcon
import app.helsing85.finance.core.designsystem.RoomForAddButton
import app.helsing85.finance.core.domain.defaultCurrency
import app.helsing85.finance.core.model.CurrencyCode
import app.helsing85.finance.core.platform.CurrencySettings
import app.helsing85.finance.core.platform.DisplaySettings
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One account on the Accounts screen: what it is, its description, whether it is closed (shown dimmed), and its
 * currency when that is not the default one, as a badge on its icon.
 */
@Immutable
data class ManagedAccount(
    val id: Long,
    val name: String,
    val type: String,
    val description: String? = null,
    val closed: Boolean = false,
    val otherCurrency: String? = null,
)

@Immutable
data class ManageAccountsUiState(
    val accounts: List<ManagedAccount> = emptyList(),
    /** Why the last delete was refused, until it is dismissed. */
    val problem: CatalogProblem? = null,
)

/**
 * Every account in its stored order, open and closed together. The default currency is the accounts list's: the chosen
 * one, or the most used.
 */
internal fun managedAccounts(overview: AccountsOverview, chosen: CurrencyCode?): List<ManagedAccount> {
    val default = defaultCurrency(chosen, overview.accounts.map { CurrencyCode(it.currencyCode) })?.value
    return overview.accounts.map {
        ManagedAccount(it.id, it.name, it.type, it.description?.takeIf(String::isNotBlank), it.closed, it.currencyCode.takeIf { code -> code != default })
    }
}

@HiltViewModel
class ManageAccountsViewModel @Inject constructor(
    ledger: LedgerRepository,
    private val catalog: CatalogRepository,
    private val displaySettings: DisplaySettings,
    currencySettings: CurrencySettings,
) : ViewModel() {
    private val problem = MutableStateFlow<CatalogProblem?>(null)

    val state: StateFlow<ManageAccountsUiState> = combine(ledger.overview(LocalDate.now()), currencySettings.chosen, problem) { overview, chosen, problem ->
        ManageAccountsUiState(managedAccounts(overview, chosen), problem)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ManageAccountsUiState())

    /** One place up ([by] -1) or down (+1), past open and closed accounts alike. */
    fun move(account: ManagedAccount, by: Int) = run { catalog.moveAccount(account.id, by) }

    /** Refused while anything uses the account; then [ManageAccountsUiState.problem] says so. */
    fun delete(account: ManagedAccount) = run {
        catalog.deleteAccount(account.id).also { if (it is CatalogResult.Done) displaySettings.forgetAccountFilter(account.id) }
    }

    fun dismissProblem() {
        problem.value = null
    }

    private fun run(action: suspend () -> CatalogResult) {
        viewModelScope.launch {
            val result = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // A failed write changed nothing; the list shows what is stored either way.
            if (result is CatalogResult.Refused) problem.value = result.problem
        }
    }
}

@Composable
fun ManageAccountsRoute(onBack: () -> Unit, onEdit: (Long?) -> Unit, viewModel: ManageAccountsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ManageAccountsScreen(state, onBack, onEdit, viewModel::move, viewModel::delete, viewModel::dismissProblem)
}

/**
 * Every account in one place, like the groups and tabs screens: a tap edits it, arrows set its place on the accounts
 * list, and a bin deletes it after asking. One list in the stored order, as the old app kept it: a closed account
 * keeps its place, dimmed as on the accounts list, so reopening it puts it back where it was.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageAccountsScreen(
    state: ManageAccountsUiState,
    onBack: () -> Unit,
    onEdit: (Long?) -> Unit,
    onMove: (ManagedAccount, Int) -> Unit = { _, _ -> },
    onDelete: (ManagedAccount) -> Unit = {},
    onDismissProblem: () -> Unit = {},
) {
    var deleting by remember { mutableStateOf<ManagedAccount?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.manage_accounts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.catalog_back)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEdit(null) }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.catalog_add))
            }
        },
    ) { padding ->
        if (state.accounts.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { Text(stringResource(R.string.catalog_empty)) }
            return@Scaffold
        }
        // Room below the last row, so that the add button never covers it.
        val layout = LocalLayoutDirection.current
        val listPadding = PaddingValues(
            start = padding.calculateStartPadding(layout),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(layout),
            bottom = padding.calculateBottomPadding() + RoomForAddButton,
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
            accountRows(state.accounts, onEdit, onMove) { deleting = it }
        }
    }
    deleting?.let { account ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.manage_accounts_delete_question, account.name)) },
            confirmButton = {
                TextButton({ onDelete(account); deleting = null }) {
                    Text(stringResource(R.string.catalog_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.catalog_cancel)) } },
        )
    }
    state.problem?.let { problem ->
        AlertDialog(
            onDismissRequest = onDismissProblem,
            text = { Text(problemText(problem)) },
            confirmButton = { TextButton(onDismissProblem) { Text(stringResource(R.string.manage_accounts_ok)) } },
        )
    }
}

private fun LazyListScope.accountRows(
    accounts: List<ManagedAccount>,
    onEdit: (Long?) -> Unit,
    onMove: (ManagedAccount, Int) -> Unit,
    onDelete: (ManagedAccount) -> Unit,
) {
    itemsIndexed(accounts, key = { _, account -> account.id }) { index, account ->
        // A closed account is dimmed as on the accounts list; its description shows as there.
        val dim = MaterialTheme.colorScheme.onSurfaceVariant
        ListItem(
            // The main list's size; the badge names a currency other than the default, which the main list shows in the balance.
            leadingContent = {
                AccountTypeIcon(account.type, Modifier.alpha(if (account.closed) 0.5f else 1f), size = 36.dp, badge = account.otherCurrency)
            },
            headlineContent = {
                Text(account.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (account.closed) dim else Color.Unspecified)
            },
            supportingContent = account.description?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            trailingContent = {
                Row {
                    IconButton(onClick = { onMove(account, -1) }, enabled = index > 0) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.catalog_up))
                    }
                    IconButton(onClick = { onMove(account, 1) }, enabled = index < accounts.size - 1) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.catalog_down))
                    }
                    IconButton(onClick = { onDelete(account) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.catalog_delete), tint = MaterialTheme.colorScheme.error)
                    }
                }
            },
            modifier = Modifier.clickable { onEdit(account.id) },
        )
        HorizontalDivider()
    }
}
