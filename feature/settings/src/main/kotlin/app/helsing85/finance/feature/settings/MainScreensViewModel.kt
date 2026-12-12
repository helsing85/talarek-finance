package app.helsing85.finance.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.helsing85.finance.core.data.LedgerRepository
import app.helsing85.finance.core.platform.DisplaySettings
import app.helsing85.finance.core.platform.MainScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MainScreensViewModel @Inject constructor(private val display: DisplaySettings, ledger: LedgerRepository) : ViewModel() {
    val state: StateFlow<MainScreensUiState> = combine(display.mainScreens, ledger.overview(LocalDate.now())) { screens, overview ->
        MainScreensUiState(screens, overview.groups)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainScreensUiState())

    private fun change(transform: (MutableList<MainScreen>) -> Unit) {
        viewModelScope.launch {
            val screens = display.mainScreens.first().toMutableList()
            transform(screens)
            display.setMainScreens(screens)
            display.setMainScreenTab(0)
        }
    }

    /** [index] null adds a tab at the end. */
    fun save(index: Int?, screen: MainScreen) = change { if (index == null) it += screen else it[index] = screen }

    fun delete(index: Int) = change { it.removeAt(index) }

    fun move(index: Int, by: Int) = change { list ->
        val to = index + by
        if (to in list.indices) list.add(to, list.removeAt(index))
    }
}
