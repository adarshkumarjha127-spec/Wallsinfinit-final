package com.example.ui.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Tactile audio + haptic feedback engine for Walls Infinit.
 *
 * Synthesizes 3 distinct, refined UI micro-sounds locally (zero external assets)
 * via SoundPool using USAGE_MEDIA / CONTENT_TYPE_SONIFICATION so ticks play reliably
 * across all Android devices (even when system "Touch sounds" are disabled), while
 * still staying silent whenever the phone is in Silent mode or media volume is 0:
 *  - SELECT_WALLPAPER: Soft crystalline glass-bead drop when selecting/deselecting artwork
 *  - APPLY_WALLPAPER:  Warm, settled harmonic dual-tone glass chime when wallpaper is applied
 *  - BUTTON_TICK:      Crisp subtle tactile micro-tick for all other interactive controls
 */
class StudioFeedback(
    private val context: Context,
    private val view: View?
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun playWallpaperSelect(isNowSelected: Boolean) {
        performHaptic(HapticFeedbackConstants.CLOCK_TICK)
        if (canPlayUiSound()) {
            StudioSoundEngine.playSelect(context, isNowSelected)
        }
    }

    fun playWallpaperApplied() {
        val confirmConstant = if (android.os.Build.VERSION.SDK_INT >= 30) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        performHaptic(confirmConstant)
        if (canPlayUiSound()) {
            StudioSoundEngine.playApplied(context)
        }
    }

    fun playButtonTick() {
        val tickConstant = if (android.os.Build.VERSION.SDK_INT >= 34) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        performHaptic(tickConstant)
        if (canPlayUiSound()) {
            StudioSoundEngine.playTick(context)
        }
    }

    fun playLongPress() {
        performHaptic(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun performHaptic(constant: Int) {
        view?.performHapticFeedback(constant)
    }

    private fun canPlayUiSound(): Boolean {
        val am = audioManager ?: return true
        if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) return false
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
    }
}

fun warmUpStudioAudio(context: Context) {
    StudioSoundEngine.ensureInitialized(context.applicationContext)
}

@Composable
fun rememberStudioFeedback(): StudioFeedback {
    val context = LocalContext.current.applicationContext
    val view = LocalView.current
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            StudioSoundEngine.ensureInitialized(context)
        }
    }
    return remember(context, view) { StudioFeedback(context, view) }
}

/**
 * Shared SoundPool holding 4 crisp synthesized mono 16-bit PCM WAV micro-ticks
 * cached in app cacheDir. Uses onLoadComplete tracking so sounds play reliably
 * without ever performing disk I/O or lock waits on the main thread.
 */
private object StudioSoundEngine {
    private const val SAMPLE_RATE = 44100

