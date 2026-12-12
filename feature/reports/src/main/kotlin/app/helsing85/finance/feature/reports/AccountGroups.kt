package app.helsing85.finance.feature.reports

import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.data.picking
import app.helsing85.finance.core.model.AccountPicking
import app.helsing85.finance.core.platform.DisplaySettings
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The accounts a report's or budget's account filter offers, under their groups when Settings → Pick accounts by
 * group is on. Closed accounts are kept, since a report or budget may cover their past.
 */
internal fun accountPickingFlow(display: DisplaySettings, ledger: LedgerRepository): Flow<AccountPicking> =
    combine(display.accountsByGroup, ledger.overview(LocalDate.now())) { byGroup, overview -> overview.picking(byGroup) }
