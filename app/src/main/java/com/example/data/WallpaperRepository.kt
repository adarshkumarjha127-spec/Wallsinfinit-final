package com.example.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WallpaperRepository(private val dao: WallpaperDao) {

    // Expose flows for real-time observation with safety deduplication for built-in wallpapers
    val allWallpapers: Flow<List<Wallpaper>> = dao.getAllWallpapersFlow()
        .onStart {
            ensureInitialData()
        }
        .map { list -> deduplicateForDisplay(list) }

    val settings: Flow<AppSettings?> = dao.getSettingsFlow()
        .onStart {
            ensureInitialData()
        }

    private suspend fun insertDefaultWallpapers(): Int {
        val defaults = listOf(
            Wallpaper(
                title = "Cosmic Flow",
                resourceName = "img_wp_cosmic_flow",
                isCustom = false,
                isEnabled = true,
                category = "Space",
                collectionName = "Aurora Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Peaceful Forest",
                resourceName = "img_wp_nature",
                isCustom = false,
                isEnabled = false,
                category = "Nature",
                collectionName = "Serene Scapes",
                isFavorite = false
            ),
            Wallpaper(
                title = "Abstract Fluid",
                resourceName = "img_wp_abstract",
                isCustom = false,
                isEnabled = false,
                category = "Abstract",
                collectionName = "Minimalist Fluid",
                isFavorite = false
            ),
            Wallpaper(
                title = "Nova Wave",
                resourceName = "img_wp_novawave",
                isCustom = false,
                isEnabled = false,
                category = "Abstract",
                collectionName = "Signature Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Metro Dusk",
                resourceName = "img_wp_metrodusk",
                isCustom = false,
                isEnabled = false,
                category = "AMOLED",
                collectionName = "Signature Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Forest Floor",
                resourceName = "img_wp_forestfloor",
                isCustom = false,
                isEnabled = false,
                category = "Nature",
                collectionName = "Signature Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Peak",
                resourceName = "img_wp_peak",
                isCustom = false,
                isEnabled = false,
                category = "Nature",
                collectionName = "Signature Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Canyon",
                resourceName = "img_wp_canyon",
                isCustom = false,
                isEnabled = false,
                category = "Nature",
                collectionName = "Signature Series",
                isFavorite = false
            ),
            Wallpaper(
                title = "Desert Dune",
                resourceName = "img_wp_desertdune",
                isCustom = false,
                isEnabled = false,
                category = "Nature",
                collectionName = "Signature Series",
                isFavorite = false
            )
        )
        val existingBuiltInKeys = dao.getAllWallpapers()
            .filter { !it.isCustom && it.resourceName.isNotBlank() }
            .map { it.resourceName }
            .toSet()
        var firstId = 1
        defaults.forEachIndexed { index, wallpaper ->
            if (wallpaper.resourceName !in existingBuiltInKeys) {
                val insertedId = dao.insertWallpaper(wallpaper).toInt()
                if (index == 0) firstId = insertedId
            }
        }
        return firstId
    }

    // Prepopulate database if empty and automatically remove any duplicate built-in rows
    // that may have been persisted by older app builds on user devices.
    suspend fun ensureInitialData() = seedMutex.withLock {
        val existingSettings = dao.getSettings()
        if (existingSettings == null) {
            val cosmicId = if (dao.getAllWallpapers().isEmpty()) {
                insertDefaultWallpapers()
            } else {
                dao.getAllWallpapers().first().id
            }

            dao.saveSettings(
                AppSettings(
                    id = 1,
                    activeWallpaperId = cosmicId,
                    animationType = "parallax",
                    lockAnimationType = "sakura",
                    entranceZoomEnabled = true,
                    changeInterval = "1h",
                    lastChangeTime = System.currentTimeMillis(),
                    batteryStopPercent = 30,
                    batterySavingEnabled = true,
                    animationSpeed = 1.0f,
                    auraColor = "Electric Blue",
                    motionIntensity = 1.0f,
                    effectDensity = 1.0f,
                    targetFps = 60
                )
            )
        } else if (dao.getAllWallpapers().isEmpty()) {
            insertDefaultWallpapers()
        }
        cleanupDuplicateBuiltIns(existingSettings?.activeWallpaperId)
    }

    private suspend fun cleanupDuplicateBuiltIns(activeWallpaperId: Int?) {
        val all = dao.getAllWallpapers()
        val builtInGroups = all
            .filter { !it.isCustom && it.resourceName.isNotBlank() }
            .groupBy { it.resourceName }

        var updatedActiveId = activeWallpaperId
        var activeChanged = false

        for ((_, group) in builtInGroups) {
            if (group.size <= 1) continue
            // Keep the most meaningful canonical row
            val keeper = group.sortedWith(
                compareByDescending<Wallpaper> { it.id == activeWallpaperId }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.isEnabled }
                    .thenBy { it.id }
            ).first()
            for (dup in group) {
                if (dup.id != keeper.id) {
                    if (dup.id == updatedActiveId) {
                        updatedActiveId = keeper.id
                        activeChanged = true
                    }
                    dao.deleteWallpaper(dup.id)
                }
            }
        }

        if (activeChanged && updatedActiveId != null) {
            val current = dao.getSettings()
            if (current != null) {
                dao.saveSettings(current.copy(activeWallpaperId = updatedActiveId))
            }
        }
    }

    private fun deduplicateForDisplay(list: List<Wallpaper>): List<Wallpaper> {
        val seenBuiltIns = HashSet<String>()
        val result = ArrayList<Wallpaper>(list.size)
        for (wp in list) {
            if (!wp.isCustom && wp.resourceName.isNotBlank()) {
                if (seenBuiltIns.add(wp.resourceName)) {
                    result.add(wp)
                }
            } else {
                result.add(wp)
            }
        }
        return result
    }

    companion object {
        private val seedMutex = Mutex()
    }

    suspend fun getAllWallpapersList(): List<Wallpaper> = dao.getAllWallpapers()

    suspend fun getEnabledWallpapers(): List<Wallpaper> = dao.getEnabledWallpapers()

    suspend fun getWallpaperById(id: Int): Wallpaper? = dao.getWallpaperById(id)

    suspend fun insertWallpaper(wallpaper: Wallpaper): Long = dao.insertWallpaper(wallpaper)

    suspend fun deleteWallpaper(id: Int) = dao.deleteWallpaper(id)

    suspend fun updateWallpaper(wallpaper: Wallpaper) = dao.updateWallpaper(wallpaper)

    suspend fun getSettingsDirect(): AppSettings? = dao.getSettings()

    suspend fun saveSettings(settings: AppSettings) = dao.saveSettings(settings)

    // Cycles the active wallpaper to the next enabled one in the list
    suspend fun cycleToNextWallpaper(): Wallpaper? {
        val enabled = getEnabledWallpapers()
        if (enabled.isEmpty()) return null

        val currentSettings = getSettingsDirect() ?: return null
        val currentIndex = enabled.indexOfFirst { it.id == currentSettings.activeWallpaperId }
        val nextIndex = if (currentIndex == -1 || currentIndex == enabled.size - 1) {
            0
        } else {
            currentIndex + 1
        }

        val nextWallpaper = enabled[nextIndex]
        saveSettings(
            currentSettings.copy(
                activeWallpaperId = nextWallpaper.id,
                lastChangeTime = System.currentTimeMillis()
            )
        )
        return nextWallpaper
    }
}