    private val initExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "studio-audio-init").apply { isDaemon = true }
    }
    private val initLock = Any()
    private val isInitQueued = AtomicBoolean(false)

    @Volatile
    private var initialized = false
    @Volatile
    private var soundPool: SoundPool? = null
    private val loadedIds = Collections.synchronizedSet(HashSet<Int>())
    @Volatile
    private var tickId = 0
    @Volatile
    private var selectOnId = 0
    @Volatile
    private var selectOffId = 0
    @Volatile
    private var applyId = 0

    fun ensureInitializedAsync(context: Context) {
        if (initialized && soundPool != null) return
        if (!isInitQueued.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        initExecutor.execute {
            try {
                ensureInitialized(appContext)
            } finally {
                isInitQueued.set(false)
            }
        }
    }

    /** Blocking initialization — must only be invoked from a background/IO thread. */
    fun ensureInitialized(context: Context) {
        if (initialized && soundPool != null) return
        val appContext = context.applicationContext
        synchronized(initLock) {
            if (initialized && soundPool != null) return
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val pool = SoundPool.Builder()
                    .setMaxStreams(6)
                    .setAudioAttributes(attrs)
                    .build()

                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedIds.add(sampleId)
                    }
                }

                val dir = File(appContext.cacheDir, "studio_sfx").apply { mkdirs() }
                val tickFile = File(dir, "btn_pop_v3.wav")
                val selectOnFile = File(dir, "wp_select_on_v2.wav")
                val selectOffFile = File(dir, "wp_select_off_v2.wav")
                val applyFile = File(dir, "wp_apply_v2.wav")

                if (!tickFile.exists()) writeWav(tickFile, synthesizeSatisfyingPop())
                if (!selectOnFile.exists()) writeWav(selectOnFile, synthesizeWallpaperSelect(rising = true))
                if (!selectOffFile.exists()) writeWav(selectOffFile, synthesizeWallpaperSelect(rising = false))
                if (!applyFile.exists()) writeWav(applyFile, synthesizeApplyChime())

                val tId = pool.load(tickFile.absolutePath, 1)
                val onId = pool.load(selectOnFile.absolutePath, 1)
                val offId = pool.load(selectOffFile.absolutePath, 1)
                val aId = pool.load(applyFile.absolutePath, 1)

                tickId = tId
                selectOnId = onId
                selectOffId = offId
                applyId = aId
                soundPool = pool
                initialized = true
            } catch (_: Exception) {
                // Gracefully skip audio if device audio HAL is unavailable
            }
        }
    }

    fun playTick(context: Context) {
        val pool = soundPool
        val id = tickId
        if (!initialized || pool == null) {
            ensureInitializedAsync(context)
            return
        }
        if (id != 0 && loadedIds.contains(id)) {
            pool.play(id, 0.62f, 0.62f, 1, 0, 1.0f)
        }
    }

    fun playSelect(context: Context, isNowSelected: Boolean) {
        val pool = soundPool
        val id = if (isNowSelected) selectOnId else selectOffId
        if (!initialized || pool == null) {
            ensureInitializedAsync(context)
            return
        }
        if (id != 0 && loadedIds.contains(id)) {
            pool.play(id, 0.68f, 0.68f, 1, 0, 1.0f)
        }
    }

    fun playApplied(context: Context) {
        val pool = soundPool
        val id = applyId
        if (!initialized || pool == null) {
            ensureInitializedAsync(context)
            return
        }
        if (id != 0 && loadedIds.contains(id)) {
            pool.play(id, 0.78f, 0.78f, 2, 0, 1.0f)
        }
    }

    /**
     * Universal UI button sound: warm, rounded, satisfying soft bubble/cork pop (~38 ms)
     * with a crisp resonant pitch rise and smooth quick release.
     */
    private fun synthesizeSatisfyingPop(): ShortArray {
        val durationSec = 0.038
        val count = (SAMPLE_RATE * durationSec).toInt()
        val samples = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            // Classic rounded pop sweep: tight low thump rising smoothly into a hollow lip release
            val freq = 290.0 + 760.0 * (1.0 - exp(-progress * 8.5))
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val attack = (t / 0.0022).coerceIn(0.0, 1.0)
            val env = attack * exp(-progress * 5.4)
            val body = sin(phase) * 0.84 + sin(phase * 1.5) * 0.16
            samples[i] = (body * env * 0.90 * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return samples
    }

    /**
     * Wallpaper selection sound: soft crystalline glass-bead drop (~48 ms),
     * gently rising when selecting and softly settling when deselecting.
     */
    private fun synthesizeWallpaperSelect(rising: Boolean): ShortArray {
        val durationSec = 0.048
        val count = (SAMPLE_RATE * durationSec).toInt()
        val samples = ShortArray(count)
        var phase = 0.0
        val startFreq = if (rising) 660.0 else 860.0
        val endFreq = if (rising) 1120.0 else 540.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            val freq = startFreq + (endFreq - startFreq) * (1.0 - exp(-progress * 4.6))
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val attack = (t / 0.0020).coerceIn(0.0, 1.0)
            val env = attack * exp(-progress * 4.5)
            val body = sin(phase) * 0.78 + sin(phase * 2.0) * 0.22
            samples[i] = (body * env * 0.90 * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return samples
    }

    /**
     * Wallpaper applied confirmation sound: serene warm harmonic glass chime (~180 ms).
     */
    private fun synthesizeApplyChime(): ShortArray {
        val durationSec = 0.180
        val count = (SAMPLE_RATE * durationSec).toInt()
        val samples = ShortArray(count)
        val f1 = 587.33 // D5
        val f2 = 880.00 // A5
        val f3 = 1174.66 // D6 shimmer
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env1 = (t / 0.003).coerceIn(0.0, 1.0) * exp(-t * 20.0)
            val t2 = (t - 0.022).coerceAtLeast(0.0)
            val env2 = if (t >= 0.022) (t2 / 0.003).coerceIn(0.0, 1.0) * exp(-t2 * 18.0) else 0.0
            val t3 = (t - 0.044).coerceAtLeast(0.0)
            val env3 = if (t >= 0.044) (t3 / 0.004).coerceIn(0.0, 1.0) * exp(-t3 * 16.0) else 0.0
            val v = sin(2.0 * PI * f1 * t) * env1 * 0.48 +
                sin(2.0 * PI * f2 * t2) * env2 * 0.34 +
                sin(2.0 * PI * f3 * t3) * env3 * 0.18
            samples[i] = (v * 0.92 * Short.MAX_VALUE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return samples
    }

    private fun writeWav(target: File, pcm: ShortArray) {
        val byteDataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + byteDataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(1.toShort())
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(byteDataSize)
        }
        val tmpFile = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmpFile).use { out ->
            out.write(header.array())
            val dataBuf = ByteBuffer.allocate(byteDataSize).order(ByteOrder.LITTLE_ENDIAN)
            for (s in pcm) dataBuf.putShort(s)
            out.write(dataBuf.array())
        }
        if (!tmpFile.renameTo(target)) {
            tmpFile.copyTo(target, overwrite = true)
            tmpFile.delete()
        }
    }
}

/**
 * Tactile spring compress on press (scale down subtly while finger is down,
 * crisp bouncy settle on release) tailored for liquid-glass pills and buttons.
 */
fun Modifier.springPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "spring_press_scale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
