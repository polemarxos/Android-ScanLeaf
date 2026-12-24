package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** An open book: finds the fold and gives the two pages. */
object Book {
    /** Any page in two: side by side when it is wide, one above the other when it is tall. */
    fun halves(photo: Img, quad: Quad): Pair<Quad, Quad> {
        val q = quad.scale(photo.w.toFloat(), photo.h.toFloat())
        if (q.tl.dist(q.tr) + q.bl.dist(q.br) >= q.tl.dist(q.bl) + q.tr.dist(q.br)) return split(photo, quad)
        val (a, b) = split(photo, Quad(quad.tr, quad.br, quad.bl, quad.tl))
        return Quad(a.bl, a.tl, a.tr, a.br) to Quad(b.bl, b.tl, b.tr, b.br)
    }

    fun split(photo: Img, quad: Quad): Pair<Quad, Quad> {
        val flat = Warp.page(photo, quad, 480, aspect = 1.4)
        val w = flat.w; val h = flat.h
        // The fold is a dark line from top to bottom, close to the middle. Two straight ends are enough.
        fun valley(y0: Int, y1: Int): Double {
            val col = FloatArray(w)
            for (x in 0 until w) {
                val v = IntArray(y1 - y0) { Img.luma(flat[x, y0 + it]) }
                v.sort()
                col[x] = v[v.size / 2].toFloat()
            }
            var best = 0f; var at = w / 2
            for (x in (w * 0.38).toInt()..(w * 0.62).toInt()) {
                val r = w / 14
                val around = (col[x - r] + col[x + r]) / 2
                val near = (col[x - 1] + col[x] + col[x + 1]) / 3
                val depth = (around - near) * (1 - 1.2f * abs(x - w / 2f) / w)
                if (depth > best) { best = depth; at = x }
            }
            return if (best < 7f) 0.5 else (at + 0.5) / w
        }
        var top = valley(0, h / 3)
        var bottom = valley(h * 2 / 3, h)
        if (abs(top - bottom) > 0.05) { val m = valley(0, h); top = m; bottom = m }
        val hm = Homography.toQuad(quad)
        val t = hm.map(top, 0.0); val b = hm.map(bottom, 1.0)
        return Quad(quad.tl, t, b, quad.bl) to Quad(t, quad.tr, quad.br, b)
    }
}

/** Both sides of an ID card on one A4 page, in their real size. */
object IdCard {
    private const val W = 1654 // A4 at 200 dots per inch
    private const val H = 2339
    private const val CARD = 85.6 / 53.98

    /** Width in millimetres of a card with this shape: ID-1 card, or a passport page. */
    fun widthMm(aspect: Double): Double = when {
        aspect in 1.30..1.50 -> 125.0
        aspect >= 1.0 -> 85.6
        aspect in 0.55..0.72 -> 53.98
        else -> 88.0
    }

    fun aspect(a: Double) = when {
        abs(a / CARD - 1) < 0.12 -> CARD
        abs(a * CARD - 1) < 0.12 -> 1 / CARD
        else -> a
    }

    fun sheet(sides: List<Img>): Img {
        val out = Img(W, H)
        out.px.fill(-1)
        val slot = H / (sides.size + 1)
        sides.forEachIndexed { i, side ->
            val a = side.w.toDouble() / side.h
            var w = widthMm(a) / 210 * W
            var h = w / a
            val fit = min(1.0, slot * 0.92 / h); w *= fit; h *= fit
            val s = Warp.page(side, Quad.FULL, max(w, h).roundToInt(), a)
            val x0 = (W - s.w) / 2; val y0 = slot * (i + 1) - s.h / 2
            for (y in 0 until s.h) if (y0 + y in 0 until H) System.arraycopy(s.px, y * s.w, out.px, (y0 + y) * W + x0, s.w)
        }
        return out
    }
}

/** Decides when the page is steady enough to take the photo by itself, once per page. */
class AutoShutter(private val holdMs: Long = 900) {
    private var last: Quad? = null
    private var since = 0L
    private var taken: IntArray? = null
    private var lost = 0

    /** 0..1: how close to taking the photo. */
    var progress = 0f
        private set

    fun reset() { last = null; since = 0; taken = null; progress = 0f; lost = 0 }

    /** True once, when the photo should be taken. [img] is the small live picture. */
    fun feed(quad: Quad?, img: Img, now: Long): Boolean {
        if (quad == null) {
            if (++lost > 4) { last = null; progress = 0f }
            return false
        }
        lost = 0
        val prev = last
        if (prev == null || prev.distance(quad) > 0.028f) { last = quad; since = now; progress = 0f; return false }
        // Follows slow drift, so tiny hand movements do not restart the count.
        last = Quad.of(prev.points.zip(quad.points).map { (a, b) -> a * 0.7f + b * 0.3f })
        val done = taken
        if (done != null && !changed(done, look(img))) { since = now; progress = 0f; return false }
        progress = ((now - since) / holdMs.toFloat()).coerceIn(0f, 1f)
        if (progress < 1f) return false
        shot(img)
        return true
    }

    /** Remembers this page, so it is not taken twice (also after a press of the button). */
    fun shot(img: Img) { taken = look(img); progress = 0f; since = Long.MAX_VALUE / 2; last = null }

    private fun look(img: Img): IntArray {
        val s = img.resize(min(16, img.w), min(16, img.h))
        val v = IntArray(s.w * s.h) { Img.luma(s.px[it]) }
        val mean = v.average().toInt()
        return IntArray(v.size) { v[it] - mean }
    }

    private fun changed(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size) return true
        var d = 0
        for (i in a.indices) d += abs(a[i] - b[i])
        return d / a.size.toFloat() > 7f
    }
}
