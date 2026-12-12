package app.helsing85.finance.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.database.GroupRow
import app.helsing85.finance.core.platform.MainScreen
import kotlinx.coroutines.flow.first



@Immutable
data class MainScreensUiState(val screens: List<MainScreen> = emptyList(), val groups: List<GroupRow> = emptyList())

@Composable
fun MainScreensRoute(onBack: () -> Unit, viewModel: MainScreensViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MainScreensScreen(state, onBack, viewModel::save, viewModel::delete, viewModel::move)
}

/**
 * The tabs of the accounts list, each with a name and the groups it shows. With fewer than two there are no tabs. The
 * first tab also shows accounts and groups that no tab names, so no account can disappear.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreensScreen(
    state: MainScreensUiState,
    onBack: () -> Unit,
    onSave: (Int?, MainScreen) -> Unit = { _, _ -> },
    onDelete: (Int) -> Unit = {},
    onMove: (Int, Int) -> Unit = { _, _ -> },
) {
    var editing by remember { mutableStateOf<Pair<Int?, MainScreen>?>(null) }
    var deleting by remember { mutableStateOf<Int?>(null) }
    val groupNames = state.groups.associate { it.id to it.name }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.main_screens_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = null to MainScreen("") }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.main_screens_add))
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Text(
                    stringResource(if (state.groups.isEmpty()) R.string.main_screens_no_groups else R.string.main_screens_hint),
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(state.screens) { index, screen ->
                val names = screen.groupIds.mapNotNull(groupNames::get)
                ListItem(
                    headlineContent = { Text(screen.name) },
                    supportingContent = {
                        Text(
                            buildList {
                                if (names.isNotEmpty()) add(names.joinToString(", "))
                                if (index == 0) add(stringResource(R.string.main_screens_first_also))
                            }.joinToString(" · ").ifEmpty { stringResource(R.string.main_screens_no_group_chosen) },
                        )
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { onMove(index, -1) }, enabled = index > 0) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.main_screens_up))
                            }
                            IconButton(onClick = { onMove(index, 1) }, enabled = index < state.screens.size - 1) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.main_screens_down))
                            }
                            IconButton(onClick = { deleting = index }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.main_screens_delete), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    },
                    modifier = Modifier.clickable { editing = index to screen },
                )
            }
        }
    }
    editing?.let { (index, screen) ->
        ScreenDialog(screen, state.groups, onDismiss = { editing = null }) { onSave(index, it); editing = null }
    }
    deleting?.let { index ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.main_screens_delete_question, state.screens[index].name)) },
            confirmButton = {
                TextButton({ onDelete(index); deleting = null }) { Text(stringResource(R.string.main_screens_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.main_screens_cancel)) } },
        )
    }
}

@Composable
private fun ScreenDialog(screen: MainScreen, groups: List<GroupRow>, onDismiss: () -> Unit, onSave: (MainScreen) -> Unit) {
    var name by remember { mutableStateOf(screen.name) }
    var chosen by remember { mutableStateOf(screen.groupIds.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (screen.name.isEmpty()) R.string.main_screens_add else R.string.main_screens_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.main_screens_name)) }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(groups) { _, group ->
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = if (group.id in chosen) chosen - group.id else chosen + group.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(group.id in chosen, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                            Text(group.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            // Kept in the order of the groups, as the list shows them.
            TextButton({ onSave(MainScreen(name.trim(), groups.map { it.id }.filter { it in chosen })) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.main_screens_save))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.main_screens_cancel)) } },
    )
}
