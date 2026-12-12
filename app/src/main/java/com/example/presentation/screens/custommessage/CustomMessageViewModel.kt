package com.example.presentation.screens.custommessage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.di.AppModule
import com.example.domain.model.AppSettings
import com.example.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CustomMessageViewModel(
    settingsRepoParam: SettingsRepository? = null
) : ViewModel() {
    private val settingsRepo: SettingsRepository? = settingsRepoParam ?: AppModule.settingsRepository
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isSettingsLoaded = MutableStateFlow(false)
    val isSettingsLoaded: StateFlow<Boolean> = _isSettingsLoaded.asStateFlow()

    val uiState: StateFlow<AppSettings> = settingsRepo?.getSettings()
        ?.onEach { _isSettingsLoaded.value = true }
        ?.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            settingsRepo.getLatestSettings()
        )
        ?: MutableStateFlow(AppSettings()).also { _isSettingsLoaded.value = true }

    private var prefixJob: Job? = null
    private var suffixJob: Job? = null

    fun updatePrefix(enabled: Boolean, text: String) {
        prefixJob?.cancel()
        persistenceScope.launch(NonCancellable) {
            settingsRepo?.updateSettings { it.copy(customPrefixEnabled = enabled, customPrefix = text) }
        }
    }

    fun updatePrefixDebounced(enabled: Boolean, text: String, debounceMs: Long = 400L) {
        prefixJob?.cancel()
        prefixJob = viewModelScope.launch {
            delay(debounceMs)
            persistenceScope.launch(NonCancellable) {
                settingsRepo?.updateSettings { it.copy(customPrefixEnabled = enabled, customPrefix = text) }
            }
        }
    }

    fun updateSuffix(enabled: Boolean, text: String) {
        suffixJob?.cancel()
        persistenceScope.launch(NonCancellable) {
            settingsRepo?.updateSettings { it.copy(customSuffixEnabled = enabled, customSuffix = text) }
        }
    }

    fun updateSuffixDebounced(enabled: Boolean, text: String, debounceMs: Long = 400L) {
        suffixJob?.cancel()
        suffixJob = viewModelScope.launch {
            delay(debounceMs)
            persistenceScope.launch(NonCancellable) {
                settingsRepo?.updateSettings { it.copy(customSuffixEnabled = enabled, customSuffix = text) }
            }
        }
    }
}
