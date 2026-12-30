package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppSettings
import com.example.data.Wallpaper
import com.example.data.WallpaperDatabase
import com.example.data.WallpaperRepository
import com.example.widget.ClockWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WallpaperViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: WallpaperRepository

    val wallpapersState: StateFlow<List<Wallpaper>>
    val settingsState: StateFlow<AppSettings?>

    init {
        val database = WallpaperDatabase.getDatabase(application)
        repository = WallpaperRepository(database.wallpaperDao())

        // Create cold-to-hot flows sharing settings and wallpapers across our Compose views
        wallpapersState = repository.allWallpapers
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

        settingsState = repository.settings
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null
            )
    }

    suspend fun applyWallpaper(id: Int) {
        withContext(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@withContext
            repository.saveSettings(current.copy(activeWallpaperId = id))
            ClockWidgetProvider.triggerUpdate(getApplication())
        }
    }

    fun setActiveWallpaper(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(activeWallpaperId = id))
            ClockWidgetProvider.triggerUpdate(getApplication())
        }
    }

    fun toggleWallpaperEnabled(id: Int, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val wp = repository.getWallpaperById(id) ?: return@launch
            repository.updateWallpaper(wp.copy(isEnabled = enabled))
            // Ensure any matching duplicates are also synchronized
            val all = repository.getAllWallpapersList()
            for (other in all) {
                if (other.id != wp.id && (other.title == wp.title || (other.resourceName.isNotEmpty() && other.resourceName == wp.resourceName))) {
                    repository.updateWallpaper(other.copy(isEnabled = enabled))
                }
            }
        }
    }

    fun addCustomWallpaper(title: String, uriString: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.insertWallpaper(
                Wallpaper(
                    title = title,
                    resourceName = "",
                    isCustom = true,
                    customUri = uriString,
                    isEnabled = true
                )
            )
        }
    }

    fun deleteWallpaper(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            // First check if deleted wallpaper was the active one
            val settings = repository.getSettingsDirect()
            if (settings != null && settings.activeWallpaperId == id) {
                // Find another valid wallpaper to set active
                val list = repository.getAllWallpapersList().filter { it.id != id }
                if (list.isNotEmpty()) {
                    repository.saveSettings(settings.copy(activeWallpaperId = list.first().id))
                }
            }
            repository.deleteWallpaper(id)
            ClockWidgetProvider.triggerUpdate(getApplication())
        }
    }

    fun updateAnimationType(type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(animationType = type))
        }
    }

    fun updateLockAnimationType(type: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(lockAnimationType = type))
        }
    }

    fun updateEntranceZoomEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(entranceZoomEnabled = enabled))
        }
    }

    fun updateInterval(interval: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(changeInterval = interval))
        }
    }

    fun updateBatterySaver(enabled: Boolean, percent: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(
                batterySavingEnabled = enabled,
                batteryStopPercent = percent
            ))
        }
    }

    fun updateAnimationSpeed(speed: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(animationSpeed = speed))
        }
    }

    fun toggleWallpaperFavorite(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val wp = repository.getWallpaperById(id) ?: return@launch
            repository.updateWallpaper(wp.copy(isFavorite = !wp.isFavorite))
        }
    }

    fun updateMotionIntensity(intensity: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(motionIntensity = intensity))
        }
    }

    fun updateWallpaperBrightness(wallpaperId: Int, homeBrightness: Float, lockBrightness: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val wp = repository.getWallpaperById(wallpaperId) ?: return@launch
            repository.updateWallpaper(wp.copy(homeBrightness = homeBrightness, lockBrightness = lockBrightness))
        }
    }

    fun updateEffectDensity(density: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(effectDensity = density))
        }
    }

    fun updateTargetFps(fps: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = repository.getSettingsDirect() ?: return@launch
            repository.saveSettings(current.copy(targetFps = fps))
        }
    }

    suspend fun applyConfiguration(
        selectedIds: Set<Int>,
        activeId: Int,
        homeAnimation: String,
        lockAnimation: String,
        entranceZoomEnabled: Boolean,
        homeBrightness: Float,
        lockBrightness: Float,
        animationSpeed: Float,
        motionIntensity: Float,
        changeInterval: String? = null,
        effectDensity: Float? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val current = repository.getSettingsDirect() ?: return@withContext false
        val all = repository.getAllWallpapersList()
        val effectiveSelected = if (selectedIds.isNotEmpty()) selectedIds else setOf(activeId)

        for (wp in all) {
            val shouldEnable = wp.id in effectiveSelected
            val shouldUpdateBrightness = wp.id == activeId || shouldEnable
            val newHomeB = if (shouldUpdateBrightness) homeBrightness else wp.homeBrightness
            val newLockB = if (shouldUpdateBrightness) lockBrightness else wp.lockBrightness
            if (wp.isEnabled != shouldEnable ||
                wp.homeBrightness != newHomeB ||
                wp.lockBrightness != newLockB
            ) {
                repository.updateWallpaper(
                    wp.copy(
                        isEnabled = shouldEnable,
                        homeBrightness = newHomeB,
                        lockBrightness = newLockB
                    )
                )
            }
        }

        val resolvedActiveId = if (activeId in effectiveSelected) activeId else effectiveSelected.first()
        val updatedLastChange = if (resolvedActiveId != current.activeWallpaperId) {
            System.currentTimeMillis()
        } else {
            current.lastChangeTime
        }
        repository.saveSettings(
            current.copy(
                activeWallpaperId = resolvedActiveId,
                animationType = homeAnimation,
                lockAnimationType = lockAnimation,
                entranceZoomEnabled = entranceZoomEnabled,
                animationSpeed = animationSpeed,
                motionIntensity = motionIntensity,
                changeInterval = changeInterval ?: current.changeInterval,
                effectDensity = effectDensity ?: current.effectDensity,
                lastChangeTime = updatedLastChange
            )
        )
        ClockWidgetProvider.triggerUpdate(getApplication())
        true
    }

    fun forceCycleWallpaper() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.cycleToNextWallpaper()
            ClockWidgetProvider.triggerUpdate(getApplication())
        }
    }
}
