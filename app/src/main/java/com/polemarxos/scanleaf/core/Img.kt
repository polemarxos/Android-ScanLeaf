package com.polemarxos.scanleaf.core

import java.util.stream.IntStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A picture as plain ARGB numbers, so everything in this package also runs in ordinary JVM tests. */
class Img(val w: Int, val h: Int, val px: IntArray = IntArray(w * h)) {
    init { require(w > 0 && h > 0 && px.size >= w * h) }

    operator fun get(x: Int, y: Int) = px[y * w + x]

    /** Averages blocks of pixels; only ever makes the picture smaller. */
    fun shrinkTo(longSide: Int): Img {
        val s = longSide.toDouble() / max(w, h)
        if (s >= 1.0) return this
        return resize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
    }

    fun resize(nw: Int, nh: Int): Img {
        if (nw == w && nh == h) return this
        val out = Img(nw, nh)
        rows(nh) { y ->
            val y0 = (y.toLong() * h / nh).toInt()
            val y1 = max(y0 + 1, ((y + 1).toLong() * h / nh).toInt())
            for (x in 0 until nw) {
                val x0 = (x.toLong() * w / nw).toInt()
                val x1 = max(x0 + 1, ((x + 1).toLong() * w / nw).toInt())
                var r = 0; var g = 0; var b = 0
                for (yy in y0 until y1) {
                    var i = yy * w + x0
                    for (xx in x0 until x1) { val p = px[i++]; r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255 }
                }
                val n = (y1 - y0) * (x1 - x0)
                out.px[y * nw + x] = rgb(r / n, g / n, b / n)
            }
        }
        return out
    }

    /** Quarter turns clockwise. */
    fun rotate(degrees: Int): Img = when (((degrees % 360) + 360) % 360) {
        90 -> Img(h, w).also { o -> rows(h) { y -> for (x in 0 until w) o.px[x * h + (h - 1 - y)] = px[y * w + x] } }
        180 -> Img(w, h).also { o -> val n = w * h; rows(h) { y -> for (x in 0 until w) o.px[n - 1 - (y * w + x)] = px[y * w + x] } }
        270 -> Img(h, w).also { o -> rows(h) { y -> for (x in 0 until w) o.px[(w - 1 - x) * h + y] = px[y * w + x] } }
        else -> this
    }

    companion object {
        fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
        fun luma(p: Int) = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8
    }
}

/** Runs the lines of a picture on all cores. */
internal inline fun rows(h: Int, crossinline body: (Int) -> Unit) {
    if (h < 64) for (y in 0 until h) body(y)
    else IntStream.range(0, h).parallel().forEach { body(it) }
}

internal fun clamp255(v: Int) = min(255, max(0, v))
