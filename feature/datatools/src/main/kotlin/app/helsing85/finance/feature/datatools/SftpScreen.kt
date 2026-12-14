package app.helsing85.finance.feature.datatools

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.Upload
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import app.helsing85.finance.core.designsystem.labelInGapAbove
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.helsing85.finance.core.platform.Reminders
import app.helsing85.finance.core.platform.SftpMethod
import app.helsing85.finance.core.platform.UploadKind
import app.helsing85.finance.core.sftp.SftpFailure

class SftpActions(
    val onBack: () -> Unit = {},
    val onEdit: ((SftpForm) -> SftpForm) -> Unit = {},
    val onMethod: (SftpMethod) -> Unit = {},
    val onNewKey: () -> Unit = {},
    val onCopyKey: (String) -> Unit = {},
    val onShareKey: (String) -> Unit = {},
    val onTest: () -> Unit = {},
    val onTrust: (TrustQuestion) -> Unit = {},
    val onDismissTrust: () -> Unit = {},
    val onForgetTrust: () -> Unit = {},
    val onForgetPassword: () -> Unit = {},
    val onForgetKey: () -> Unit = {},
    val onSend: (UploadKind, Boolean) -> Unit = { _, _ -> },
    val onSendLast: (UploadKind) -> Unit = {},
)

