package com.pictotop.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pictotop.data.SettingsRepository
import com.pictotop.domain.model.AlbumSettings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)

    val settings: StateFlow<AlbumSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AlbumSettings()
    )

    private val _pathChangedEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pathChangedEvent: SharedFlow<Unit> = _pathChangedEvent.asSharedFlow()

    /**
     * Helper to verify if at least one checkbox remains checked.
     */
    private fun canDisable(vararg otherFlags: Boolean): Boolean {
        return otherFlags.any { it }
    }

    fun setOverrideDateAdded(enabled: Boolean) {
        val s = settings.value
        if (!enabled && !canDisable(s.overrideDateModified, s.overrideDateTaken, s.overrideExif)) {
            return // Guard: At least one must stay enabled
        }
        viewModelScope.launch { settingsRepository.updateOverrideDateAdded(enabled) }
    }

    fun setOverrideDateModified(enabled: Boolean) {
        val s = settings.value
        if (!enabled && !canDisable(s.overrideDateAdded, s.overrideDateTaken, s.overrideExif)) {
            return // Guard: At least one must stay enabled
        }
        viewModelScope.launch { settingsRepository.updateOverrideDateModified(enabled) }
    }

    fun setOverrideDateTaken(enabled: Boolean) {
        val s = settings.value
        if (!enabled && !canDisable(s.overrideDateAdded, s.overrideDateModified, s.overrideExif)) {
            return // Guard: At least one must stay enabled
        }
        viewModelScope.launch { settingsRepository.updateOverrideDateTaken(enabled) }
    }

    fun setOverrideExif(enabled: Boolean) {
        val s = settings.value
        if (!enabled && !canDisable(s.overrideDateAdded, s.overrideDateModified, s.overrideDateTaken)) {
            return // Guard: At least one must stay enabled
        }
        viewModelScope.launch { settingsRepository.updateOverrideExif(enabled) }
    }

    fun setAlbumPath(path: String) {
        viewModelScope.launch {
            val changed = settingsRepository.updateAlbumPath(path)
            if (changed) {
                _pathChangedEvent.tryEmit(Unit)
            }
        }
    }

    fun setSilentRename(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateSilentRename(enabled) }
    }
}

