package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** An open book: finds the fold and gives the two pages. */
object Book {
    /** The two pages in reading order; [turn] = quarter turns (clockwise) that put a book photographed sideways upright. */
    data class Pages(val first: Quad, val second: Quad, val turn: Int)

    /**
     * An open book is wider than it is tall, so the fold runs across its long side, however the phone was held.
     * [aim] is where the user was asked to put the fold: the middle of the photo.
     */
    fun split(photo: Img, quad: Quad, aim: Pt = Pt(0.5f, 0.5f)): Pages {
        val q = quad.scale(photo.w.toFloat(), photo.h.toFloat())
        val a = Warp.aspect(q, photo.w, photo.h)
        val upright = quad
        val sideways = Quad(quad.tr, quad.br, quad.bl, quad.tl)
        val turned = when {
            quad == Quad.FULL -> fold(photo, sideways, aim).third > fold(photo, upright, aim).third * 1.2f
            a > 1.12 -> false
            a < 1 / 1.12 -> true
            // Nearly square: the direction with the clearer fold.
            else -> fold(photo, sideways, aim).third > fold(photo, upright, aim).third
        }
        val use = if (turned) sideways else upright
        val (top, bottom, _) = fold(photo, use, aim)
        val hm = Homography.toQuad(use)
        val t = hm.map(top, 0.0); val b = hm.map(bottom, 1.0)
        val first = Quad(use.tl, t, b, use.bl); val second = Quad(t, use.tr, use.br, b)
        if (!turned) return Pages(first, second, 0)
        // Corner names as they are in the photo again; the turn makes the page upright.
        fun back(x: Quad) = Quad(x.bl, x.tl, x.tr, x.br)
        return Pages(back(first), back(second), 270)
    }

    /** Any page in two, by hand: side by side when it is wide, one above the other when it is tall. */
    fun halves(photo: Img, quad: Quad): Pair<Quad, Quad> {
        val m = Homography.toQuad(quad).map(0.5, 0.5)
        return split(photo, quad, m).let { it.first to it.second }
    }

    /** Ends of the line across the long side, for the guide on the live picture. [ratio] = picture width / height. */
    fun middle(q: Quad, ratio: Float): Pair<Pt, Pt> {
        fun len(a: Pt, b: Pt) = kotlin.math.hypot((a.x - b.x) * ratio, a.y - b.y)
        val m = Homography.toQuad(q)
        return if (len(q.tl, q.tr) + len(q.bl, q.br) >= len(q.tl, q.bl) + len(q.tr, q.br)) m.map(0.5, 0.0) to m.map(0.5, 1.0) else m.map(0.0, 0.5) to m.map(1.0, 0.5)
    }

    /**
     * Where the fold meets the top and the bottom (0..1), and how clear it is. The fold is a dark line that goes through
     * the whole height, also through the white margins; panels, boxes and gutters stop before them.
     */
    private fun fold(photo: Img, quad: Quad, aim: Pt): Triple<Double, Double, Float> {
        val flat = Warp.page(photo, quad, 560, aspect = 1.4)
        val w = flat.w; val h = flat.h
        val g = Detector.smooth(FloatArray(w * h) { Img.luma(flat.px[it]).toFloat() }, w, h, 2)
        val bands = 50
        val from = (w * 0.30).toInt(); val to = (w * 0.70).toInt()
        // For every height: how much darker each point is than the paper on both sides of it, near and further away.
        val dip = Array(bands) { k ->
            val y0 = k * h / bands; val y1 = max(y0 + 1, (k + 1) * h / bands)
            val row = FloatArray(w) { x -> var t = 0f; for (y in y0 until y1) t += g[y * w + x]; t / (y1 - y0) }
            FloatArray(w) { x ->
                if (x !in from..to) 0f else {
                    var best = 0f
                    for (r in intArrayOf(w / 90, w / 40, w / 16)) {
                        fun side(d: Int): Float { var t = 0f; for (i in -2..2) t += row[(x + d * r + i).coerceIn(0, w - 1)]; return t / 5 }
                        val paper = min(side(-1), side(1))
                        best = max(best, (paper - row[x]) / (paper + 12f))
                    }
                    // A black panel is not a clearer fold than a soft shadow.
                    min(best, 0.30f) / 0.30f
                }
            }
        }
        val p = Homography.toQuad(quad).inverse(aim)
        val centre = if (p.x in 0.36f..0.64f) p.x * 0.75f + 0.125f else 0.5f
        var best = 0f; var bt = centre; var bb = centre
        val most = (w * 0.045).toInt()
        for (t in from..to) for (b in max(from, t - most)..min(to, t + most)) {
            var sum = 0f; var all = 0f; var gone = 0
            for (k in 0 until bands) {
                val x = t + ((b - t) * (k + 0.5f) / bands).roundToInt()
                // The margins tell most: only the fold is dark there.
                val weight = if (k < 4 || k >= bands - 4) 3f else 1f
                val v = max(dip[k][x], max(dip[k][x - 1], dip[k][x + 1]))
                if (v < 0.12f) gone++
                sum += v * weight; all += weight
            }
            val away = ((t + b) / 2f / w - centre) / 0.055f
            val v = sum / all * (1f - 0.6f * gone / bands) * kotlin.math.exp(-away * away / 2)
            if (v > best) { best = v; bt = (t + 0.5f) / w; bb = (b + 0.5f) / w }
        }
        return if (best < 0.10f) Triple(centre.toDouble(), centre.toDouble(), best) else Triple(bt.toDouble(), bb.toDouble(), best)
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
