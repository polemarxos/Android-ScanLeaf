package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** An open book: finds the fold and gives the two pages. */
object Book {
    /** The two pages in reading order; [turn] = quarter turns (clockwise) that put a book photographed sideways upright. */
    data class Pages(val first: Quad, val second: Quad, val turn: Int) {
        /** The bound side of each page as it lies in the photo: 0 top, 1 right, 2 bottom, 3 left. */
        val bound get() = if (turn == 0) listOf(1, 3) else listOf(2, 0)
    }

    /**
     * An open book is wider than it is tall, so the fold runs across its long side, however the phone was held.
     */
    fun split(full: Img, quad: Quad): Pages {
        val photo = full.shrinkTo(1500)
        val q = quad.scale(photo.w.toFloat(), photo.h.toFloat())
        val a = Warp.aspect(q, photo.w, photo.h)
        val upright = quad
        val sideways = Quad(quad.tr, quad.br, quad.bl, quad.tl)
        val turned = when {
            quad == Quad.FULL -> fold(photo, sideways).third > fold(photo, upright).third + 3f
            a > 1.12 -> false
            a < 1 / 1.12 -> true
            // Nearly square: the direction with the clearer fold.
            else -> fold(photo, sideways).third > fold(photo, upright).third
        }
        val use = if (turned) sideways else upright
        val (top, bottom, _) = fold(photo, use)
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
        return split(photo, quad).let { it.first to it.second }
    }

    /** Ends of the line across the long side, for the guide on the live picture. [ratio] = picture width / height. */
    fun middle(q: Quad, ratio: Float): Pair<Pt, Pt> {
        fun len(a: Pt, b: Pt) = kotlin.math.hypot((a.x - b.x) * ratio, a.y - b.y)
        val m = Homography.toQuad(q)
        return if (len(q.tl, q.tr) + len(q.bl, q.br) >= len(q.tl, q.bl) + len(q.tr, q.br)) m.map(0.5, 0.0) to m.map(0.5, 1.0) else m.map(0.0, 0.5) to m.map(1.0, 0.5)
    }

    /**
     * Where the fold meets the top and the bottom (0..1), and how clear it is.
     *
     * A thick book has a dark valley there, but a flat white booklet hardly shows its fold. So every sign counts: a dark
     * line or a soft shadow that also runs through the margins, a strip without any print, a small step of light between
     * the two pages, a bend in the edge of the paper, and two pages of about the same width. How much each one counts
     * comes from measuring 384 books with a known fold (tools/make_booklets.py and tools/make_comics.py).
     */
    private fun fold(photo: Img, quad: Quad): Triple<Double, Double, Float> {
        val w = 800; val h = 572; val pad = 26; val bands = 50
        val hm = Homography.toQuad(quad)
        // A little of the table above and below is needed to see how the edge of the paper runs.
        val part = pad.toDouble() / h
        val wide = Quad(hm.map(0.0, -part), hm.map(1.0, -part), hm.map(1.0, 1 + part), hm.map(0.0, 1 + part))
        val flat = Warp.sample(photo, wide.scale(photo.w.toFloat(), photo.h.toFloat()), w, h + 2 * pad)
        val gray = FloatArray(flat.px.size) { Img.luma(flat.px[it]).toFloat() }

        val low = Array(bands) { FloatArray(w) }; val top = Array(bands) { FloatArray(w) }
        for (k in 0 until bands) {
            val y0 = k * h / bands; val y1 = (k + 1) * h / bands
            val v = FloatArray(y1 - y0)
            for (x in 0 until w) {
                for (y in y0 until y1) v[y - y0] = gray[(pad + y) * w + x]
                v.sort()
                low[k][x] = v[0]; top[k][x] = v[(v.size - 1) * 4 / 5]
            }
        }
        // The light on the paper, without the print.
        val paper = Array(bands) { k -> mean(shrunk(grown(FloatArray(w) { x -> max(top[k][x], max(top[max(0, k - 1)][x], top[min(bands - 1, k + 1)][x])) }, 20), 20), 4) }

        val from = (w * 0.38).toInt(); val to = (w * 0.62).toInt()
        val fine = Array(bands) { FloatArray(w) }; val soft = Array(bands) { FloatArray(w) }; val ink = Array(bands) { FloatArray(w) }; val step = Array(bands) { FloatArray(w) }
        for (k in 0 until bands) {
            // The lighter rows, between the lines of text: a fold is dark there too, first letters below each other are not.
            val near = mean(top[k], 1); val side = mean(top[k], 2); val light = mean(paper[k], 10)
            for (x in from - 8..to + 8) {
                fun dip(r: Int): Float { val m = min(side[x - r], side[x + r]); return (m - near[x]) / (m + 12f) }
                fine[k][x] = (max(dip(5), dip(9)) / 0.15f).coerceIn(0f, 1f)
                soft[k][x] = (max(dip(20), dip(50)) / 0.20f).coerceIn(0f, 1f)
                ink[k][x] = (((paper[k][x] - low[k][x]) / (paper[k][x] + 12f) - 0.12f) / 0.25f).coerceIn(0f, 1f)
                step[k][x] = ((light[x + 14] - light[x - 14]) / (light[x] + 12f) / 0.06f).coerceIn(-1f, 1f)
            }
            fine[k] = grown(fine[k], 1); ink[k] = grown(ink[k], 3)
        }
        val above = grown(bends(edge(flat, 0, 2 * pad + 4)), 3); val below = grown(bends(edge(flat, h - 4, h + 2 * pad)), 3)

        // Without an outline the book can be anywhere in the photo.
        val loose = if (quad == Quad.FULL) 0.4f else 1f
        var best = -1e9f; var bt = w / 2; var bb = w / 2; var clear = 0f
        val most = 32
        for (t in from..to) for (b in max(from, t - most)..min(to, t + most)) {
            var fi = 0f; var fm = 0f; var so = 0f; var sm = 0f; var pr = 0f; var st = 0f
            for (k in 0 until bands) {
                val x = t + ((b - t) * (k + 0.5f) / bands).roundToInt()
                val f = fine[k][x]; val s = soft[k][x]
                fi += f; so += s; pr += ink[k][x]; st += step[k][x]
                if (k < 4 || k >= bands - 4) { fm += f; sm += s }
            }
            val away = abs((t + b) / 2f / w - 0.5f) / 0.03f * loose
            val slant = (t - b).toFloat() / w / 0.02f * loose
            val signs = 22f * fi / bands + 13f * fm / 8 + 21f * so / bands + 11.5f * sm / 8 - 9.7f * pr / bands - 8.2f * sqrt(pr / bands) + 11.6f * abs(st) / bands + 9f * (above[t] + below[b])
            val v = signs - 3.3f * (if (away < 1.3f) away * away / 2 else 1.3f * away - 0.845f) - 5.4f * slant * slant / 2
            if (v > best) { best = v; bt = t; bb = b; clear = signs }
        }
        return Triple((bt + 0.5) / w, (bb + 0.5) / w, clear)
    }

