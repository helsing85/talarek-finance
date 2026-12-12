package app.helsing85.finance.feature.widgets

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.helsing85.finance.core.designsystem.ColorChoice
import app.helsing85.finance.core.designsystem.accountHint
import app.helsing85.finance.core.designsystem.AccountSection
import app.helsing85.finance.core.designsystem.accountSections
import app.helsing85.finance.core.designsystem.label
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.model.PickAccount
import androidx.compose.foundation.lazy.LazyListScope

/** The accounts to choose from, listed as every account picker lists them. */
@Immutable
data class BalanceSetupState(val accounts: AccountPicking, val chosen: Set<Long>, val isNew: Boolean)

@Immutable
data class QuickAddSetupState(
    val accounts: AccountPicking,
    val accountId: Long?,
    val color: Int,
    val showName: Boolean,
    val isNew: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupScaffold(
    title: String,
    isNew: Boolean,
    canSave: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.widget_cancel)) }
                },
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Button(onClick = onSave, enabled = canSave, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (isNew) R.string.widget_add else R.string.widget_save))
                }
            }
        },
    ) { padding -> content(Modifier.padding(padding)) }
}

@Composable
fun BalanceSetupScreen(state: BalanceSetupState, onToggle: (Long) -> Unit, onSave: () -> Unit, onCancel: () -> Unit) {
    val sections = accountSections(state.accounts)
    SetupScaffold(stringResource(R.string.widget_balance_title), state.isNew, state.chosen.isNotEmpty(), onSave, onCancel) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item {
                Text(
                    stringResource(R.string.widget_balance_choose),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            accountItems(sections) { account ->
                val checked = account.id in state.chosen
                AccountRow(account, { Checkbox(checked = checked, onCheckedChange = null) }, Modifier.toggleable(checked, role = Role.Checkbox) { onToggle(account.id) })
            }
        }
    }
}

@Composable
fun QuickAddSetupScreen(
    state: QuickAddSetupState,
    onAccount: (Long) -> Unit,
    onColor: (Int) -> Unit,
    onShowName: (Boolean) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val sections = accountSections(state.accounts)
    SetupScaffold(stringResource(R.string.widget_quick_add_title), state.isNew, state.accountId != null, onSave, onCancel) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WidgetFace(state.color)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.widget_color), style = MaterialTheme.typography.titleSmall)
                        ColorChoice(WIDGET_PALETTE, state.color, onColor, Modifier.padding(top = 8.dp))
                    }
                }
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.widget_show_name)) },
                    trailingContent = { Switch(checked = state.showName, onCheckedChange = null) },
                    modifier = Modifier.toggleable(state.showName, role = Role.Switch) { onShowName(it) },
                )
                HorizontalDivider()
                Text(
                    stringResource(R.string.widget_account),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            accountItems(sections) { account ->
                val selected = account.id == state.accountId
                AccountRow(account, { RadioButton(selected = selected, onClick = null) }, Modifier.selectable(selected, role = Role.RadioButton) { onAccount(account.id) })
            }
        }
    }
}

/** The widget as it will look on the home screen, drawn as given rather than adjusted to the theme. */
@Composable
private fun WidgetFace(argb: Int) {
    Box(Modifier.size(64.dp)) {
        Box(Modifier.size(58.dp).background(Color(argb), RoundedCornerShape(16.dp))) {
            Image(painterResource(app.helsing85.finance.core.designsystem.R.drawable.talarek_coins), contentDescription = null, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.align(Alignment.BottomEnd).size(28.dp).background(BADGE, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/** The accounts as every account picker lists them: under their groups' headings when Settings asks for it. */
private fun LazyListScope.accountItems(sections: List<AccountSection>, row: @Composable (PickAccount) -> Unit) {
    sections.forEachIndexed { index, section ->
        section.title?.let { title ->
            item(key = "heading$index") {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
        }
        items(section.accounts, key = { it.id }) { row(it) }
    }
}

@Composable
private fun AccountRow(account: PickAccount, control: @Composable () -> Unit, modifier: Modifier) {
    ListItem(
        headlineContent = { Text(account.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = accountHint(account)?.let { { Text(it) } },
        leadingContent = control,
        modifier = modifier,
    )
}
