package com.polemarxos.scanleaf.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class Filter { ORIGINAL, NO_SHADOWS, CLEAN, GRAY, BW }

object Filters {
    fun apply(src: Img, f: Filter): Img = when (f) {
        Filter.ORIGINAL -> src
        Filter.NO_SHADOWS -> flatten(src, soft = true)
        Filter.CLEAN -> curve(flatten(src, soft = false))
        Filter.GRAY -> gray(curve(flatten(src, soft = false)))
        Filter.BW -> bw(src)
    }

    /**
     * The colour of the bare paper across the page: a small copy where ink is painted over by the paper around it.
     * Shadows change slowly, so they stay in it and can be divided out.
     */
    private class Paper(val w: Int, val h: Int, val c: Array<FloatArray>, val white: FloatArray)

    private fun paper(src: Img): Paper {
        val small = src.resize(max(8, src.w * 96 / max(src.w, src.h)), max(8, src.h * 96 / max(src.w, src.h)))
        // Brightest part of each cell, not the average, so dense text does not look like a shadow.
        val w = small.w; val h = small.h
        val c = Array(3) { FloatArray(w * h) }
        val twice = src.resize(min(src.w, w * 4), min(src.h, h * 4))
        for (y in 0 until h) for (x in 0 until w) {
            var br = 0; var bg = 0; var bb = 0; var bl = -1
            for (yy in y * twice.h / h until (y + 1) * twice.h / h) for (xx in x * twice.w / w until (x + 1) * twice.w / w) {
                val p = twice[xx, yy]; val l = Img.luma(p)
                if (l > bl) { bl = l; br = p shr 16 and 255; bg = p shr 8 and 255; bb = p and 255 }
            }
            if (bl < 0) { val p = small[x, y]; br = p shr 16 and 255; bg = p shr 8 and 255; bb = p and 255 }
            c[0][y * w + x] = br.toFloat(); c[1][y * w + x] = bg.toFloat(); c[2][y * w + x] = bb.toFloat()
        }
        val white = FloatArray(3)
        for (k in 0..2) {
            c[k] = Detector.spread(Detector.spread(c[k], w, h, 5, true), w, h, 5, false)
            white[k] = c[k].copyOf().also { it.sort() }[(w * h * 0.9).toInt()]
        }
        // A photo or a dark block on the page is not a shadow: never lift it all the way.
        for (k in 0..2) {
            val floor = white[k] * 0.30f
            for (i in c[k].indices) c[k][i] = max(c[k][i], floor)
            c[k] = Detector.smooth(c[k], w, h, 5)
        }
        return Paper(w, h, c, white)
    }

    private fun flatten(src: Img, soft: Boolean): Img {
        val p = paper(src)
        val out = Img(src.w, src.h)
        val w = src.w; val h = src.h
        // soft: even light, the paper keeps its own colour. Otherwise the paper becomes white.
        val top = FloatArray(3) { if (soft) p.white[it] else 250f }
        rows(h) { y ->
            val fy = ((y + 0.5f) * p.h / h - 0.5f).coerceIn(0f, p.h - 1f)
            val y0 = fy.toInt(); val y1 = min(p.h - 1, y0 + 1); val ay = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * p.w / w - 0.5f).coerceIn(0f, p.w - 1f)
                val x0 = fx.toInt(); val x1 = min(p.w - 1, x0 + 1); val ax = fx - x0
                val px = src.px[y * w + x]
                var v = 255 shl 24
                for (k in 0..2) {
                    val b = p.c[k]
                    val bg = (b[y0 * p.w + x0] * (1 - ax) + b[y0 * p.w + x1] * ax) * (1 - ay) + (b[y1 * p.w + x0] * (1 - ax) + b[y1 * p.w + x1] * ax) * ay
                    val sh = 16 - 8 * k
                    v = v or (min(255, ((px shr sh and 255) * top[k] / max(bg, 1f)).toInt()) shl sh)
                }
                out.px[y * w + x] = v
            }
        }
        return out
    }

    /** White paper, dark ink: everything near white becomes white, everything near black becomes darker. */
    private fun curve(src: Img): Img {
        val lut = IntArray(256) { i ->
            val t = ((i - 34f) / (234f - 34f)).coerceIn(0f, 1f)
            (255 * t.toDouble().pow(1.55)).roundToInt()
        }
        rows(src.h) { y ->
            for (i in y * src.w until (y + 1) * src.w) {
                val p = src.px[i]
                val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
                // Scale by brightness so colours (stamps, blue ink) stay the same hue.
                val l = max(1, Img.luma(p)); val n = lut[l]
                val k = n * 256 / l
                val pull = if (n > 235) (n - 235) * 256 / 20 else 0
                fun ch(v: Int): Int { val s = clamp255(v * k shr 8); return s + ((255 - s) * pull shr 8) }
                src.px[i] = Img.rgb(ch(r), ch(g), ch(b))
            }
        }
        return src
    }

    private fun gray(src: Img): Img {
        rows(src.h) { y -> for (i in y * src.w until (y + 1) * src.w) { val l = Img.luma(src.px[i]); src.px[i] = Img.rgb(l, l, l) } }
        return src
    }

    /** Pure black and white: each point is compared with its own surroundings. */
    private fun bw(src: Img): Img {
        val flat = flatten(src, soft = false)
        val w = flat.w; val h = flat.h
        val g = IntArray(w * h)
        rows(h) { y -> for (i in y * w until (y + 1) * w) g[i] = Img.luma(flat.px[i]) }
        val sum = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var line = 0L
            for (x in 0 until w) { line += g[y * w + x]; sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + line }
        }
        val r = max(8, max(w, h) / 90)
        rows(h) { y ->
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
                val mean = (sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0]).toInt() / ((y1 - y0) * (x1 - x0))
                val v = g[y * w + x]
                // Inside large dark areas the surroundings are dark too: a fixed limit keeps them black.
                val ink = v < 105 || (v < 225 && v < mean * 0.90f)
                flat.px[y * w + x] = if (ink) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return flat
    }
}