    /** The line along which the picture changes most from one side to the other: the edge of the paper. One height per column. */
    private fun edge(p: Img, y0: Int, y1: Int): FloatArray {
        val w = p.w; val n = y1 - y0 - 1
        // Colours of the 3 x 3 points around, so that grain is not an edge.
        fun around(x: Int, y: Int, shift: Int): Int { var t = 0; for (dy in -1..1) for (dx in -1..1) t += (p.px[(y + dy).coerceIn(y0, y1 - 1) * w + (x + dx).coerceIn(0, w - 1)] shr shift) and 255; return t }
        val e = FloatArray(n * w)
        val rgb = Array(3) { c -> IntArray((n + 1) * w) { around(it % w, y0 + it / w, c * 8) } }
        for (i in e.indices) for (c in rgb) e[i] += abs(c[i + w] - c[i]) / 9f
        val much = e.copyOf().also { it.sort() }[(e.size * 0.95).toInt()] + 1f
        val sum = FloatArray(n * w); val back = IntArray(n * w)
        for (x in 0 until w) for (y in 0 until n) {
            var v = 0f; var o = y
            if (x > 0) {
                v = sum[y * w + x - 1]
                for (d in intArrayOf(-1, 1)) if (y + d in 0 until n) { val u = sum[(y + d) * w + x - 1] - 0.12f; if (u > v) { v = u; o = y + d } }
            }
            sum[y * w + x] = v + min(1f, e[y * w + x] / much); back[y * w + x] = o
        }
        val out = FloatArray(w)
        var y = (0 until n).maxByOrNull { sum[it * w + w - 1] }!!
        for (x in w - 1 downTo 0) { out[x] = y.toFloat(); y = back[y * w + x] }
        return out
    }

    /** 0..1: how sharply a line bends at every point. */
    private fun bends(line: FloatArray): FloatArray {
        val y = mean(line, 1); val out = FloatArray(y.size)
        for (r in intArrayOf(12, 24)) for (x in r until y.size - r) out[x] = max(out[x], (abs(y[x - r] + y[x + r] - 2 * y[x]) / r / 0.6f).coerceAtMost(1f))
        return out
    }

    private fun mean(a: FloatArray, r: Int): FloatArray {
        val s = FloatArray(a.size + 1); for (i in a.indices) s[i + 1] = s[i] + a[i]
        return FloatArray(a.size) { val l = max(0, it - r); val u = min(a.size, it + r + 1); (s[u] - s[l]) / (u - l) }
    }

    private fun grown(a: FloatArray, r: Int) = FloatArray(a.size) { var m = a[it]; for (i in max(0, it - r)..min(a.size - 1, it + r)) if (a[i] > m) m = a[i]; m }
    private fun shrunk(a: FloatArray, r: Int) = FloatArray(a.size) { var m = a[it]; for (i in max(0, it - r)..min(a.size - 1, it + r)) if (a[i] < m) m = a[i]; m }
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
class AutoShutter(private val holdMs: Long = 1200) {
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
        if (prev == null || prev.distance(quad) > 0.018f) { last = quad; since = now; progress = 0f; return false }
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
