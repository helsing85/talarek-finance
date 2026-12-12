package app.helsing85.finance.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Colors for money, which dynamic color schemes do not have. */
@Immutable
data class MoneyColors(val income: Color, val expense: Color)

/** Money colors on a light background; also used by the widgets, which cannot read [LocalMoneyColors]. */
val LightMoney = MoneyColors(income = Color(0xFF1B6E3C), expense = Color(0xFFB3261E))
val DarkMoney = MoneyColors(income = Color(0xFF7BD89A), expense = Color(0xFFF2B8B5))

val LocalMoneyColors = staticCompositionLocalOf { LightMoney }

/** Follows the system light or dark setting, with dynamic color on Android 12 and later. */
@Composable
fun TalarekTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    CompositionLocalProvider(LocalMoneyColors provides if (darkTheme) DarkMoney else LightMoney) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
