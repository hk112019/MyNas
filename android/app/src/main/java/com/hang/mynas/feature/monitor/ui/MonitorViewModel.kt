package com.hang.mynas.feature.monitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hang.mynas.core.session.ConnectedWorkspace
import com.hang.mynas.feature.monitor.data.MonitorRepository
import com.hang.mynas.feature.monitor.data.MonitorSample
import com.hang.mynas.feature.monitor.data.MonitorSnapshot
import com.hang.mynas.feature.monitor.data.toSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MonitorUiState(
    val snapshot: MonitorSnapshot = MonitorSnapshot(),
    val history: List<MonitorSample> = emptyList(),
    val isLoading: Boolean = true,
    val hasLoaded: Boolean = false,
    val failed: Boolean = false,
)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private var attachedWorkspace: ConnectedWorkspace? = null
    private var repository: MonitorRepository? = null
    private var pollJob: Job? = null
    private var loadJob: Job? = null
    private val _state = MutableStateFlow(MonitorUiState())
    val state: StateFlow<MonitorUiState> = _state.asStateFlow()

    fun attach(workspace: ConnectedWorkspace) {
        if (attachedWorkspace !== workspace) {
            stopPolling()
            attachedWorkspace = workspace
            _state.value = MonitorUiState()
            repository = MonitorRepository(workspace)
        }
        refresh()
        startPolling()
    }

    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                refresh()
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
        loadJob?.cancel()
        loadJob = null
    }

    fun refresh() {
        val repo = repository ?: return
        if (loadJob?.isActive == true) return
        _state.update { it.copy(isLoading = !it.hasLoaded) }
        loadJob = viewModelScope.launch {
            val snapshot = try {
                repo.load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (!isActive) return@launch
            _state.update { current ->
                if (snapshot == null) {
                    current.copy(isLoading = false, hasLoaded = true, failed = true)
                } else {
                    current.copy(
                        snapshot = snapshot,
                        history = (current.history + snapshot.toSample()).takeLast(MAX_SAMPLES),
                        isLoading = false,
                        hasLoaded = true,
                        failed = false,
                    )
                }
            }
        }
    }

    override fun onCleared() {
        stopPolling()
        super.onCleared()
    }

    private companion object {
        const val POLL_INTERVAL_MS = 8_000L
        const val MAX_SAMPLES = 24
    }
}
