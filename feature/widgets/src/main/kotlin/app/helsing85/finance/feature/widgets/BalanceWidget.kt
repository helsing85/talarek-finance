package app.helsing85.finance.feature.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.helsing85.finance.core.designsystem.DarkMoney
import app.helsing85.finance.core.designsystem.LightMoney
import app.helsing85.finance.core.designsystem.formatMoney
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Balances of chosen accounts. The app's icon opens Talarek, "+" starts a new transaction in the first account shown,
 * and an account opens its list.
 */
class BalanceWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entry = context.widgetEntry()
        entry.holder().ensureOpen()
        val accounts = entry.repository().overview(LocalDate.now()).map { it.accounts }
        // Read before the first drawing: an empty one sent just ahead of the real one can win on some launchers, and
        // leaves the widget blank.
        val first = accounts.first()
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val setup = WidgetKeys.balance(currentState<Preferences>())
            val rows by remember { accounts }.collectAsState(first)
            GlanceTheme {
                BalanceContent(appWidgetId, balanceLines(rows, setup.accountIds))
            }
        }
    }
}

class BalanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BalanceWidget()
}

@Composable
private fun BalanceContent(appWidgetId: Int, lines: List<BalanceLine>) {
    val context = LocalContext.current
    val text = GlanceTheme.colors.onSurface
    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(16.dp)
            .background(GlanceTheme.colors.widgetBackground).padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
    ) {
        // A slim header, so that three accounts fit at the widget's usual two cells (the user's wish, 2026-11-20).
        Row(GlanceModifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            val openApp = actionStartActivity(WidgetLinks.open(context, appWidgetId, null))
            Image(
                ImageProvider(app.helsing85.finance.core.designsystem.R.drawable.talarek_coins),
                contentDescription = null,
                modifier = GlanceModifier.size(20.dp).clickable(openApp),
            )
            Text(
                context.getString(app.helsing85.finance.core.designsystem.R.string.app_name),
                modifier = GlanceModifier.defaultWeight().padding(start = 6.dp).clickable(openApp),
                style = TextStyle(color = text, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            lines.firstOrNull()?.let { first ->
                Image(
                    ImageProvider(R.drawable.widget_add),
                    contentDescription = context.getString(R.string.widget_new_transaction),
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                    modifier = GlanceModifier.size(24.dp).padding(2.dp)
                        .clickable(actionStartActivity(WidgetLinks.open(context, appWidgetId, WidgetRequest.NewTransaction(first.accountId)))),
                )
            }
        }
        when {
            lines.isEmpty() -> Text(
                context.getString(R.string.widget_choose_accounts),
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 8.dp).clickable(reconfigure(context, appWidgetId)),
                style = TextStyle(color = text, fontSize = 14.sp),
            )
            else -> LazyColumn(GlanceModifier.fillMaxSize()) {
                items(lines, itemId = { it.accountId }) { line ->
                    Row(
                        GlanceModifier.fillMaxWidth().padding(end = 4.dp, top = 3.dp, bottom = 3.dp)
                            .clickable(actionStartActivity(WidgetLinks.open(context, appWidgetId, WidgetRequest.OpenAccount(line.accountId)))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            line.name,
                            modifier = GlanceModifier.defaultWeight(),
                            style = TextStyle(color = text, fontSize = 14.sp),
                            maxLines = 1,
                        )
                        Text(
                            formatMoney(line.balanceMinor, line.currencyCode, line.exponent),
                            modifier = GlanceModifier.padding(start = 8.dp),
                            style = TextStyle(color = moneyColor(line.balanceMinor, text), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** The app's own money colors, light or dark with the home screen. */
private fun moneyColor(minor: Long, otherwise: ColorProvider): ColorProvider = when {
    minor < 0 -> ColorProvider(day = LightMoney.expense, night = DarkMoney.expense)
    minor > 0 -> ColorProvider(day = LightMoney.income, night = DarkMoney.income)
    else -> otherwise
}

/** Opens the widget's settings, for a widget left with nothing to show. */
private fun reconfigure(context: Context, appWidgetId: Int): Action = actionStartActivity(
    Intent(context, BalanceWidgetSetupActivity::class.java)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        .setData(android.net.Uri.parse("talarek-widget://$appWidgetId/setup"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)
