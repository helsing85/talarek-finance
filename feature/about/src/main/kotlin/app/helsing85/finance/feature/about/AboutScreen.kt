package app.helsing85.finance.feature.about

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object AboutRouteKey : NavKey

/** A licence, with its published text where it asks to be shown; public domain has none. */
enum class License(val title: Int, val text: Int?) {
    APACHE_2_0(R.string.about_license_title, R.raw.apache_2_0),
    JSCH_BSD(R.string.about_license_bsd, R.raw.jsch),
    CC_BY_3_0(R.string.about_license_cc_by, R.raw.cc_by_3_0),
    PUBLIC_DOMAIN(R.string.about_public_domain, null),
}

/** A library inside the app. Keep this list in step with what the app ships, not with test or build tools. */
data class Library(val name: String, val by: String, val license: License)

val LIBRARIES = listOf(
    Library("AndroidX and Jetpack Compose (Activity, Biometric, Compose, DataStore, Fragment, Glance, Lifecycle, Navigation 3, Room, SQLite, WorkManager)", "The Android Open Source Project", License.APACHE_2_0),
    Library("Material Symbols and icons", "Google", License.APACHE_2_0),
    Library("Dagger and Hilt", "The Dagger Authors", License.APACHE_2_0),
    Library("Kotlin, kotlinx.coroutines and kotlinx.serialization", "JetBrains", License.APACHE_2_0),
    Library("Vico", "Patryk Goworowski and Patrick Michalik", License.APACHE_2_0),
    Library("JSch (mwiede fork), with JZlib and jBCrypt", "Atsuhiko Yamanaka, JCraft, Inc., the fork's contributors, and Damien Miller", License.JSCH_BSD),
    Library("The Android robot, in the app icon", "Google", License.CC_BY_3_0),
    Library("SQLite, inside the bundled SQLite driver", "D. Richard Hipp and the SQLite developers", License.PUBLIC_DOMAIN),
)

/** The app's name and version, the libraries it uses and their licences. */
@Composable
fun AboutRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    val uriHandler = LocalUriHandler.current
    val helpUrl = stringResource(R.string.about_help_url)
    var reading by rememberSaveable { mutableStateOf<License?>(null) }
    val license = reading
    if (license?.text != null) {
        val text = remember(license) { context.resources.openRawResource(license.text).bufferedReader().use { it.readText() } }
        BackHandler { reading = null }
        LicenseScreen(text, stringResource(license.title), onBack = { reading = null })
    } else {
        // No browser: nothing happens rather than a crash.
        AboutScreen(version, onBack, onOpenHelp = { runCatching { uriHandler.openUri(helpUrl) } }, onOpenLicense = { reading = it })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.about_back)) }
        },
    )
}

@Composable
fun AboutScreen(version: String, onBack: () -> Unit, onOpenHelp: () -> Unit, onOpenLicense: (License) -> Unit) {
    Scaffold(topBar = { BackBar(stringResource(R.string.about_title), onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(app.helsing85.finance.core.designsystem.R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.about_summary), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }
                HelpRow(onOpenHelp)
                HorizontalDivider()
                Text(
                    stringResource(R.string.about_libraries),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                )
                Text(
                    stringResource(R.string.about_libraries_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(LIBRARIES) { library ->
                val readable = library.license.text != null
                Column(
                    Modifier.fillMaxWidth()
                        .then(if (readable) Modifier.clickable { onOpenLicense(library.license) } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(library.name, style = MaterialTheme.typography.bodyLarge)
                    Text(library.by, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(library.license.title),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (readable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Opens the help pages on the web, in the app's language. */
@Composable
private fun HelpRow(onOpenHelp: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpenHelp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.about_help), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.about_help_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The published text, hard-wrapped at about 80 columns, as paragraphs that wrap to the screen. Only line breaks and
 * the spaces around them change; every word stays as published.
 */
fun reflow(text: String): List<String> =
    text.split(Regex("""\n\s*\n""")).map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }.filter { it.isNotEmpty() }

@Composable
fun LicenseScreen(text: String, title: String, onBack: () -> Unit) {
    val paragraphs = remember(text) { reflow(text) }
    Scaffold(topBar = { BackBar(title, onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
