package app.helsing85.finance.feature.accounts

import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.helsing85.finance.core.designsystem.NumberTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.data.ACCOUNT_TYPES
import app.helsing85.finance.core.data.CatalogProblem
import app.helsing85.finance.core.data.knownCurrencies
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.designsystem.ChoiceSheet
import app.helsing85.finance.core.designsystem.CurrencyDialog
import app.helsing85.finance.core.designsystem.PickerField
import app.helsing85.finance.core.domain.AmountInput
import app.helsing85.finance.core.domain.parseAmount
import app.helsing85.finance.core.model.Currency



@Immutable
data class AccountDraft(
    val id: Long? = null,
    val name: String = "",
    val type: String = ACCOUNT_TYPES.first(),
    val currencyCode: String = "",
    val description: String = "",
    val closed: Boolean = false,
    val positionText: String = "0",
    val groupIds: Set<Long> = emptySet(),
    val openingText: String = "",
)

sealed interface AccountEditorState {
    data object Loading : AccountEditorState

    @Immutable
    data class Ready(
        val draft: AccountDraft,
        val baseline: AccountDraft,
        val groups: List<GroupRow>,
        val currencyLocked: Boolean,
        val problem: CatalogProblem? = null,
        val positionBad: Boolean = false,
        val openingBad: Boolean = false,
        val saveFailed: Boolean = false,
        /** The currencies accounts use, offered first. */
        val usedCurrencies: List<String> = emptyList(),
    ) : AccountEditorState {
        val hasChanges get() = draft != baseline
    }
}

/** A typed opening amount may be negative, as on a credit card. Null means it cannot be read. */
internal fun parseOpening(text: String, currency: Currency): Long? {
    val trimmed = text.trim()
    val negative = trimmed.startsWith("-") || trimmed.startsWith("−")
    return when (val parsed = parseAmount(if (negative) trimmed.drop(1) else trimmed, currency)) {
        AmountInput.Empty -> if (negative) null else 0L
        is AmountInput.Valid -> if (negative) -parsed.minor else parsed.minor
        else -> null
    }
}

enum class AccountEditorResult { CLOSED, DELETED }

@Composable
fun AccountEditorRoute(key: AccountEditorRouteKey, onClose: () -> Unit, onDeleted: () -> Unit) {
    val viewModel = hiltViewModel<AccountEditorViewModel, AccountEditorViewModel.Factory>(key = key.toString()) { it.create(key) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val finished by viewModel.finished.collectAsStateWithLifecycle()
    LaunchedEffect(finished) {
        when (finished) {
            AccountEditorResult.CLOSED -> onClose()
            AccountEditorResult.DELETED -> onDeleted()
            null -> Unit
        }
    }
    AccountEditorScreen(state, viewModel::change, viewModel::save, viewModel::delete, onClose)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorScreen(
    state: AccountEditorState,
    onChange: ((AccountDraft) -> AccountDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val ready = state as? AccountEditorState.Ready
    var askToDiscard by rememberSaveable { mutableStateOf(false) }
    var askToDelete by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = ready?.hasChanges == true) { askToDiscard = true }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (ready?.draft?.id == null) R.string.account_new else R.string.account_edit)) },
                navigationIcon = {
                    IconButton(onClick = { if (ready?.hasChanges == true) askToDiscard = true else onClose() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.catalog_close))
                    }
                },
                actions = {
                    if (ready != null) TextButton(onClick = onSave) { Text(stringResource(R.string.catalog_save)) }
                    if (ready?.draft?.id != null) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.accounts_more))
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.catalog_delete), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuOpen = false
                                        askToDelete = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (ready == null) {
            Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                val message = when {
                    ready.saveFailed -> stringResource(R.string.catalog_save_failed)
                    ready.problem != null && ready.problem !in NAME_PROBLEMS -> problemText(ready.problem)
                    else -> null
                }
                if (message != null) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                AccountForm(ready, onChange, Modifier.weight(1f))
            }
        }
    }
    if (askToDiscard) {
        AlertDialog(
            onDismissRequest = { askToDiscard = false },
            text = { Text(stringResource(R.string.catalog_discard_question)) },
            confirmButton = {
                TextButton(onClick = {
                    askToDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.catalog_discard)) }
            },
            dismissButton = { TextButton(onClick = { askToDiscard = false }) { Text(stringResource(R.string.catalog_keep_editing)) } },
        )
    }
    if (askToDelete) {
        AlertDialog(
            onDismissRequest = { askToDelete = false },
            text = { Text(stringResource(R.string.account_delete_question)) },
            confirmButton = {
                TextButton(onClick = {
                    askToDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.catalog_delete)) }
            },
            dismissButton = { TextButton(onClick = { askToDelete = false }) { Text(stringResource(R.string.catalog_cancel)) } },
        )
    }
}

