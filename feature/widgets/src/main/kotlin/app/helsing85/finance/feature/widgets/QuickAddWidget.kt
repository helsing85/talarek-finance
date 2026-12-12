package app.helsing85.finance.feature.widgets

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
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
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * A round button that starts a new transaction in one account. Touching it again while that transaction is still
 * open returns to it. When the account is gone, it turns grey with "?" and opens the account list.
 */
class QuickAddWidget : GlanceAppWidget() {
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
            val setup = WidgetKeys.quickAdd(currentState<Preferences>())
            val rows by remember { accounts }.collectAsState(first)
            GlanceTheme {
                QuickAddContent(appWidgetId, quickAddFace(rows, setup.accountId, setup.color), setup.showName)
            }
        }
    }
}

class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickAddWidget()
}

@Composable
private fun QuickAddContent(appWidgetId: Int, face: QuickAddFace, showName: Boolean) {
    val context = LocalContext.current
    val account = face as? QuickAddFace.Account
    val color = Color(account?.color ?: MISSING_ACCOUNT_COLOR)
    val tap = actionStartActivity(WidgetLinks.open(context, appWidgetId, account?.let { WidgetRequest.NewTransaction(it.accountId) }))
    Column(
        GlanceModifier.fillMaxSize().clickable(tap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Talarek's picture on a tile of the account's color, with Talarek's own badge: "+" for a new transaction,
        // "?" for a deleted account, whose tile turns grey.
        Box(GlanceModifier.size(48.dp)) {
            Box(GlanceModifier.size(44.dp), contentAlignment = Alignment.Center) {
                Image(
                    ImageProvider(R.drawable.widget_tile),
                    contentDescription = account?.let { context.getString(R.string.widget_new_transaction_in, it.name) }
                        ?: context.getString(R.string.widget_account_missing),
                    colorFilter = ColorFilter.tint(ColorProvider(color)),
                    modifier = GlanceModifier.fillMaxSize(),
                )
                Image(
                    ImageProvider(app.helsing85.finance.core.designsystem.R.drawable.talarek_coins),
                    contentDescription = null,
                    modifier = GlanceModifier.fillMaxSize(),
                )
            }
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                Box(GlanceModifier.size(22.dp), contentAlignment = Alignment.Center) {
                    Image(
                        ImageProvider(R.drawable.widget_circle),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(ColorProvider(BADGE)),
                        modifier = GlanceModifier.fillMaxSize(),
                    )
                    if (account != null) {
                        Image(
                            ImageProvider(R.drawable.widget_add),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(ColorProvider(Color.White)),
                            modifier = GlanceModifier.size(16.dp),
                        )
                    } else {
                        Text("?", style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
        if (showName) {
            Text(
                account?.name ?: "?",
                modifier = GlanceModifier.padding(top = 2.dp).cornerRadius(8.dp)
                    .background(GlanceTheme.colors.widgetBackground).padding(horizontal = 6.dp, vertical = 1.dp),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, textAlign = TextAlign.Center),
                maxLines = 1,
            )
        }
    }
}

/** The badge is Talarek's dark green on every widget; the tile carries the account's color. */
internal val BADGE = Color(0xFF1F5C4D)
