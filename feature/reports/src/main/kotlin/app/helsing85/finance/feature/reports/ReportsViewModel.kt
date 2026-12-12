package app.helsing85.finance.feature.reports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.SavedReport
import app.helsing85.finance.core.data.SavedReportRepository
import app.helsing85.finance.core.domain.report.ReportType
import app.helsing85.finance.core.platform.DisplaySettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val repository: SavedReportRepository,
    private val displaySettings: DisplaySettings,
) : ViewModel() {
    val saved: StateFlow<List<SavedReport>> = repository.savedReports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Loads the saved report and hands it to [onLoaded]; a report deleted meanwhile does nothing. */
    fun open(report: SavedReport, onLoaded: (ReportSpec) -> Unit) {
        viewModelScope.launch {
            repository.load(report.id)?.let { onLoaded(ReportSpec.of(it).copy(savedId = report.id, savedName = report.name)) }
        }
    }

    /** The codes of the types whose saved reports are folded away; null until read, so that nothing jumps. */
    val collapsed: StateFlow<Set<String>?> = displaySettings.collapsedReportTypes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggle(type: ReportType) {
        val folded = collapsed.value.orEmpty()
        viewModelScope.launch { displaySettings.setReportTypeCollapsed(type.code, type.code !in folded) }
    }

    fun delete(report: SavedReport) {
        viewModelScope.launch { repository.delete(report.id) }
    }
}
