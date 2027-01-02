package io.github.jacquesfize.hikewithvertigo.render

import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_COLORS
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_WIDTH
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

private const val TAG = "GlRenderer"
/** Core width of the trail at level 0, dp. */
private const val WIDTH = 3.2f
/** Added by the white casing and by the dark outline of the selected section. */
private const val CASING = 3f
private const val OUTLINE = 6.5f
private const val INK = 0xFF12343BL
private const val WHITE = 0xFFFFFFFFL
internal const val MIST = 0xFFD6E4EAL
/** Altitudes already drawn are kept for the next moves, up to this many pictures. */
private const val MAX_PICTURES = 120
// GL_EXT_texture_filter_anisotropic is not in the Android constants
private const val MAX_ANISOTROPY = 0x84FF
private const val ANISOTROPY = 0x84FE
/** Beyond this distance plants get their simple shape, metres. */
private const val PLANT_NEAR = 160.0
/** Their facets need stronger light than the ground, whose map has shadows of its own. */
private const val PLANT_RELIEF = 0.7f

/** Draws the newest [frame]. Everything here runs on the graphics thread, except [frame] and [capture]. */
internal class GlRenderer(
    /** Called on the graphics thread, once: nothing more will be drawn. */
    private val onFailure: () -> Unit,
    /** The context was lost with a picture whose bitmap is gone. Graphics thread. */
    private val onPictureLost: (MapImage) -> Unit,
) : GLSurfaceView.Renderer {
    @Volatile var frame: Frame? = null
    /** Takes a copy of the next drawing. */
    @Volatile var capture: ((ByteBuffer, Int, Int) -> Unit)? = null
    /** Pictures drawn so far, to check that nothing is drawn at rest. */
    @Volatile var drawn = 0
        private set

    private val programs = mutableMapOf<String, Program>()
    private val meshes = IdentityHashMap<MeshData, IntArray>()
    private val lines = IdentityHashMap<TrailGeometry, IntArray>()
    private val maps = IdentityHashMap<MapImage, Int>()
    private val plants = IdentityHashMap<PlantField, Int>()
    private val pictures = mutableMapOf<String, Int>()
    private var emptyArray = 0
    private var grain = 0
    private var width = 1
    private var height = 1
    private var maxTexture = 2048
    private var anisotropy = 0f
    private var failed = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A new context: whatever was in the old one is gone
        forget()
        failed = false
        val number = IntArray(1)
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, number, 0)
        maxTexture = number[0]
        anisotropy = if ("GL_EXT_texture_filter_anisotropic" in glGetString(GL_EXTENSIONS).orEmpty()) {
            FloatArray(1).also { glGetFloatv(MAX_ANISOTROPY, it, 0) }[0].coerceIn(1f, 8f)
        } else 0f
        glGenVertexArrays(1, number, 0)
        emptyArray = number[0]
    }

    /** Also called on the main thread once the graphics thread has ended: others may hold a closed view for long. */
    fun forget() {
        programs.clear()
        meshes.clear()
        lines.clear()
        maps.clear()
        plants.clear()
        pictures.clear()
        grain = 0
    }

    internal val holds get() = meshes.size + plants.size

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = max(1, width)
        this.height = max(1, height)
        glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val mist = rgb(MIST)
        glClearColor(mist[0], mist[1], mist[2], 1f)
        glDepthMask(true)
        glStencilMask(0xFF)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT or GL_STENCIL_BUFFER_BIT)
        // Read before the frame, and set after it: a copy never shows an older frame than the one it was asked with
        val copy = capture
        val f = frame
        if (failed) return
        try {
            if (f != null) draw(f)
            sweep(f)
            drawn++
            val error = glGetError()
            if (error != GL_NO_ERROR) Log.e(TAG, "GL error 0x${error.toString(16)}")
            copy?.let {
                capture = null
                val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
                glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                it(pixels, width, height)
            }
        } catch (e: RuntimeException) {
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }
    }

    private fun fail(e: Throwable) {
        Log.e(TAG, "Drawing failed", e)
        failed = true
        onFailure()
    }

    private fun draw(f: Frame) {
        val projection = f.camera.projectionMatrix()
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glDisable(GL_BLEND)
        glDisable(GL_STENCIL_TEST)
        for (t in f.terrains) drawTerrain(f, t, projection)
        f.models?.let { drawColors(f, it, projection) }
        drawEquipment(f, projection)
        f.plants?.takeIf { !it.behindTrail }?.let { drawPlants(f, it, projection) }
        // From here nothing writes depth: the order alone decides what is on top
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        f.band?.let { drawColors(f, it, projection, "FLAT") }
        f.trail?.let { drawTrail(f, it, projection) }
        val last = f.plants?.takeIf { it.behindTrail }
        if (last != null) keepPainted()
        f.ring?.let { drawRing(f, it, projection) }
        drawSprites(f, projection)
        if (last != null) {
            // Drawn last but only around the trail: it is hidden by hills as usual, and never by trees
            glStencilFunc(GL_EQUAL, 0, 0xFF)
            glStencilOp(GL_KEEP, GL_KEEP, GL_KEEP)
            glDepthMask(true)
            glDisable(GL_BLEND)
            drawPlants(f, last, projection)
            glDisable(GL_STENCIL_TEST)
            glEnable(GL_BLEND)
            glDepthMask(false)
        }
        drawOverlays(f.overlays)
        glDepthMask(true)
        glBindVertexArray(0)
    }

    /** Marks every pixel painted from here on. */
    private fun keepPainted() {
        glEnable(GL_STENCIL_TEST)
        glStencilFunc(GL_ALWAYS, 1, 0xFF)
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE)
    }

    private fun drawPlants(f: Frame, layer: PlantLayer, projection: FloatArray) {
        val field = layer.field
        val p = program("plant", PLANT_VERTEX, COLOR_FRAGMENT)
        glUseProgram(p.id)
        glUniformMatrix4fv(p["uView"], 1, false, f.camera.viewMatrix(field.origin), 0)
        glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
        glUniform3fv(p["uColors"], PLANT_COLORS.size, PLANT_COLORS.flatMap { rgb(it).asList() }.toFloatArray(), 0)
        glUniform1f(p["uGrowth"], layer.growth)
        glUniform1f(p["uRelief"], PLANT_RELIEF)
        glUniform2f(p["uFog"], f.fogFrom.toFloat(), f.fogTo.toFloat())
        glUniform3fv(p["uMist"], 1, rgb(MIST), 0)
        val places = plants.getOrPut(field) {
            IntArray(1).also { glGenBuffers(1, it, 0) }[0].also { upload(GL_ARRAY_BUFFER, it, field.places, field.places.limit()) }
        }
        val from = f.camera.position - field.origin
        for ((kind, squares) in field.squares) {
            val (fine, simple) = PLANT_SHAPES.getValue(kind)
            for (square in f.camera.sees(squares, field.origin)) {
                val near = ((square.low + square.high) * 0.5 - from).length < PLANT_NEAR
                val shape = if (near) fine else simple
                glBindVertexArray(meshArray(shape))
                glBindBuffer(GL_ARRAY_BUFFER, places)
                // OpenGL ES 3.0 cannot start at a given instance: the pointers move instead
                for (i in 0..1) {
                    glEnableVertexAttribArray(2 + i)
                    glVertexAttribDivisor(2 + i, 1)
                    glVertexAttribPointer(2 + i, 3, GL_FLOAT, false, PlantField.STRIDE, square.first * PlantField.STRIDE + i * 12)
                }
                glDrawElementsInstanced(GL_TRIANGLES, shape.indices.limit(), GL_UNSIGNED_INT, 0, square.count)
            }
        }
    }

    private fun drawTerrain(f: Frame, t: TerrainLayer, projection: FloatArray) {
        val mesh = t.mesh
        val view = f.camera.viewMatrix(mesh.origin)
        val map = t.image?.let(::mapTexture)
        val sharp = if (map != null) t.close?.let { mapTexture(it.image) } else null
        val b = mesh.bounds

        fun use(vararg variants: String): Program {
            val p = program("terrain" + variants.joinToString(""), TERRAIN_VERTEX, TERRAIN_FRAGMENT, variants)
            glUseProgram(p.id)
            glUniformMatrix4fv(p["uView"], 1, false, view, 0)
            glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
            glUniform2f(p["uSize"], (b.maxX - b.minX).toFloat(), (b.maxY - b.minY).toFloat())
            glUniform2f(p["uFog"], f.fogFrom.toFloat(), f.fogTo.toFloat())
            glUniform3fv(p["uMist"], 1, rgb(MIST), 0)
            return p
        }

        val p = use(*listOfNotNull(
            "MAP".takeIf { map != null }, "CLOSE".takeIf { sharp != null }, "GRAIN".takeIf { map != null && f.grain }, "CUT".takeIf { t.hole != null },
        ).toTypedArray())
        if (map != null) {
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, map)
            glUniform1i(p["uMap"], 0)
        }
        if (sharp != null) t.close?.bounds?.let {
            glActiveTexture(GL_TEXTURE1)
            glBindTexture(GL_TEXTURE_2D, sharp)
            glUniform1i(p["uSharp"], 1)
            val o = mesh.origin
            glUniform4f(
                p["uSharpArea"], (it.minX - o.x).toFloat(), (-it.maxY - o.z).toFloat(), (it.maxX - it.minX).toFloat(), (it.maxY - it.minY).toFloat(),
            )
        }
        if (map != null && f.grain) {
            glActiveTexture(GL_TEXTURE2)
            if (grain == 0) grain = grainTexture()
            glBindTexture(GL_TEXTURE_2D, grain)
            glUniform1i(p["uGrain"], 2)
            val o = mesh.origin
            // Only the remainder: large numbers would lose the centimetres
            glUniform3f(p["uWorld"], o.x.mod(GRAIN_PERIOD).toFloat(), o.y.toFloat(), o.z.mod(GRAIN_PERIOD).toFloat())
        }
        // Where the pictures are uploaded
        glActiveTexture(GL_TEXTURE0)
        t.hole?.let {
            val o = mesh.origin
            glUniform4f(
                p["uHole"], (it.minX - o.x).toFloat(), (-it.maxY - o.z).toFloat(), (it.maxX - o.x).toFloat(), (-it.minY - o.z).toFloat(),
            )
        }
        glUniform2f(p["uHeights"], mesh.minHeight, 1 / max(mesh.maxHeight - mesh.minHeight, 1f))
        glUniform1f(p["uRelief"], t.relief)
        glUniform1f(p["uContours"], f.contours)
        drawMesh(mesh.ground, f.camera.sees(mesh.ground.parts, mesh.origin))
        mesh.wall?.let {
            use("WALL")
            drawMesh(it)
        }
    }

    /** Its vertex array, uploaded the first time. */
    private fun meshArray(mesh: MeshData): Int = meshes.getOrPut(mesh) {
        val ids = newArray(2)
        upload(GL_ARRAY_BUFFER, ids[1], mesh.vertices, mesh.vertices.limit())
        upload(GL_ELEMENT_ARRAY_BUFFER, ids[2], mesh.indices, mesh.indices.limit() * 4)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, MeshData.STRIDE, 0)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 4, GL_SHORT, true, MeshData.STRIDE, 12)
        ids
    }[0]

    /** [parts]: the only ones to draw, or null for all. */
    private fun drawMesh(mesh: MeshData, parts: List<MeshPart>? = null) {
        glBindVertexArray(meshArray(mesh))
        // 32-bit: a grid of 340 x 340 has more corners than 16 bits can number
        if (parts == null) glDrawElements(GL_TRIANGLES, mesh.indices.limit(), GL_UNSIGNED_INT, 0)
        else for (p in parts) glDrawElements(GL_TRIANGLES, p.count, GL_UNSIGNED_INT, p.first * 4)
    }

    private fun drawColors(f: Frame, layer: ColorLayer, projection: FloatArray, vararg variants: String) {
        if (layer.mesh.indices.limit() == 0) return
        val p = program("color" + variants.joinToString(""), COLOR_VERTEX, COLOR_FRAGMENT, variants)
        glUseProgram(p.id)
        glUniformMatrix4fv(p["uView"], 1, false, f.camera.viewMatrix(layer.origin), 0)
        glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
        glUniform3fv(p["uColors"], layer.colors.size, layer.colors.flatMap { rgb(it).asList() }.toFloatArray(), 0)
        glUniform1f(p["uRelief"], layer.relief)
        glUniform2f(p["uFog"], f.fogFrom.toFloat(), f.fogTo.toFloat())
        glUniform3fv(p["uMist"], 1, rgb(MIST), 0)
        drawMesh(layer.mesh)
    }

    /**
     * Models hide each other and are hidden by the terrain as usual; then their depth is wiped where they are seen,
     * so that the trail, drawn later, passes over them.
     */
    private fun drawEquipment(f: Frame, projection: FloatArray) {
        if (f.equipment.isEmpty()) return
        val p = program("colorPLACED", COLOR_VERTEX, COLOR_FRAGMENT, arrayOf("PLACED"))
        glUseProgram(p.id)
        glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
        glUniform3fv(p["uColors"], MODEL_COLORS.size, MODEL_COLORS.flatMap { rgb(it).asList() }.toFloatArray(), 0)
        glUniform1f(p["uRelief"], f.equipmentRelief)
        glUniform2f(p["uFog"], f.fogFrom.toFloat(), f.fogTo.toFloat())
        glUniform3fv(p["uMist"], 1, rgb(MIST), 0)
        val view = FloatArray(16)
        fun drawAll() {
            for (m in f.equipment) {
                val place = FloatArray(16)
                val normals = FloatArray(9)
                for (i in 0..2) {
                    m.axes[i].let { place[i * 4] = it.x.toFloat(); place[i * 4 + 1] = it.y.toFloat(); place[i * 4 + 2] = it.z.toFloat() }
                    m.normals[i].let { normals[i * 3] = it.x.toFloat(); normals[i * 3 + 1] = it.y.toFloat(); normals[i * 3 + 2] = it.z.toFloat() }
                }
                place[15] = 1f
                Matrix.multiplyMM(view, 0, f.camera.viewMatrix(m.position), 0, place, 0)
                glUniformMatrix4fv(p["uView"], 1, false, view, 0)
                glUniformMatrix3fv(p["uNormals"], 1, false, normals, 0)
                drawMesh(m.mesh)
            }
        }
        glEnable(GL_STENCIL_TEST)
        glStencilFunc(GL_ALWAYS, 1, 0xFF)
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE)
        drawAll()
        // The farthest depth. The marks stay: with this depth nothing counts as hidden, and trees must not cover the models
        glStencilFunc(GL_EQUAL, 1, 0xFF)
        glStencilOp(GL_KEEP, GL_KEEP, GL_KEEP)
        glColorMask(false, false, false, false)
        glDepthFunc(GL_ALWAYS)
        glDepthRangef(1f, 1f)
        drawAll()
        glDepthRangef(0f, 1f)
        glDepthFunc(GL_LEQUAL)
        glColorMask(true, true, true, true)
        glDisable(GL_STENCIL_TEST)
    }

    private fun drawOverlays(overlays: List<Overlay>) {
        if (overlays.isEmpty()) return
        val p = program("overlay", OVERLAY_VERTEX, OVERLAY_FRAGMENT)
        glUseProgram(p.id)
        glDisable(GL_DEPTH_TEST)
        // A few points that change with each move: sent directly, which only the default vertex array allows
        glBindVertexArray(0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glEnableVertexAttribArray(0)
        for (o in overlays) {
            val c = rgb(o.color)
            glUniform4f(p["uColor"], c[0], c[1], c[2], 1f)
            val points = ByteBuffer.allocateDirect(o.points.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(o.points).flip()
            glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, points)
            glDrawArrays(GL_TRIANGLE_FAN, 0, o.points.size / 2)
        }
        glDisableVertexAttribArray(0)
        glEnable(GL_DEPTH_TEST)
    }

    private fun drawTrail(f: Frame, trail: TrailLayer, projection: FloatArray) {
        val g = trail.geometry
        if (g.pieces.limit() == 0) return
        val p = useLine(f, g, projection)

        fun draw(run: Run, width: Float, color: Long, alpha: Float = 1f) = drawRun(f, p, run, width, color, alpha)
        fun width(level: Int) = WIDTH * LEVEL_WIDTH[level].toFloat()

        // Faint where the terrain hides it. The stencil paints each pixel once, or the joints would show as darker beads
        glDepthFunc(GL_GREATER)
        glEnable(GL_STENCIL_TEST)
        glStencilFunc(GL_EQUAL, 0, 0xFF)
        glStencilOp(GL_KEEP, GL_KEEP, GL_INCR)
        glUniform1f(p["uOnce"], 1f)
        for (r in trail.runs.sortedByDescending { it.level }) draw(r, width(r.level), LEVEL_COLORS[r.level], 0.35f)
        glDisable(GL_STENCIL_TEST)
        glDepthFunc(GL_LEQUAL)
        glUniform1f(p["uOnce"], 0f)
        if (f.plants?.behindTrail == true) keepPainted()

        trail.outlined?.let { draw(it, width(4) + OUTLINE, INK) }
        for (r in trail.runs) draw(r, width(r.level) + CASING, WHITE)
        // The hardest last: where the trail crosses itself, it must never look easier than it is
        for (r in trail.runs.sortedBy { it.level }) draw(r, width(r.level), LEVEL_COLORS[r.level])
    }

    /** Prepares the drawing of a line, by pieces. */
    private fun useLine(f: Frame, g: TrailGeometry, projection: FloatArray): Program {
        val p = program("line", LINE_VERTEX, LINE_FRAGMENT)
        glUseProgram(p.id)
        glUniformMatrix4fv(p["uView"], 1, false, f.camera.viewMatrix(g.origin), 0)
        glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
        glUniform2f(p["uViewport"], width.toFloat(), height.toFloat())
        glUniform1f(p["uNear"], f.camera.near.toFloat())
        val ids = lines.getOrPut(g) {
            newArray(1).also {
                upload(GL_ARRAY_BUFFER, it[1], g.pieces, g.pieces.limit() * 4)
                for (i in 0..1) {
                    glEnableVertexAttribArray(i)
                    glVertexAttribDivisor(i, 1)
                }
            }
        }
        glBindVertexArray(ids[0])
        glBindBuffer(GL_ARRAY_BUFFER, ids[1])
        return p
    }

    private fun drawRun(f: Frame, p: Program, run: Run, width: Float, color: Long, alpha: Float = 1f) {
        glUniform1f(p["uWidth"], width * f.density)
        val c = rgb(color)
        glUniform4f(p["uColor"], c[0], c[1], c[2], alpha)
        // OpenGL ES 3.0 cannot start at a given instance: the pointers move instead
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 24, run.first * 24)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 24, run.first * 24 + 12)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, run.count)
    }

    private fun drawRing(f: Frame, ring: RingLayer, projection: FloatArray) {
        val p = useLine(f, ring.geometry, projection)
        val all = Run(0, ring.geometry.starts.last(), 0)
        glUniform1f(p["uOnce"], 0f)
        drawRun(f, p, all, 4f, WHITE)
        drawRun(f, p, all, 2f, ring.color)
    }

    private fun drawSprites(f: Frame, projection: FloatArray) {
        if (f.sprites.isEmpty()) return
        val p = program("sprite", SPRITE_VERTEX, SPRITE_FRAGMENT)
        glUseProgram(p.id)
        glBindVertexArray(emptyArray)
        glUniformMatrix4fv(p["uProjection"], 1, false, projection, 0)
        glUniform2f(p["uViewport"], width.toFloat(), height.toFloat())
        glUniform1i(p["uPicture"], 0)
        glActiveTexture(GL_TEXTURE0)
        for (s in f.sprites) {
            glBindTexture(GL_TEXTURE_2D, pictures.getOrPut(s.picture) { Pictures.draw(s.picture).let { b -> texture(b).also { b.recycle() } } })
            // Each stands at the origin of its own matrix, which keeps the numbers small
            glUniformMatrix4fv(p["uView"], 1, false, f.camera.viewMatrix(s.position), 0)
            glUniform3f(p["uPosition"], 0f, 0f, 0f)
            glUniform4f(p["uBox"], s.width, s.height, 0f, s.shiftY)
            glUniform1f(p["uTurn"], s.turn)
            if (s.hidden == Hidden.FAINT) {
                glDepthFunc(GL_GREATER)
                glUniform1f(p["uAlpha"], 0.35f)
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            }
            glDepthFunc(if (s.hidden == Hidden.SHOWN) GL_ALWAYS else GL_LEQUAL)
            glUniform1f(p["uAlpha"], 1f)
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        }
        glDepthFunc(GL_LEQUAL)
    }

    /** Frees what the newest frame no longer holds. */
    private fun sweep(f: Frame?) {
        val terrains = f?.terrains.orEmpty()
        fun free(ids: IntArray) {
            glDeleteVertexArrays(1, ids, 0)
            glDeleteBuffers(ids.size - 1, ids, 1)
        }
        meshes.entries.removeIf { (mesh, ids) ->
            val shape = f?.plants != null && PLANT_SHAPES.values.any { (fine, simple) -> fine === mesh || simple === mesh }
            val used = shape || f?.models?.mesh === mesh || f?.band?.mesh === mesh || f?.equipment.orEmpty().any { it.mesh === mesh } || terrains.any { it.mesh.ground === mesh || it.mesh.wall === mesh }
            (!used).also { if (it) free(ids) }
        }
        lines.entries.removeIf { (line, ids) -> (f?.trail?.geometry !== line && f?.ring?.geometry !== line).also { if (it) free(ids) } }
        maps.entries.removeIf { (image, id) ->
            terrains.none { it.image === image || it.close?.image === image }.also { if (it) glDeleteTextures(1, intArrayOf(id), 0) }
        }
        plants.entries.removeIf { (field, id) -> (f?.plants?.field !== field).also { if (it) glDeleteBuffers(1, intArrayOf(id), 0) } }
        if (pictures.size > MAX_PICTURES) {
            val used = f?.sprites.orEmpty().mapTo(mutableSetOf()) { it.picture }
            pictures.entries.removeIf { (name, id) -> (name !in used).also { if (it) glDeleteTextures(1, intArrayOf(id), 0) } }
        }
    }

    /** Null when the picture was lost with an earlier context: heights are shown until it is loaded again. */
    private fun mapTexture(image: MapImage): Int? = maps[image] ?: run {
        val bitmap = image.take()
        if (bitmap == null) {
            onPictureLost(image)
            return null
        }
        val ready = fit(bitmap)
        texture(ready).also {
            if (anisotropy > 1) glTexParameterf(GL_TEXTURE_2D, ANISOTROPY, anisotropy)
            maps[image] = it
            ready.recycle()
        }
    }

    /** The upload takes plain bitmaps only, within the limits of the graphics card. */
    private fun fit(bitmap: Bitmap): Bitmap {
        var b = bitmap
        if (b.config != Bitmap.Config.ARGB_8888) b = b.copy(Bitmap.Config.ARGB_8888, false).also { bitmap.recycle() }
        val k = maxTexture.toFloat() / max(b.width, b.height)
        if (k >= 1) return b
        return Bitmap.createScaledBitmap(b, max(1, (b.width * k).toInt()), max(1, (b.height * k).toInt()), true).also { b.recycle() }
    }

    private fun texture(bitmap: Bitmap): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glBindTexture(GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return id[0]
    }

    private fun grainTexture(): Int {
        val id = IntArray(1)
        glGenTextures(1, id, 0)
        glBindTexture(GL_TEXTURE_2D, id[0])
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, GRAIN_PIXELS, GRAIN_PIXELS, 0, GL_RED, GL_UNSIGNED_BYTE, grainPicture())
        // Far away it comes down to its average, which changes nothing: no flicker
        glGenerateMipmap(GL_TEXTURE_2D)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        if (anisotropy > 1) glTexParameterf(GL_TEXTURE_2D, ANISOTROPY, anisotropy)
        return id[0]
    }

    /** A vertex array, bound, then its buffers. */
    private fun newArray(buffers: Int) = IntArray(buffers + 1).also {
        glGenVertexArrays(1, it, 0)
        glGenBuffers(buffers, it, 1)
        glBindVertexArray(it[0])
    }

    private fun upload(target: Int, id: Int, data: Buffer, bytes: Int) {
        glBindBuffer(target, id)
        glBufferData(target, bytes, data.rewind(), GL_STATIC_DRAW)
    }

    private fun program(name: String, vertex: String, fragment: String, variants: Array<out String> = emptyArray()) =
        programs.getOrPut(name) { Program(vertex, fragment, variants) }

    private fun rgb(color: Long) = floatArrayOf((color shr 16 and 255) / 255f, (color shr 8 and 255) / 255f, (color and 255) / 255f)
}

private class Program(vertex: String, fragment: String, variants: Array<out String>) {
    val id = glCreateProgram()
    private val places = mutableMapOf<String, Int>()
    operator fun get(uniform: String) = places.getOrPut(uniform) { glGetUniformLocation(id, uniform) }

    init {
        val head = "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n" +
            variants.joinToString("") { "#define $it\n" }
        val shaders = listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment).map { (type, source) ->
            glCreateShader(type).also {
                glShaderSource(it, head + source)
                glCompileShader(it)
                val ok = IntArray(1)
                glGetShaderiv(it, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { "Shader: ${glGetShaderInfoLog(it)}" }
                glAttachShader(id, it)
            }
        }
        glLinkProgram(id)
        shaders.forEach(::glDeleteShader)
        val ok = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Program: ${glGetProgramInfoLog(id)}" }
    }
}
