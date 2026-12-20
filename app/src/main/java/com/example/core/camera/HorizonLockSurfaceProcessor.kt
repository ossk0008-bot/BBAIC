package com.example.core.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Samsung Super Steady / GoPro-style real-time Horizontal Lock stabilization processor.
 *
 * Key fix over naive UV rotation:
 * - Rotates vertices in **isotropic, aspect-corrected NDC space** (`uMvpMatrix`):
 *     (x, y) -> (x * aspect, y) -> rotate(-roll) -> scale(zoomFactor) -> (x' / aspect, y')
 *   so non-square frames (16:9, 4:3, 9:16) NEVER stretch, skew, or distort while tilted!
 * - Keeps CameraX's `SurfaceOutput.updateTransformMatrix(...)` isolated inside `uTexMatrix`
 *   so sensor orientation and front/rear mirroring always stay exact.
 * - Includes EGL_RECORDABLE_ANDROID fallback and shader link verification.
 */
class HorizonLockSurfaceProcessor(
    private val maxCorrectionDegrees: Float = MAX_LOCK_DEGREES
) : SurfaceProcessor, SurfaceTexture.OnFrameAvailableListener {

    private val glThread = HandlerThread("BBAIC_HorizonLockGL").apply { start() }
    private val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = Executor { command ->
        if (!released.get()) {
            glHandler.post(command)
        }
    }

    private val released = AtomicBoolean(false)
    private val currentRollDeg = AtomicReference(0f)
    private val smoothedRenderRoll = AtomicReference(0f)
    private val enabled = AtomicBoolean(true)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var eglPbufferSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var oesTextureId = -1
    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null

    private val outputSurfaces = mutableMapOf<SurfaceOutput, Pair<Surface, EGLSurface>>()
    private val stMatrix = FloatArray(16)
    private val texMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var aPositionLoc = 0
    private var aTexCoordLoc = 0
    private var uMvpMatrixLoc = 0
    private var uTexMatrixLoc = 0

    private val vertexBuffer: FloatBuffer = createFloatBuffer(
        floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )
    )
    private val texCoordBuffer: FloatBuffer = createFloatBuffer(
        floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
    )

    fun updateRollDegrees(rollDegrees: Float) {
        currentRollDeg.set(rollDegrees.coerceIn(-maxCorrectionDegrees, maxCorrectionDegrees))
    }

    fun setLockEnabled(isEnabled: Boolean) {
        enabled.set(isEnabled)
    }

    fun createCameraEffect(
        targetPreviewOnly: Boolean = false,
        onError: (Throwable) -> Unit
    ): CameraEffect {
        val targets = if (targetPreviewOnly) {
            CameraEffect.PREVIEW
        } else {
            CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE
        }
        return object : CameraEffect(
            targets,
            glExecutor,
            this,
            { err -> onError(err) }
        ) {}
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (released.get()) {
            request.willNotProvideSurface()
            return
        }
        try {
            ensureGlInitialized()
            val resolution: Size = request.resolution
            val st = SurfaceTexture(oesTextureId).apply {
                setDefaultBufferSize(resolution.width, resolution.height)
                setOnFrameAvailableListener(this@HorizonLockSurfaceProcessor, glHandler)
            }
            val surface = Surface(st)
            inputSurfaceTexture = st
            inputSurface = surface

            request.provideSurface(surface, glExecutor) {
                st.setOnFrameAvailableListener(null)
                st.release()
                surface.release()
                if (inputSurfaceTexture === st) inputSurfaceTexture = null
                if (inputSurface === surface) inputSurface = null
            }
        } catch (_: Exception) {
            request.willNotProvideSurface()
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (released.get()) {
            surfaceOutput.close()
            return
        }
        try {
            ensureGlInitialized()
            val surface = surfaceOutput.getSurface(glExecutor) {
                closeOutput(surfaceOutput)
            }
            val attribs = intArrayOf(EGL14.EGL_NONE)
            val eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, attribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                surfaceOutput.close()
                return
            }
            outputSurfaces[surfaceOutput] = surface to eglSurface
        } catch (_: Exception) {
            surfaceOutput.close()
        }
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture) {
        if (released.get()) return
        try {
            ensureGlInitialized()
            if (program == 0) return
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(stMatrix)
            val timestampNs = surfaceTexture.timestamp

            // Smooth velocity-aware per-frame interpolation (buttery gimbal feel)
            val targetRoll = if (enabled.get()) currentRollDeg.get() else 0f
            val prevRoll = smoothedRenderRoll.get()
            val delta = targetRoll - prevRoll
            val lerp = when {
                abs(delta) > 8f -> 0.42f
                abs(delta) > 1.5f -> 0.28f
                else -> 0.16f
            }
            val roll = prevRoll + delta * lerp
            smoothedRenderRoll.set(roll)

            for ((out, pair) in outputSurfaces) {
                val eglSurface = pair.second
                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) continue

                val size = out.size
                val w = size.width.coerceAtLeast(1)
                val h = size.height.coerceAtLeast(1)
                GLES20.glViewport(0, 0, w, h)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                out.updateTransformMatrix(texMatrix, stMatrix)

                val aspect = w.toFloat() / h.toFloat()
                val zoomScale = if (enabled.get()) {
                    computeHorizonZoomFactor(abs(roll), aspect)
                } else {
                    1f
                }

                buildAspectCorrectedHorizonMatrix(
                    outMatrix = mvpMatrix,
                    rollDegrees = roll,
                    aspectRatio = aspect,
                    zoomFactor = zoomScale
                )

                GLES20.glUseProgram(program)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

                GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
                GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
                GLES20.glEnableVertexAttribArray(aPositionLoc)
                GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
                GLES20.glEnableVertexAttribArray(aTexCoordLoc)
                GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, timestampNs)
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            }
        } catch (_: Exception) {
            // Skip dropped frame safely without interrupting preview/recording
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        glHandler.post {
            outputSurfaces.keys.toList().forEach { closeOutput(it) }
            inputSurfaceTexture?.release()
            inputSurfaceTexture = null
            inputSurface?.release()
            inputSurface = null
            if (oesTextureId != -1) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                oesTextureId = -1
            }
            if (program != 0) {
                GLES20.glDeleteProgram(program)
                program = 0
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglPbufferSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglPbufferSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
                eglDisplay = EGL14.EGL_NO_DISPLAY
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            glThread.quitSafely()
        }
    }

    private fun closeOutput(out: SurfaceOutput) {
        val pair = outputSurfaces.remove(out)
        if (pair != null && eglDisplay != EGL14.EGL_NO_DISPLAY) {
            runCatching { EGL14.eglDestroySurface(eglDisplay, pair.second) }
        }
        runCatching { out.close() }
    }

    private fun ensureGlInitialized() {
        if (eglContext != EGL14.EGL_NO_CONTEXT) return

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize failed" }

        val recordableAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            // EGL_RECORDABLE_ANDROID (0x3142) avoids InlinedApi warning below API 26
            0x3142, 1,
            EGL14.EGL_NONE
        )
        val fallbackAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val chosePrimary = EGL14.eglChooseConfig(eglDisplay, recordableAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0
        if (!chosePrimary) {
            check(EGL14.eglChooseConfig(eglDisplay, fallbackAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
                "No compatible EGLConfig found"
            }
        }
        eglConfig = configs[0]

        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

        val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        eglPbufferSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufferAttribs, 0)
        check(EGL14.eglMakeCurrent(eglDisplay, eglPbufferSurface, eglPbufferSurface, eglContext)) {
            "eglMakeCurrent failed"
        }

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        oesTextureId = texIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val createdProgram = GLES20.glCreateProgram()
        GLES20.glAttachShader(createdProgram, vs)
        GLES20.glAttachShader(createdProgram, fs)
        GLES20.glLinkProgram(createdProgram)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(createdProgram, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(createdProgram)
            error("HorizonLock GL shader link failed")
        }
        program = createdProgram

        aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
        uMvpMatrixLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix")
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] != 0) { "GL shader compile failed" }
        return shader
    }

    private fun createFloatBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }

    companion object {
        const val MAX_LOCK_DEGREES = 35f

        /**
         * Pure math: minimum zoom-in factor required to guarantee zero black corner triangles
         * when counter-rotating a frame of [aspectRatio] (width/height) by [rollDegrees].
         */
        fun computeHorizonZoomFactor(rollDegrees: Float, aspectRatio: Float = 16f / 9f): Float {
            val clamped = abs(rollDegrees).coerceIn(0f, 45f)
            if (clamped < 0.05f) return 1f
            val rad = Math.toRadians(clamped.toDouble())
            val c = abs(cos(rad))
            val s = abs(sin(rad))
            val a = aspectRatio.coerceAtLeast(0.5f).toDouble()
            val scaleX = c + s * a
            val scaleY = c + s / a
            return maxOf(scaleX, scaleY).toFloat().coerceIn(1f, 2.2f)
        }

        /**
         * Builds an isotropic, aspect-corrected NDC transformation matrix for real-time
         * Horizon Lock stabilization. Rotating in `(x * aspect, y)` preserves exact square
         * geometry so video NEVER stretches or skews when the phone tilts.
         */
        fun buildAspectCorrectedHorizonMatrix(
            outMatrix: FloatArray,
            rollDegrees: Float,
            aspectRatio: Float,
            zoomFactor: Float
        ) {
            val safeAspect = aspectRatio.coerceAtLeast(0.25f)
            Matrix.setIdentityM(outMatrix, 0)
            Matrix.scaleM(outMatrix, 0, 1f / safeAspect, 1f, 1f)
            Matrix.scaleM(outMatrix, 0, zoomFactor, zoomFactor, 1f)
            Matrix.rotateM(outMatrix, 0, -rollDegrees, 0f, 0f, 1f)
            Matrix.scaleM(outMatrix, 0, safeAspect, 1f, 1f)
        }

        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uTexMatrix;
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """
    }
}
