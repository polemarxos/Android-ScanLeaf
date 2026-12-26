package com.polemarxos.scanleaf.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * A small neural network that knows what a sheet, card, receipt, comic or open book looks like, whatever lies under it.
 * It runs on the phone itself; no photo leaves it. U²-Net (small version, Apache 2.0), taught further with made-up scenes (tools/pagenet).
 */
object PageNet {
    const val SIDE = 320
    /** Where the network is read from: the app sets its assets. */
    @Volatile var source: () -> ByteArray? = { File("src/main/assets/page.onnx").takeIf { it.exists() }?.readBytes() }
    /** Off: only the search for edges, as on a phone that cannot load the network (tests). */
    @Volatile var on = true
    private var session: OrtSession? = null
    private var tried = false

    /** Remembers across starts that the network was being tried, see [open]. */
    @Volatile var guard: File? = null

    private fun open(): OrtSession? = synchronized(this) {
        if (!tried) {
            tried = true
            // Machine code that a processor does not know ends the whole app and cannot be caught. So every try is noted down first and
            // crossed out after it went well; after two that did not come back, the search for edges does the work as before.
            val note = guard; val failed = try { note?.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0 } catch (_: Exception) { 0 }
            if (failed < 2) {
                try { note?.writeText("${failed + 1}") } catch (_: Exception) {}
                session = try { source()?.let { start(it) }?.let { s -> if (sound(s)) s else { s.close(); null } } } catch (_: Throwable) { null }
                try { note?.delete() } catch (_: Exception) {}
            }
        }
        session
    }

    private fun start(bytes: ByteArray): OrtSession = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        // The special ARM kernels crashed (1.23) or calculated wrongly (1.27) on Snapdragon 8 Elite Gen 5: the plain ones run everywhere.
        o.addConfigEntry("mlas.disable_kleidiai", "1")
        // Give memory back after every picture.
        o.setCPUArenaAllocator(false)
        OrtEnvironment.getEnvironment().createSession(bytes, o)
    }

    /** A white sheet on a dark table must be seen as one; a processor that calculates wrongly would find anything. */
    private fun sound(s: OrtSession): Boolean {
        val m = run(s, IntArray(SIDE * SIDE) { i -> if (i % SIDE in 80 until 240 && i / SIDE in 60 until 260) 0xFFECEAE6.toInt() else 0xFF4A3426.toInt() }, 0)
        fun mean(x: IntRange, y: IntRange): Float { var t = 0f; for (v in y) for (u in x) t += m[v * SIDE + u]; return t / (x.count() * y.count()) }
        return mean(100..220, 80..240) > 0.8f && mean(0..50, 0..319) < 0.2f && mean(270..319, 0..319) < 0.2f
    }

    val ready get() = on && open() != null

    /**
     * For every point of the part [area] of the picture (0..1) how surely it belongs to what should be scanned, SIDE x SIDE.
     * [look]: 0 as it is, 1 in the mirror, 2 upside down; the answer is always for the picture as it is.
     */
    fun mask(img: Img, area: FloatArray = floatArrayOf(0f, 0f, 1f, 1f), look: Int = 0): FloatArray? {
        if (!on) return null
        val s = open() ?: return null
        return try { run(s, part(img, area), look) } catch (_: Throwable) { null }
    }

    private fun run(s: OrtSession, p: IntArray, look: Int): FloatArray {
        val n = SIDE * SIDE; val x = FloatArray(3 * n)
        fun at(i: Int) = when (look) { 1 -> i / SIDE * SIDE + SIDE - 1 - i % SIDE; 2 -> n - 1 - i; else -> i }
        for (i in 0 until n) {
            val c = p[at(i)]
            x[i] = ((c shr 16 and 255) / 255f - 0.485f) / 0.229f; x[n + i] = ((c shr 8 and 255) / 255f - 0.456f) / 0.224f; x[2 * n + i] = ((c and 255) / 255f - 0.406f) / 0.225f
        }
        return OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(x), longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { t ->
            s.run(mapOf(s.inputNames.first() to t)).use { r -> val b = (r[0] as OnnxTensor).floatBuffer; FloatArray(n) { b.get(at(it)) } } }
    }

    /** Tests: as after a new start of the app. */
    internal fun forget() = synchronized(this) { session?.close(); session = null; tried = false }

    /** Pressed into a square, every point the mean of all it covers. */
    private fun part(img: Img, a: FloatArray): IntArray {
        val x0 = a[0] * img.w; val y0 = a[1] * img.h; val sx = (a[2] - a[0]) * img.w / SIDE; val sy = (a[3] - a[1]) * img.h / SIDE
        val out = IntArray(SIDE * SIDE)
        rows(SIDE) { y ->
            val ya = (y0 + y * sy).toInt().coerceIn(0, img.h - 1); val yb = max(ya + 1, (y0 + (y + 1) * sy).toInt()).coerceAtMost(img.h)
            for (x in 0 until SIDE) {
                val xa = (x0 + x * sx).toInt().coerceIn(0, img.w - 1); val xb = max(xa + 1, (x0 + (x + 1) * sx).toInt()).coerceAtMost(img.w)
                var r = 0; var g = 0; var b = 0; var n = 0
                for (v in ya until yb) for (u in xa until xb) { val c = img.px[v * img.w + u]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++ }
                out[y * SIDE + x] = Img.rgb(r / n, g / n, b / n)
            }
        }
        return out
    }
}
