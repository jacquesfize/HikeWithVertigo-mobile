package io.github.jacquesfize.hikewithvertigo.render

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLSurfaceView
import android.view.Choreographer
import java.nio.ByteBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What a 3D view does with its stage. All called on the main thread. */
internal interface Scene {
    /** Before each drawing; true asks for another one. [dt] in seconds. */
    fun onFrame(dt: Double): Boolean
    fun frame(): Frame?
    fun onResize(width: Int, height: Int)
    fun onFailure()
    /** The graphics context was lost, and this picture with it. */
    fun onPictureLost(image: MapImage)
}

/**
 * Surface and drawing on demand, shared by the overview and the walk: call [invalidate3d] after a change.
 * At rest nothing runs.
 */
@SuppressLint("ViewConstructor")
internal class Stage(context: Context, private val scene: Scene, /** Shown over the surface of another stage. */ above: Boolean = false) : GLSurfaceView(context), Choreographer.FrameCallback {
    private val renderer = GlRenderer(
        onFailure = { post { scene.onFailure() } },
        onPictureLost = { image -> post { scene.onPictureLost(image) } },
    )
    val drawn get() = renderer.drawn
    /** Meshes kept, to check that a closed view keeps none. */
    val holds get() = renderer.holds
    private var scheduled = false
    private var shown = false
    private var dirty = true
    private var last = 0L
    /** Copy to take of the next frame. */
    private var wanted: ((ByteBuffer, Int, Int) -> Unit)? = null

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(Chooser)
        // Without this, each trip to another app would load every picture again
        preserveEGLContextOnPause = true
        // Two surfaces of one window have no order of their own
        if (above) setZOrderMediaOverlay(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun invalidate3d() {
        dirty = true
        schedule()
    }

    private fun schedule() {
        if (scheduled || !shown || !isAttachedToWindow || width == 0) return
        scheduled = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(now: Long) {
        scheduled = false
        if (!shown || !isAttachedToWindow) return
        // A pause must not turn into a jump
        val dt = if (last == 0L) 1 / 60.0 else ((now - last) / 1e9).coerceIn(0.0, 0.05)
        dirty = false
        val more = scene.onFrame(dt)
        renderer.frame = scene.frame()
        wanted?.let { renderer.capture = it }
        wanted = null
        requestRender()
        last = if (more || dirty) now else 0
        if (more) dirty = true
        if (dirty) schedule()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        last = 0
        if (isVisible) invalidate3d()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            scene.onResize(w, h)
            invalidate3d()
        }
    }

    override fun onDetachedFromWindow() {
        // The graphics thread ends here, and everything it uploaded goes with its context
        super.onDetachedFromWindow()
        Choreographer.getInstance().removeFrameCallback(this)
        scheduled = false
        renderer.frame = null
        renderer.capture = null
        wanted = null
        renderer.forget()
    }

    /** Null when the view is not on screen. */
    suspend fun capture(): Bitmap? {
        if (!shown || !isAttachedToWindow) return null
        val result = CompletableDeferred<Bitmap?>()
        wanted = { pixels, w, h ->
            result.complete(runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(pixels) } }.getOrNull())
        }
        invalidate3d()
        val upsideDown = withTimeoutOrNull(3000) { result.await() } ?: return null
        return withContext(Dispatchers.Default) {
            // OpenGL counts rows from the bottom
            val flip = android.graphics.Matrix().apply { setScale(1f, -1f) }
            Bitmap.createBitmap(upsideDown, 0, 0, upsideDown.width, upsideDown.height, flip, false).also { upsideDown.recycle() }
        }
    }

    companion object {
        /** Without OpenGL ES 3, creating the surface would crash the app. */
        fun supported(context: Context) =
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).deviceConfigurationInfo.reqGlEsVersion >= 0x30000
    }

    /** Smooth borders when the graphics card allows it. */
    private object Chooser : EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            for ((samples, depth) in listOf(4 to 24, 0 to 24, 0 to 16)) {
                val wanted = intArrayOf(
                    EGL10.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL10.EGL_SURFACE_TYPE, EGL10.EGL_WINDOW_BIT,
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, depth,
                    EGL10.EGL_STENCIL_SIZE, 8, EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples, EGL14.EGL_NONE,
                )
                val count = IntArray(1)
                if (!egl.eglChooseConfig(display, wanted, null, 0, count) || count[0] == 0) continue
                val configs = arrayOfNulls<EGLConfig>(count[0])
                egl.eglChooseConfig(display, wanted, configs, count[0], count)
                val value = IntArray(1)
                fun EGLConfig.read(attribute: Int) = if (egl.eglGetConfigAttrib(display, this, attribute, value)) value[0] else 0
                // Asking for 8 bits also returns 10-bit formats, which some screens show with wrong colours
                return configs.filterNotNull().filter { it.read(EGL10.EGL_RED_SIZE) == 8 }.minByOrNull { it.read(EGL10.EGL_ALPHA_SIZE) } ?: continue
            }
            throw IllegalArgumentException("No usable graphics format")
        }
    }
}
