package com.example.effect.rainglass

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private const val MAX_CIRCLES = 96
private const val TAG = "RainGlassRenderer"

class RainGlassRenderer : android.opengl.GLSurfaceView.Renderer {

    private var mainProgram = 0
    private var blurProgram = 0

    // Cached GL attribute & uniform locations (queried once per EGL surface creation)
    private var mainPosLoc = -1
    private var mainSharpTexLoc = -1
    private var mainBlurTexLoc = -1
    private var mainAspectLoc = -1
    private var mainRefractionLoc = -1
    private var mainEdgeHighlightLoc = -1
    private var mainCirclesLoc = -1
    private var mainCircleCountLoc = -1

    private var blurPosLoc = -1
    private var blurTexLoc = -1
    private var blurTexelSizeLoc = -1

    private var sharpTex = 0
    private var blurTex = 0
    private var fbo = 0
    private var quadVbo = 0

    // Cached surface dimensions strictly owned by the GL thread (never read View.width/height from GL)
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    // Thread-safe handoff from UI thread -> GL thread
    private val bitmapLock = Any()
    private var pendingBitmap: Bitmap? = null
    private var pendingGenerationId = -1
    private var hasPendingBitmap = false

    // GL-thread-only tracking of what is currently uploaded in sharpTex
    private var uploadedBitmap: Bitmap? = null
    private var uploadedGenerationId = -1
    private var forceReupload = false
    private var blurRendered = false

    @Volatile
    private var targetSpawnRate = 6f

    private val sim = DropletSim()
    private var lastFrameNanos = 0L

    // Reusable single-element arrays to avoid per-resize GL ID allocations
    private val tempTexIds = IntArray(1)
    private val tempFboIds = IntArray(1)

    // -------- public API (callable from UI thread) --------
    fun setSourceBitmap(bmp: Bitmap) {
        if (bmp.isRecycled) return
        val genId = bmp.generationId
        synchronized(bitmapLock) {
            if (pendingBitmap === bmp && pendingGenerationId == genId) {
                return
            }
            if (!hasPendingBitmap && uploadedBitmap === bmp && uploadedGenerationId == genId) {
                return
            }
            pendingBitmap = bmp
            pendingGenerationId = genId
            hasPendingBitmap = true
        }
    }

    fun setIntensity(dropletsPerSecond: Float) {
        targetSpawnRate = dropletsPerSecond
    }

