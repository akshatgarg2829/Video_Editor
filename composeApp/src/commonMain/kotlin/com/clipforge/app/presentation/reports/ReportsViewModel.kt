package com.clipforge.app.presentation.reports

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ReportsUiState(
    val period: ReportPeriod = ReportPeriod.Month,
    val report: Report? = null,
    val isLoading: Boolean = true,
    /** Bar the user tapped, to show its exact value. */
    val selectedBar: Int? = null,
    val showTable: Boolean = false,
) {
    val selectedLabel: String
        get() {
            val point = selectedBar?.let { report?.chart?.getOrNull(it) } ?: return Strings.Reports.TAP_A_BAR
            return Strings.Reports.selectedBar(point.label, point.value)
        }
}

sealed interface ReportsEvent {
    data class PeriodSelected(val period: ReportPeriod) : ReportsEvent
    data class BarSelected(val index: Int) : ReportsEvent
    data object ToggleTable : ReportsEvent
}

class ReportsViewModel(
    private val reports: ReportRepository,
) : MviViewModel<ReportsUiState, ReportsEvent, Nothing>(ReportsUiState()) {

    private var loading: Job? = null

    init {
        load(ReportPeriod.Month)
    }

    override fun onEvent(event: ReportsEvent) {
        when (event) {
            is ReportsEvent.PeriodSelected -> if (event.period != currentState.period) load(event.period)
            is ReportsEvent.BarSelected -> setState { copy(selectedBar = if (selectedBar == event.index) null else event.index) }
            ReportsEvent.ToggleTable -> setState { copy(showTable = !showTable) }
        }
    }

    private fun load(period: ReportPeriod) {
        // Keep the old report on screen while the new one loads, so the layout doesn't jump.
        setState { copy(period = period, isLoading = true, selectedBar = null) }
        loading?.cancel()
        loading = viewModelScope.launch {
            val report = reports.getReport(period)
            setState { copy(report = report, isLoading = false) }
        }
    }
}
