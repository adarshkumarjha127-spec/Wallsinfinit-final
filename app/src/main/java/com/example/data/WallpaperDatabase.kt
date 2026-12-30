package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "wallpapers")
data class Wallpaper(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val resourceName: String, // e.g. "img_wp_cosmic"
    val isCustom: Boolean = false,
    val customUri: String? = null,
    val isEnabled: Boolean = true,
    val category: String = "All", // Space, Nature, Abstract, Custom
    val isFavorite: Boolean = false,
    val collectionName: String = "Signature Series",
    val addedTime: Long = System.currentTimeMillis(),
    val homeBrightness: Float = 0f, // Brightness adjustment from -1.0f (-100%) to +0.5f (+50%)
    val lockBrightness: Float = 0f // Brightness adjustment from -1.0f (-100%) to +0.5f (+50%)
)

@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1,
    val activeWallpaperId: Int = 1,
    val animationType: String = "parallax", // parallax, drift, pulse, particles, none (Home Screen style)
    val lockAnimationType: String = "sakura", // Lock Screen animation style (Serene Sakura default)
    val entranceZoomEnabled: Boolean = true, // Premium entrance zoom toggle
    val changeInterval: String = "1h", // 1h, 5h, 12h, 24h, unlock, manual
    val lastChangeTime: Long = System.currentTimeMillis(),
    val batteryStopPercent: Int = 30,
    val batterySavingEnabled: Boolean = true,
    val animationSpeed: Float = 1.0f,
    val auraColor: String = "Electric Blue",
    // Motion Fine-Tuning Settings
    val motionIntensity: Float = 1.0f, // 0.5f to 2.0f multiplier for drift amplitude / parallax range
    val effectDensity: Float = 1.0f, // 0.5f to 2.0f multiplier for snowflakes/petals/sparkles density
    val targetFps: Int = 60 // 30, 60, 90 for performance customization
)

@Dao
interface WallpaperDao {
    @Query("SELECT * FROM wallpapers")
    fun getAllWallpapersFlow(): Flow<List<Wallpaper>>

    @Query("SELECT * FROM wallpapers")
    suspend fun getAllWallpapers(): List<Wallpaper>

    @Query("SELECT * FROM wallpapers WHERE isEnabled = 1")
    suspend fun getEnabledWallpapers(): List<Wallpaper>

    @Query("SELECT * FROM wallpapers WHERE id = :id LIMIT 1")
    suspend fun getWallpaperById(id: Int): Wallpaper?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWallpaper(wallpaper: Wallpaper): Long

    @Query("DELETE FROM wallpapers WHERE id = :id")
    suspend fun deleteWallpaper(id: Int)

    @Update
    suspend fun updateWallpaper(wallpaper: Wallpaper)

    // Settings
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun getSettingsFlow(): Flow<AppSettings?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: AppSettings)
}

@Database(entities = [Wallpaper::class, AppSettings::class], version = 8, exportSchema = true)
abstract class WallpaperDatabase : RoomDatabase() {
    abstract fun wallpaperDao(): WallpaperDao

    companion object {
        /**
         * Explicit, data-preserving Room migrations.
         *
         * Policy:
         * - Destructive fallback is intentionally disabled so user custom wallpapers,
         *   favourites, and settings can never be silently wiped on upgrade.
         * - Historical v1–v7 schemas are not present in this repository; do NOT add
         *   guessed legacy SQL migrations that could corrupt existing rows.
         * - Starting from exported baseline schema 8.json (generated into app/schemas/),
         *   add tested additive migrations (e.g., Migration(8, 9)) here for every future
         *   schema change.
         */
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

        @Volatile
        private var INSTANCE: WallpaperDatabase? = null

        fun getDatabase(context: Context): WallpaperDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    WallpaperDatabase::class.java,
                    "wallpaper_database"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