@Composable
fun SftpRoute(onBack: () -> Unit, viewModel: SftpViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Uploads report through notifications, so turning one on asks for them where Android needs that.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val copied = stringResource(R.string.sftp_key_copied)
    state?.let {
        SftpScreen(
            it,
            SftpActions(
                onBack = onBack,
                onEdit = viewModel::edit,
                onMethod = viewModel::setMethod,
                onNewKey = viewModel::newKey,
                onCopyKey = { key ->
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SSH key", key))
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                },
                onShareKey = { key -> shareKey(context, key) },
                onTest = viewModel::test,
                onTrust = { question -> viewModel.trust(question.key) },
                onDismissTrust = viewModel::dismissTrust,
                onForgetTrust = viewModel::forgetTrust,
                onForgetPassword = viewModel::forgetPassword,
                onForgetKey = viewModel::forgetKey,
                onSend = { kind, on ->
                    viewModel.setSend(kind, on)
                    if (on && !Reminders.canNotify(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onSendLast = viewModel::sendLast,
            ),
        )
    }
}

private fun shareKey(context: Context, key: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, key)
    context.startActivity(Intent.createChooser(send, null))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpScreen(state: SftpUiState, actions: SftpActions) {
    var forgetting by remember { mutableStateOf<Forgetting?>(null) }
    val preferences = state.preferences
    val form = state.form
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sftp_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.tools_back)) }
                },
            )
        },
    ) { padding ->
        // Above the keyboard, so that the field typed in scrolls into view.
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.sftp_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    form.host,
                    { value -> actions.onEdit { it.copy(host = value) } },
                    label = { Text(stringResource(R.string.sftp_host)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        form.port,
                        { value -> actions.onEdit { it.copy(port = value.filter(Char::isDigit).take(5)) } },
                        label = { Text(stringResource(R.string.sftp_port)) },
                        singleLine = true,
                        isError = form.port.toIntOrNull()?.let { it !in 1..65535 } ?: true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(96.dp),
                    )
                    OutlinedTextField(
                        form.user,
                        { value -> actions.onEdit { it.copy(user = value) } },
                        label = { Text(stringResource(R.string.sftp_user)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    form.folder,
                    { value -> actions.onEdit { it.copy(folder = value) } },
                    label = { Text(stringResource(R.string.sftp_folder)) },
                    supportingText = { Text(stringResource(R.string.sftp_folder_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section(stringResource(R.string.sftp_sign_in))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SftpMethod.entries.forEachIndexed { index, method ->
                    SegmentedButton(
                        selected = preferences.method == method,
                        onClick = { actions.onMethod(method) },
                        shape = SegmentedButtonDefaults.itemShape(index, SftpMethod.entries.size),
                    ) { Text(stringResource(if (method == SftpMethod.PASSWORD) R.string.sftp_password else R.string.sftp_key)) }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (preferences.method) {
                    SftpMethod.PASSWORD -> PasswordLine(
                        saved = preferences.hasPassword,
                        typed = form.password,
                        onType = { value -> actions.onEdit { it.copy(password = value) } },
                        onForget = { forgetting = Forgetting.PASSWORD },
                    )
                    SftpMethod.KEY -> {
                        val key = preferences.publicKey
                        if (key == null) {
                            Text(stringResource(R.string.sftp_key_none), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = actions.onNewKey) {
                                Icon(Icons.Filled.Key, contentDescription = null)
                                Text(stringResource(R.string.sftp_key_create), Modifier.padding(start = 8.dp))
                            }
                        } else {
                            Text(stringResource(R.string.sftp_key_hint), style = MaterialTheme.typography.bodyMedium)
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                                SelectionContainer {
                                    Text(key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                                }
                            }
                            // A new key is Forget, then Create key. Forget wraps to a line of its own if the row is ever full.
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { actions.onCopyKey(key) }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null)
                                    Text(stringResource(R.string.sftp_key_copy), Modifier.padding(start = 8.dp))
                                }
                                OutlinedButton(onClick = { actions.onShareKey(key) }) {
                                    Icon(Icons.Filled.Share, contentDescription = null)
                                    Text(stringResource(R.string.sftp_key_share), Modifier.padding(start = 8.dp))
                                }
                                // At the right end, in one column with the other lines' Forget.
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { forgetting = Forgetting.KEY }) { Text(stringResource(R.string.sftp_forget)) }
                            }
                        }
                    }
                }
                preferences.trusted?.let {
                    StatusLine(
                        Icons.Filled.VerifiedUser,
                        stringResource(R.string.sftp_trusted),
                        it.fingerprint,
                        stringResource(R.string.sftp_forget),
                        monospace = true,
                    ) { forgetting = Forgetting.TRUST }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = actions.onTest, enabled = state.message != SftpMessage.Testing) { Text(stringResource(R.string.sftp_test)) }
                    state.message?.let { Text(messageText(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)) }
                }
            }

            Section(stringResource(R.string.sftp_send_automatically))
            UploadKind.entries.forEach { kind ->
                val on = kind in preferences.send
                ListItem(
                    headlineContent = { Text(kindName(kind)) },
                    leadingContent = { Checkbox(checked = on, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.toggleable(on, role = Role.Checkbox) { actions.onSend(kind, it) },
                )
            }

            Section(stringResource(R.string.sftp_send_now))
            listOf(
                UploadKind.MANUAL_BACKUP to R.string.sftp_send_last_backup,
                UploadKind.EXPORT to R.string.sftp_send_last_export,
                UploadKind.REPORT_EXPORT to R.string.sftp_send_last_report,
            ).let { commands ->
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.sftp_send_now_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    commands.forEach { (kind, label) ->
                        OutlinedButton(onClick = { actions.onSendLast(kind) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(label))
                        }
                    }
                }
            }
        }
    }

    state.trust?.let { question ->
        AlertDialog(
            onDismissRequest = actions.onDismissTrust,
            title = { Text(stringResource(if (question.previous == null) R.string.sftp_trust_title else R.string.sftp_changed_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (question.previous == null) R.string.sftp_trust_text else R.string.sftp_changed_text))
                    Text(question.key.type, style = MaterialTheme.typography.bodySmall)
                    Text(question.key.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { actions.onTrust(question) }) { Text(stringResource(R.string.sftp_trust)) } },
            dismissButton = { TextButton(onClick = actions.onDismissTrust) { Text(stringResource(R.string.sftp_cancel)) } },
        )
    }
    forgetting?.let { what ->
        val (title, text, forget) = when (what) {
            Forgetting.TRUST -> Triple(R.string.sftp_forget_title, R.string.sftp_forget_text, actions.onForgetTrust)
            Forgetting.PASSWORD -> Triple(R.string.sftp_forget_password_title, R.string.sftp_forget_password_text, actions.onForgetPassword)
            Forgetting.KEY -> Triple(R.string.sftp_forget_key_title, R.string.sftp_forget_key_text, actions.onForgetKey)
        }
        ForgetDialog(title, text, onForget = { forgetting = null; forget() }, onCancel = { forgetting = null })
    }
}

/**
 * The password as one line of the same height whatever its state, so nothing below it moves: the lock, then either the
 * saved password with Change and Forget, or the field, with Done once something is typed (typing saves at once, so Done
 * only closes it) or Cancel after Change, in a slot of one width. The field stays open while it holds text, or the first letter would close it.
 * Its label hangs into the gap above, so the field takes the same height as the saved line.
 */
@Composable
private fun PasswordLine(saved: Boolean, typed: String, onType: (String) -> Unit, onForget: () -> Unit) {
    var changing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (saved && !changing && typed.isEmpty()) {
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.sftp_password), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.sftp_password_saved), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = { changing = true }) { Text(stringResource(R.string.sftp_change)) }
            TextButton(onClick = onForget) { Text(stringResource(R.string.sftp_forget)) }
        } else {
            // Hidden each time the field opens; not kept when the screen turns.
            var shown by remember { mutableStateOf(false) }
            OutlinedTextField(
                typed,
                onType,
                label = { Text(stringResource(R.string.sftp_password)) },
                singleLine = true,
                visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { ShowPasswordButton(shown) { shown = !shown } },
                modifier = Modifier.weight(1f).padding(start = 16.dp).labelInGapAbove(),
            )
            // The button keeps one width, the longer of Cancel and Done, and its place even when hidden (nothing saved
            // yet), so the field never changes width.
            val cancel = typed.isEmpty()
            TextButton(
                onClick = {
                    changing = false
                    onType("")
                },
                enabled = saved,
                modifier = Modifier.padding(start = 8.dp).alpha(if (saved) 1f else 0f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.sftp_cancel),
                        Modifier.alpha(if (cancel) 1f else 0f).then(if (cancel) Modifier else Modifier.clearAndSetSemantics {}),
                    )
                    Text(
                        stringResource(R.string.sftp_done),
                        Modifier.alpha(if (cancel) 0f else 1f).then(if (cancel) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                }
            }
        }
    }
}

