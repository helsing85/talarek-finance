package app.helsing85.finance

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * Covers every screen while the app is locked; the screens stay underneath, so unlocking returns to where the person
 * was. [onUnlock] asks for the fingerprint or screen lock. Back leaves the app rather than reaching the screens.
 */
@Composable
fun LockScreen(onUnlock: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    // A Surface takes the touches, so nothing underneath can be reached.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.titleLarge)
            Button(onUnlock) { Text(stringResource(R.string.lock_unlock)) }
        }
    }
}

/** Covers the screens while the lock's state is not known yet, at the very first start. */
@Composable
fun BlankScreen() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
}
