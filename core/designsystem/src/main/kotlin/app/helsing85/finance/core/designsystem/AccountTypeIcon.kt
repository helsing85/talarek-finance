package app.helsing85.finance.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private data class TypeLook(val icon: ImageVector, val color: Color)

/** Keyed by the type codes the formats use. White reads well on each color in both themes. */
private val LOOKS = mapOf(
    "Bank" to TypeLook(Icons.Filled.AccountBalance, Color(0xFF1E88E5)),
    "Cash" to TypeLook(Icons.Filled.Payments, Color(0xFF43A047)),
    "CCard" to TypeLook(Icons.Filled.CreditCard, Color(0xFF7E57C2)),
    "Invst" to TypeLook(Icons.AutoMirrored.Filled.TrendingUp, Color(0xFF00897B)),
    "Retir" to TypeLook(Icons.Filled.Savings, Color(0xFFF57C00)),
    "Loan" to TypeLook(Icons.Filled.RequestQuote, Color(0xFFE53935)),
)

private val UNKNOWN = TypeLook(Icons.Filled.AccountBalanceWallet, Color(0xFF757575))

/**
 * An account type as a white symbol on a colored circle. Decorative: the account's name and type are said in text
 * nearby, so it has no description of its own. A [badge], such as a currency code, sits on the top-left edge in a
 * small outlined tag, at a fixed size so a large system font cannot cover the symbol; screen readers read it.
 */
@Composable
fun AccountTypeIcon(type: String, modifier: Modifier = Modifier, size: Dp = 40.dp, badge: String? = null, bell: Boolean = false) {
    val look = LOOKS[type] ?: UNKNOWN
    Box(modifier.size(size)) {
        Box(Modifier.matchParentSize().background(look.color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(look.icon, contentDescription = null, tint = Color.White, modifier = Modifier.padding(size / 5).size(size * 0.6f))
        }
        if (badge != null) {
            val fontSize = with(LocalDensity.current) { 10.dp.toSp() }
            val shape = RoundedCornerShape(50)
            Text(
                badge,
                style = TextStyle(fontSize = fontSize, lineHeight = fontSize * 1.3f, fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).offset(x = (-8).dp, y = (-5).dp)
                    .background(MaterialTheme.colorScheme.surface, shape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        // A reminder that has started, on the bottom right as on an app's icon, ringed in the background's color so it
        // stands apart from the circle.
        if (bell) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 5.dp).size(22.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(2.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = stringResource(R.string.reminder_due),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