/** What a Forget asks about first: the trusted server key, the saved password or this phone's key. */
private enum class Forgetting { TRUST, PASSWORD, KEY }

@Composable
internal fun ForgetDialog(title: Int, text: Int, onForget: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text)) },
        confirmButton = { TextButton(onClick = onForget) { Text(stringResource(R.string.sftp_forget)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.sftp_cancel)) } },
    )
}

/** What is saved, as a line: an [icon], its [title] and [value], and one [action] at the end. */
@Composable
private fun StatusLine(
    icon: ImageVector,
    title: String,
    value: String,
    action: String,
    monospace: Boolean = false,
    onAction: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                value,
                style = if (monospace) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                fontFamily = if (monospace) FontFamily.Monospace else null,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun kindName(kind: UploadKind): String = stringResource(
    when (kind) {
        UploadKind.MANUAL_BACKUP -> R.string.sftp_kind_manual
        UploadKind.AUTOMATIC_BACKUP -> R.string.sftp_kind_automatic
        UploadKind.EXPORT -> R.string.sftp_kind_exports
        UploadKind.REPORT_EXPORT -> R.string.sftp_kind_reports
    },
)

@Composable
private fun messageText(message: SftpMessage): String = when (message) {
    SftpMessage.Testing -> stringResource(R.string.sftp_testing)
    SftpMessage.Works -> stringResource(R.string.sftp_works)
    SftpMessage.Incomplete -> stringResource(R.string.sftp_incomplete)
    SftpMessage.SecretLost -> stringResource(R.string.sftp_secret_lost)
    SftpMessage.NothingToSend -> stringResource(R.string.sftp_nothing)
    is SftpMessage.Queued -> stringResource(R.string.sftp_queued, message.name)
    is SftpMessage.Failed -> stringResource(
        when (message.reason) {
            SftpFailure.CONNECT -> R.string.sftp_failed_connect
            SftpFailure.LOGIN -> R.string.sftp_failed_login
            SftpFailure.FOLDER -> R.string.sftp_failed_folder
            SftpFailure.WRITE -> R.string.sftp_failed_write
        },
    )
}