private val NAME_PROBLEMS = setOf(CatalogProblem.NAME_BLANK, CatalogProblem.NAME_TAKEN, CatalogProblem.NAME_HAS_COLON)

@Composable
private fun AccountForm(state: AccountEditorState.Ready, onChange: ((AccountDraft) -> AccountDraft) -> Unit, modifier: Modifier) {
    val draft = state.draft
    var pickType by rememberSaveable { mutableStateOf(false) }
    var pickCurrency by rememberSaveable { mutableStateOf(false) }
    val currencies = remember { knownCurrencies() }
    val nameProblem = state.problem?.takeIf { it in NAME_PROBLEMS }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { name -> onChange { it.copy(name = name) } },
            label = { Text(stringResource(R.string.catalog_name)) },
            singleLine = true,
            isError = nameProblem != null,
            supportingText = nameProblem?.let { { Text(problemText(it)) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        PickerField(stringResource(R.string.account_type), typeName(draft.type)) { pickType = true }
        PickerField(
            stringResource(R.string.account_currency),
            draft.currencyCode,
            error = if (state.currencyLocked) stringResource(R.string.account_currency_locked) else null,
        ) { if (!state.currencyLocked) pickCurrency = true }
        OutlinedTextField(
            value = draft.description,
            onValueChange = { text -> onChange { it.copy(description = text) } },
            label = { Text(stringResource(R.string.account_description)) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (draft.id == null) {
            NumberTextField(
                value = draft.openingText,
                onValueChange = { text -> onChange { it.copy(openingText = text) } },
                label = { Text(stringResource(R.string.account_opening)) },
                suffix = { Text(draft.currencyCode) },
                // The default keyboard, since an opening amount may be negative and a number keyboard may lack the minus.
                keyboardOptions = KeyboardOptions.Default,
                isError = state.openingBad,
                supportingText = { Text(stringResource(if (state.openingBad) R.string.account_opening_bad else R.string.account_opening_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // The place on the accounts list is set with the arrows on Settings → Accounts; a new account goes last.
        Row(
            Modifier.fillMaxWidth()
                .toggleable(draft.closed, role = Role.Switch) { closed -> onChange { it.copy(closed = closed) } }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.account_closed), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.account_closed_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = draft.closed, onCheckedChange = null)
        }
        if (state.groups.isNotEmpty()) {
            Text(stringResource(R.string.account_groups), style = MaterialTheme.typography.titleSmall)
            state.groups.forEach { group ->
                CheckRow(group.name, group.id in draft.groupIds) { checked ->
                    onChange { it.copy(groupIds = if (checked) it.groupIds + group.id else it.groupIds - group.id) }
                }
            }
        }
    }
    if (pickType) {
        ChoiceSheet(stringResource(R.string.account_type), ACCOUNT_TYPES, draft.type, { typeName(it) }, { type ->
            onChange { it.copy(type = type) }
        }, onDismiss = { pickType = false })
    }
    if (pickCurrency) {
        CurrencyDialog(
            stringResource(R.string.account_currency),
            currencies.map { it.code.value },
            state.usedCurrencies,
            draft.currencyCode,
            onPick = { code ->
                pickCurrency = false
                onChange { it.copy(currencyCode = code) }
            },
            onDismiss = { pickCurrency = false },
        )
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        Text(label)
    }
}

@Composable
private fun typeName(type: String): String = stringResource(
    when (type.lowercase()) {
        "cash" -> R.string.account_type_cash
        "ccard" -> R.string.account_type_card
        "invst" -> R.string.account_type_investment
        "retir" -> R.string.account_type_retirement
        "loan" -> R.string.account_type_loan
        else -> R.string.account_type_bank
    },
)

@Composable
internal fun problemText(problem: CatalogProblem): String = stringResource(
    when (problem) {
        CatalogProblem.NAME_BLANK -> R.string.catalog_problem_blank
        CatalogProblem.NAME_TAKEN -> R.string.catalog_problem_taken
        CatalogProblem.NAME_HAS_COLON -> R.string.catalog_problem_colon
        CatalogProblem.IN_USE -> R.string.catalog_problem_in_use
        CatalogProblem.HAS_CHILDREN -> R.string.catalog_problem_children
        CatalogProblem.CURRENCY_LOCKED -> R.string.account_currency_locked
        CatalogProblem.BAD_PARENT -> R.string.catalog_problem_parent
        CatalogProblem.SAME_CURRENCY -> R.string.rates_problem_same
        CatalogProblem.RATE_EXISTS -> R.string.rates_problem_exists
    },
)

internal val previewAccountEditor = AccountDraft(name = "Checking", currencyCode = "PLN", positionText = "3", groupIds = setOf(1)).let { draft ->
    AccountEditorState.Ready(draft, draft, listOf(GroupRow(1, 0, "Everyday"), GroupRow(2, 1, "Savings")), currencyLocked = false)
}
