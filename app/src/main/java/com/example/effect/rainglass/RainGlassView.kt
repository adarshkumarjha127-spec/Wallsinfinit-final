package com.example.effect.rainglass

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.util.AttributeSet

class RainGlassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer: RainGlassRenderer = RainGlassRenderer()
    private var lastPhoto: Bitmap? = null
    private var lastPhotoGenerationId: Int = -1
    private var lastIntensity: Float = Float.NaN

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    /** Call this with your photo once it's loaded/decoded; skips redundant updates automatically. */
    fun setPhoto(bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val genId = bitmap.generationId
        if (lastPhoto === bitmap && lastPhotoGenerationId == genId) return
        lastPhoto = bitmap
        lastPhotoGenerationId = genId
        renderer.setSourceBitmap(bitmap)
    }

    /** Optional: 0 = light drizzle, ~15 = heavy rain */
    fun setRainIntensity(dropletsPerSecond: Float) {
        if (lastIntensity == dropletsPerSecond) return
        lastIntensity = dropletsPerSecond
        renderer.setIntensity(dropletsPerSecond)
    }
}