    // -------- GL lifecycle (GL thread only) --------
    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)

        // New EGL context invalidates all previous GL object IDs
        sharpTex = 0
        blurTex = 0
        fbo = 0
        quadVbo = 0
        blurRendered = false
        lastFrameNanos = 0L

        mainProgram = buildProgram(RainGlassShaders.VERTEX, RainGlassShaders.FRAGMENT)
        blurProgram = buildProgram(RainGlassShaders.VERTEX, BLUR_FRAGMENT)
        cacheLocations()
        quadVbo = createFullscreenQuad()

        // If a bitmap was already handed off before a context loss/recreate, re-upload it
        synchronized(bitmapLock) {
            uploadedGenerationId = -1
            if (pendingBitmap != null) {
                hasPendingBitmap = true
            } else if (uploadedBitmap != null) {
                forceReupload = true
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(0)
        surfaceHeight = height.coerceAtLeast(0)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        setupTargets(surfaceWidth, surfaceHeight)
        blurRendered = false
    }

    override fun onDrawFrame(gl: GL10?) {
        if (mainProgram == 0 || quadVbo == 0) return

        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrameNanos = now

        // Atomically consume any new bitmap handed off from UI thread
        var bitmapToUpload: Bitmap? = null
        var genIdToUpload = -1
        var needReupload = false

        synchronized(bitmapLock) {
            if (hasPendingBitmap) {
                val candidate = pendingBitmap
                val candidateGen = pendingGenerationId
                hasPendingBitmap = false
                if (candidate != null && !candidate.isRecycled &&
                    (candidate !== uploadedBitmap || candidateGen != uploadedGenerationId || forceReupload)
                ) {
                    bitmapToUpload = candidate
                    genIdToUpload = candidateGen
                    needReupload = true
                }
            } else if (forceReupload) {
                val fallback = pendingBitmap ?: uploadedBitmap
                if (fallback != null && !fallback.isRecycled) {
                    bitmapToUpload = fallback
                    genIdToUpload = fallback.generationId
                    needReupload = true
                }
            }
            forceReupload = false
        }

        val w = surfaceWidth
        val h = surfaceHeight
        if (w > 0 && h > 0) {
            if (needReupload && bitmapToUpload != null) {
                val bmp = bitmapToUpload!!
                if (!bmp.isRecycled) {
                    uploadSharpTexture(bmp)
                    synchronized(bitmapLock) {
                        uploadedBitmap = bmp
                        uploadedGenerationId = genIdToUpload
                    }
                    blurRendered = false
                }
            }
            if (!blurRendered && sharpTex != 0 && blurTex != 0 && fbo != 0 && blurProgram != 0) {
                renderBlurPass(w, h)
            }
        }

        sim.spawnRate = targetSpawnRate
        sim.update(dt)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (sharpTex == 0 || blurTex == 0) return

        GLES20.glUseProgram(mainProgram)
        bindQuad(mainPosLoc)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sharpTex)
        if (mainSharpTexLoc >= 0) GLES20.glUniform1i(mainSharpTexLoc, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTex)
        if (mainBlurTexLoc >= 0) GLES20.glUniform1i(mainBlurTexLoc, 1)

        val aspect = if (w > 0) h.toFloat() / w.toFloat() else 1f
        if (mainAspectLoc >= 0) GLES20.glUniform1f(mainAspectLoc, aspect)
        if (mainRefractionLoc >= 0) GLES20.glUniform1f(mainRefractionLoc, 0.045f)
        if (mainEdgeHighlightLoc >= 0) GLES20.glUniform1f(mainEdgeHighlightLoc, 0.25f)

        val (data, count) = sim.buildUniformData(MAX_CIRCLES)
        if (mainCirclesLoc >= 0) GLES20.glUniform4fv(mainCirclesLoc, MAX_CIRCLES, data, 0)
        if (mainCircleCountLoc >= 0) GLES20.glUniform1i(mainCircleCountLoc, count)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    // -------- setup helpers --------
    private fun cacheLocations() {
        mainPosLoc = if (mainProgram != 0) GLES20.glGetAttribLocation(mainProgram, "aPosition") else -1
        mainSharpTexLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uSharpTex") else -1
        mainBlurTexLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uBlurTex") else -1
        mainAspectLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uAspect") else -1
        mainRefractionLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uRefraction") else -1
        mainEdgeHighlightLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uEdgeHighlight") else -1
        mainCirclesLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uCircles") else -1
        mainCircleCountLoc = if (mainProgram != 0) GLES20.glGetUniformLocation(mainProgram, "uCircleCount") else -1

        blurPosLoc = if (blurProgram != 0) GLES20.glGetAttribLocation(blurProgram, "aPosition") else -1
        blurTexLoc = if (blurProgram != 0) GLES20.glGetUniformLocation(blurProgram, "uTex") else -1
        blurTexelSizeLoc = if (blurProgram != 0) GLES20.glGetUniformLocation(blurProgram, "uTexelSize") else -1
    }

    private fun setupTargets(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return

        if (blurTex != 0) {
            tempTexIds[0] = blurTex
            GLES20.glDeleteTextures(1, tempTexIds, 0)
            blurTex = 0
        }
        GLES20.glGenTextures(1, tempTexIds, 0)
        blurTex = tempTexIds[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, blurTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        if (fbo != 0) {
            tempFboIds[0] = fbo
            GLES20.glDeleteFramebuffers(1, tempFboIds, 0)
            fbo = 0
        }
        GLES20.glGenFramebuffers(1, tempFboIds, 0)
        fbo = tempFboIds[0]

        // Only re-render the blur pass on resize; avoid re-uploading sharpTex if unchanged
        synchronized(bitmapLock) {
            if (sharpTex == 0 && (pendingBitmap != null || uploadedBitmap != null)) {
                forceReupload = true
            }
        }
    }

    private fun uploadSharpTexture(bmp: Bitmap) {
        if (bmp.isRecycled) return
        if (sharpTex == 0) {
            GLES20.glGenTextures(1, tempTexIds, 0)
            sharpTex = tempTexIds[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sharpTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
    }

    // One-time blur pass: draws the sharp texture through a blur shader into blurTex via FBO.
    // Re-runs strictly when a new bitmap is uploaded or the EGL surface is resized.
    private fun renderBlurPass(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, blurTex, 0)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(blurProgram)
        bindQuad(blurPosLoc)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sharpTex)
        if (blurTexLoc >= 0) GLES20.glUniform1i(blurTexLoc, 0)
        if (blurTexelSizeLoc >= 0) GLES20.glUniform2f(blurTexelSizeLoc, 1f / w, 1f / h)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, w, h)
        blurRendered = true
    }

    private fun createFullscreenQuad(): Int {
        val verts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val bb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder())
        val fb: FloatBuffer = bb.asFloatBuffer().apply { put(verts); position(0) }
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, verts.size * 4, fb, GLES20.GL_STATIC_DRAW)
        return ids[0]
    }

    private fun bindQuad(posLocation: Int) {
        if (posLocation < 0) return
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, quadVbo)
        GLES20.glEnableVertexAttribArray(posLocation)
        GLES20.glVertexAttribPointer(posLocation, 2, GLES20.GL_FLOAT, false, 0, 0)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        if (v == 0) return 0
        val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        if (f == 0) {
            GLES20.glDeleteShader(v)
            return 0
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, v)
        GLES20.glAttachShader(program, f)
        GLES20.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDetachShader(program, v)
        GLES20.glDetachShader(program, f)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)

        if (linkStatus[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(program)}")
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] == 0) {
            Log.e(TAG, "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        private const val BLUR_FRAGMENT = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform vec2 uTexelSize;
            void main() {
                // One-time 5x5 (25-tap) box blur pass executed only on bitmap upload or resize
                vec3 sum = vec3(0.0);
                for (int x = -2; x <= 2; x++) {
                    for (int y = -2; y <= 2; y++) {
                        sum += texture2D(uTex, vUv + vec2(float(x), float(y)) * uTexelSize * 2.0).rgb;
                    }
                }
                gl_FragColor = vec4(sum / 25.0, 1.0);
            }
        """
    }
}
