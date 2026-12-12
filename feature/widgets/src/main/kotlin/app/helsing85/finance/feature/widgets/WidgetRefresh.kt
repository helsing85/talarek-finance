package app.helsing85.finance.feature.widgets

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import app.helsing85.finance.core.data.LedgerRepository
import java.time.LocalDate
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

object WidgetRefresh {
    /**
     * Redraws the widgets whenever what they show changes: an account's name, a balance, or an account going away.
     * The app runs this while it is on screen, which is the only time its data changes; it also redraws once at the
     * start, so a date change since the last time is shown. With no widget placed, it does nothing.
     */
    @OptIn(FlowPreview::class)
    suspend fun whileShown(context: Context, repository: LedgerRepository) {
        val manager = GlanceAppWidgetManager(context)
        if (manager.getGlanceIds(BalanceWidget::class.java).isEmpty() && manager.getGlanceIds(QuickAddWidget::class.java).isEmpty()) return
        repository.overview(LocalDate.now())
            .map { overview -> overview.accounts.map { Triple(it.id, it.name, it.balanceMinor) } }
            .distinctUntilChanged()
            .debounce(500)
            .collect {
                BalanceWidget().updateAll(context)
                QuickAddWidget().updateAll(context)
            }
    }
}
