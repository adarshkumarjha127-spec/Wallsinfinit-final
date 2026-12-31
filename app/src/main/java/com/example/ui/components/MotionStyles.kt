package com.example.ui.components

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.example.service.MotionWallpaperService

data class MotionStyleOption(
    val key: String,
    val label: String,
    val supportsIntensity: Boolean = false,
    val supportsSpeed: Boolean = false,
    val supportsDensity: Boolean = false,
    val intensityHint: String = ""
)

val availableMotionStyles = listOf(
    MotionStyleOption("parallax", "Kinetic"),
    MotionStyleOption(
        "sakura",
        "Serene Sakura",
        supportsIntensity = true,
        supportsSpeed = true,
        supportsDensity = true,
        intensityHint = "Adjust petal drift pace"
    ),
    MotionStyleOption(
        "rain",
        "Silent Rain",
        supportsIntensity = true,
        supportsSpeed = true,
        supportsDensity = true,
        intensityHint = "Adjust rainfall speed and density"
    ),
    MotionStyleOption(
        "autumn",
        "Autumn Waltz",
        supportsIntensity = true,
        supportsSpeed = true,
        supportsDensity = true,
        intensityHint = "Adjust breeze and leaf tempo"
    ),
    MotionStyleOption(
        "pulse",
        "Pulse",
        supportsIntensity = true,
        supportsSpeed = true,
        intensityHint = "Adjust breathing pulse surge"
    ),
    MotionStyleOption(
        "behind_the_glass",
        "Behind the Glass",
        supportsIntensity = true,
        supportsSpeed = true
    ),
    MotionStyleOption("none", "Static")
)

fun styleOptionForKey(key: String?, fallbackKey: String = "parallax"): MotionStyleOption {
    val normalized = if (key == "serene sakura") "sakura" else key
    return availableMotionStyles.firstOrNull { it.key == normalized }
        ?: availableMotionStyles.firstOrNull { it.key == fallbackKey }
        ?: availableMotionStyles.first()
}

fun launchLiveWallpaperPicker(context: Context) {
    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
        putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, MotionWallpaperService::class.java)
        )
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open live wallpaper picker", Toast.LENGTH_SHORT).show()
        }
    }
}
