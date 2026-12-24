package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * How the lines of a page run: for equal steps from left to right, how far down they lie at the top and at the bottom of the
 * page, as a part of its height. In between it changes evenly. [above] and [below]: how much taller the flat page has to be
 * so that no print is lost; [paper] fills what lies outside of the outline there.
 */
class Curve(val top: FloatArray, val bottom: FloatArray, val above: Float = 0f, val below: Float = 0f, val paper: Int = -1) {
    fun at(a: FloatArray, u: Double): Float {
        val x = u.coerceIn(0.0, 1.0) * (a.size - 1); val i = min(a.size - 2, x.toInt()); val t = (x - i).toFloat()
        // Through the points without corners (Catmull-Rom).
        val p0 = if (i > 0) a[i - 1] else 2 * a[0] - a[1]; val p1 = a[i]; val p2 = a[i + 1]; val p3 = if (i + 2 < a.size) a[i + 2] else 2 * p2 - p1
        return p1 + 0.5f * t * (p2 - p0 + t * (2 * p0 - 5 * p1 + 4 * p2 - p3 + t * (3 * (p1 - p2) + p3 - p0)))
    }

    /** Largest height difference along a line. */
    val size get() = max(top.max() - top.min(), bottom.max() - bottom.min())
}

/** Finds the bend of a page from its lines of text: a book near its fold, a letter that was folded, a photo taken a little askew. */
object Flatten {
    private const val W = 720
    private const val STRIPS = 30
    private const val KNOTS = 13

    /** Which side of the upright page is bound into the book. There the paper goes down; the other corners lie on the outline. */
    enum class Bound { NONE, LEFT, RIGHT }

    /** Null when there are no clear lines, or when they are straight already. */
    fun find(photo: Img, quad: Quad, rotation: Int, bound: Bound = Bound.NONE): Curve? {
        val first = Warp.page(photo, quad, 1100).rotate(rotation).let { val h = (it.h * W.toFloat() / it.w).roundToInt(); if (h !in 360..1500) return null; Warp.sample(it, Quad.FULL.scale(it.w.toFloat(), it.h.toFloat()), W, h) }
        val ink = ink(first); val h = first.h
        // A page of pictures has no lines of text, but the frames of the pictures and the edge of the paper.
        val good = bend(ink, h, false) ?: bend(frames(first), h, true) ?: return null
        val c = offsets(good, h, bound)
        if (c.size !in 0.0025f..0.16f) return null
        // Where the print lies on the flat page.
        val count = IntArray(h * 5 / 4); val zero = h / 8
        for (x in W / 40 until W * 39 / 40) {
            val u = (x + 0.5) / W; val t = c.at(c.top, u); val b = c.at(c.bottom, u)
            for (y in 2 until h - 2) if (ink[y * W + x] > 0.4f) { val v = (y / (h - 1f) - t) / (1 + b - t); val k = (v * h).roundToInt() + zero; if (k in count.indices) count[k]++ }
        }
        val from = count.indexOfFirst { it > 8 } - zero; val to = count.indexOfLast { it > 8 } - zero
        val spare = h * 0.012f
        val above = if (from < 0) ((spare - from) / h).coerceAtMost(0.1f) else 0f; val below = if (to > h) ((to - h + spare) / h).coerceAtMost(0.1f) else 0f
        // The colour of the margin, not of a picture in the middle.
        val light = ArrayList<Int>(); for (y in h / 50 until h - h / 50 step 5) { light += first[W / 50, y]; light += first[W - 1 - W / 50, y] }; for (x in W / 50 until W - W / 50 step 5) { light += first[x, h / 50]; light += first[x, h - 1 - h / 50] }
        light.sortBy { Img.luma(it) }
        return Curve(c.top, c.bottom, above, below, light[light.size / 2])
    }

    /** Slopes that make the lines of [ink] straight, or null when that gains nothing. */
    private fun bend(ink: FloatArray, h: Int, frames: Boolean): FloatArray? {
        val slopes = FloatArray(KNOTS * 2)
        val start = sharp(ink, h); if (start < 1f) return null
        var best = start; var good: FloatArray? = null
        for (round in 0 until 5) {
            val more = slopes(if (round == 0) ink else bent(ink, h, slopes), h, frames) ?: break
            for (i in slopes.indices) slopes[i] += more[i]
            if (slopes.any { abs(it) > 0.6f }) break
            val s = sharp(bent(ink, h, slopes), h)
            if (s > best * 1.002f) { best = s; good = slopes.copyOf() } else if (round > 0) break
        }
        // Straighter lines show as sharper steps between line and gap. Without a real gain nothing is touched.
        if (good == null || best < start * (if (frames) 1.10f else 1.03f)) return null
        // A drawing without frames has no line that runs nearly all across.
        if (frames && long(bent(ink, h, good), h) < 3) return null
        return good
    }

    /** How many lines run across more than half of the page. */
    private fun long(a: FloatArray, h: Int): Int {
        var n = 0; var y = 2
        while (y < h - 2) {
            val on = (0 until W).count { x -> (-2..2).any { a[(y + it) * W + x] > 0.12f } }
            if (on > W * 0.62f) { n++; y += 9 } else y++
        }
        return n
    }

    /** Edges that run from left to right, 0..1. */
    private fun frames(p: Img): FloatArray {
        val w = p.w; val h = p.h
        val c = Array(3) { k -> Detector.smooth(FloatArray(w * h) { (p.px[it] shr (16 - 8 * k) and 255).toFloat() }, w, h, 1) }
        val out = FloatArray(w * h)
        for (y in 2 until h - 2) for (x in 4 until w - 4) {
            val i = y * w + x; var best = 0f
            for (a in c) { val dy = abs(a[i + 2 * w] - a[i - 2 * w]); val dx = abs(a[i + 4] - a[i - 4]); if (dy > 1.6f * dx && dy > best) best = dy }
            out[i] = ((best - 8f) / 60f).coerceIn(0f, 1f)
        }
        return out
    }

    /** Print only, 0..1: how much darker than the paper around it. */
    private fun ink(p: Img): FloatArray {
        val g = FloatArray(p.px.size) { Img.luma(p.px[it]).toFloat() }
        val r = 9
        val paper = Detector.spread(Detector.spread(g, p.w, p.h, r, true), p.w, p.h, r, false)
        return FloatArray(g.size) { ((paper[it] - g[it]) / (paper[it] + 10f) * 2.2f).coerceIn(0f, 1f) }
    }

    /** Heights from slopes: added up from left to right. */
    private fun offsets(s: FloatArray, h: Int, bound: Bound): Curve {
        val step = W.toFloat() / (KNOTS - 1)
        fun line(from: Int): FloatArray {
            val o = FloatArray(KNOTS)
            for (i in 1 until KNOTS) o[i] = o[i - 1] + (s[from + i - 1] + s[from + i]) / 2 * step / h
            val zero = when (bound) { Bound.RIGHT -> o[0]; Bound.LEFT -> o[KNOTS - 1]; else -> (o[0] + o[KNOTS - 1]) / 2 }
            return FloatArray(KNOTS) { o[it] - zero }
        }
        return Curve(line(0), line(KNOTS))
    }

    private fun bent(a: FloatArray, h: Int, s: FloatArray): FloatArray {
        val c = offsets(s, h, Bound.NONE); val out = FloatArray(a.size)
        for (x in 0 until W) {
            val u = (x + 0.5) / W; val t = c.at(c.top, u) * h; val b = c.at(c.bottom, u) * h
            for (y in 0 until h) {
                val v = y / (h - 1f); val yy = y + t * (1 - v) + b * v
                if (yy < 0 || yy >= h - 1) continue
                val i = yy.toInt(); val f = yy - i
                out[y * W + x] = a[i * W + x] * (1 - f) + a[(i + 1) * W + x] * f
            }
        }
        return out
    }

    /** How clearly lines and gaps follow each other when the rows are added up. */
    private fun sharp(a: FloatArray, h: Int): Float {
        val row = FloatArray(h) { y -> var t = 0f; for (x in 0 until W) t += a[y * W + x]; t }
        var s = 0f; for (y in 1 until h) { val d = row[y] - row[y - 1]; s += d * d }
        return s / h
    }

    /** The slope of the lines all over the page, as one even surface: [KNOTS] values for the top, [KNOTS] for the bottom. */
    private fun slopes(a: FloatArray, h: Int, frames: Boolean): FloatArray? {
        val sw = W / STRIPS
        val rows = Array(STRIPS) { i -> FloatArray(h) { y -> var t = 0f; val o = y * W + i * sw; for (x in 0 until sw) t += a[o + x]; t / sw } }
        val win = 84; val reach = 7
        val xs = ArrayList<Float>(); val vs = ArrayList<Float>(); val ds = ArrayList<Float>(); val ws = ArrayList<Float>()
        for (i in 0 until STRIPS - 1) {
            var y0 = reach
            while (y0 + win + reach < h) {
                val p = rows[i]; val q = rows[i + 1]
                var mp = 0f; for (y in 0 until win) mp += p[y0 + y]; mp /= win
                var vp = 0f; for (y in 0 until win) vp += (p[y0 + y] - mp) * (p[y0 + y] - mp)
                if (vp > 0.05f) {
                    val c = FloatArray(2 * reach + 1) { k ->
                        val o = y0 + k - reach
                        var mq = 0f; for (y in 0 until win) mq += q[o + y]; mq /= win
                        var vq = 1e-3f; var pq = 0f
                        for (y in 0 until win) { val d = q[o + y] - mq; vq += d * d; pq += d * (p[y0 + y] - mp) }
                        pq / sqrt(vp * vq)
                    }
                    val k = c.indices.maxByOrNull { c[it] - 0.01f * abs(it - reach) }!!
                    if (k in 1 until c.size - 1 && c[k] > 0.45f) {
                        val den = c[k - 1] - 2 * c[k] + c[k + 1]
                        val d = k - reach + if (abs(den) < 1e-6f) 0f else ((c[k - 1] - c[k + 1]) / (2 * den)).coerceIn(-0.5f, 0.5f)
                        xs += (i + 1f) / STRIPS; vs += (y0 + win / 2f) / h; ds += d / sw; ws += (c[k] - 0.4f) * min(1f, vp / 0.6f)
                    }
                }
                y0 += win / 2
            }
        }
        if (xs.size < 40) return null
        val n = KNOTS * 2
        var sol = FloatArray(n); val robust = FloatArray(xs.size) { 1f }
        for (pass in 0 until 6) {
            val m = Array(n) { DoubleArray(n + 1) }
            fun add(idx: IntArray, c: DoubleArray, value: Double, w: Double) { for (i in idx.indices) { for (j in idx.indices) m[idx[i]][idx[j]] += w * c[i] * c[j]; m[idx[i]][n] += w * c[i] * value } }
            for (e in xs.indices) {
                val x = xs[e] * (KNOTS - 1); val i = min(KNOTS - 2, x.toInt()); val t = (x - i).toDouble(); val v = vs[e].toDouble()
                add(intArrayOf(i, i + 1, KNOTS + i, KNOTS + i + 1), doubleArrayOf((1 - t) * (1 - v), t * (1 - v), (1 - t) * v, t * v), ds[e].toDouble(), (ws[e] * robust[e]).toDouble())
            }
            val total = ws.indices.sumOf { (ws[it] * robust[it]).toDouble() } + 1.0
            for (s in 0..1) for (i in 1 until KNOTS - 1) { val o = s * KNOTS + i; add(intArrayOf(o - 1, o, o + 1), doubleArrayOf(1.0, -2.0, 1.0), 0.0, total * 0.12) }
            // Outside the print there is nothing to measure: the slope goes on as it was. Top and bottom bend alike unless the lines say otherwise.
            for (s in 0..1) for (i in 0 until KNOTS - 1) add(intArrayOf(s * KNOTS + i, s * KNOTS + i + 1), doubleArrayOf(1.0, -1.0), 0.0, total * 0.0006)
            for (i in 0 until KNOTS) add(intArrayOf(i, KNOTS + i), doubleArrayOf(1.0, -1.0), 0.0, total * 0.0006)
            sol = solve(m) ?: return null
            for (e in xs.indices) {
                val r = ds[e] - slope(sol, xs[e], vs[e]); val k = r / (if (pass < 2) 0.08f else 0.035f)
                robust[e] = 1 / (1 + k * k).let { it * it }
            }
        }
        // Lines of a page agree; a picture gives slopes in all directions.
        val agree = robust.indices.count { robust[it] > 0.4f } / robust.size.toFloat()
        // And they are spread over the page: one stray stroke in a drawing says nothing.
        val good = robust.indices.filter { robust[it] > 0.4f }
        val wide = good.map { xs[it] }.distinct().size; val tall = good.map { (vs[it] * h).toInt() }.distinct().size
        // Pictures: only the long lines between them count, the drawings themselves go every way.
        if (frames) return if (agree < 0.25f || good.size < 45 || wide < STRIPS * 2 / 3 || tall < 3) null else sol
        return if (agree < 0.45f || good.size < 70 || wide < STRIPS / 3 || tall < 6) null else sol
    }

    private fun slope(s: FloatArray, u: Float, v: Float): Float {
        val x = u * (KNOTS - 1); val i = min(KNOTS - 2, x.toInt()); val t = x - i
        return (s[i] * (1 - t) + s[i + 1] * t) * (1 - v) + (s[KNOTS + i] * (1 - t) + s[KNOTS + i + 1] * t) * v
    }

    private fun solve(m: Array<DoubleArray>): FloatArray? {
        val n = m.size
        for (c in 0 until n) {
            val p = (c until n).maxByOrNull { abs(m[it][c]) }!!
            if (abs(m[p][c]) < 1e-9) return null
            val t = m[p]; m[p] = m[c]; m[c] = t
            for (r in 0 until n) if (r != c) { val f = m[r][c] / t[c]; if (f != 0.0) for (k in c..n) m[r][k] -= f * t[k] }
        }
        return FloatArray(n) { (m[it][n] / m[it][it]).toFloat() }
    }

    /** The page flat and upright, taken from the photo in one step, so nothing gets blurred twice. */
    fun page(photo: Img, quad: Quad, maxSide: Int, rotation: Int, curve: Curve): Img {
        val turn = ((rotation % 360) + 360) % 360
        val plain = Warp.size(photo, quad, maxSide)
        val nw = if (turn % 180 == 0) plain.first else plain.second
        val grow = 1 + curve.above + curve.below
        val nh = ((if (turn % 180 == 0) plain.second else plain.first) * grow).roundToInt()
        val hm = Homography.toQuad(quad.scale(photo.w.toFloat(), photo.h.toFloat()))
        val e = if (quad == Quad.FULL) 0.0 else 0.005
        val m = hm.values()
        val top = FloatArray(nw) { curve.at(curve.top, (it + 0.5) / nw) }; val low = FloatArray(nw) { curve.at(curve.bottom, (it + 0.5) / nw) }
        val out = Img(nw, nh); val sw = photo.w; val sh = photo.h; val s = photo.px
        rows(nh) { y ->
            val v0 = e + (1 - 2 * e) * ((y + 0.5) / nh * grow - curve.above)
            for (x in 0 until nw) {
                val u = e + (1 - 2 * e) * (x + 0.5) / nw; val v = v0 + top[x] * (1 - v0) + low[x] * v0
                if (grow > 1f && (v < -0.004 || v > 1.004) && (v0 < 0 || v0 > 1)) { out.px[y * nw + x] = curve.paper; continue }
                val a: Double; val b: Double
                when (turn) { 90 -> { a = v; b = 1 - u }; 180 -> { a = 1 - u; b = 1 - v }; 270 -> { a = 1 - v; b = u }; else -> { a = u; b = v } }
                val d = m[6] * a + m[7] * b + m[8]
                val fx = ((m[0] * a + m[1] * b + m[2]) / d - 0.5).coerceIn(0.0, sw - 1.0); val fy = ((m[3] * a + m[4] * b + m[5]) / d - 0.5).coerceIn(0.0, sh - 1.0)
                val x0 = fx.toInt(); val y0 = fy.toInt(); val ax = ((fx - x0) * 256).toInt(); val ay = ((fy - y0) * 256).toInt()
                val x1 = min(sw - 1, x0 + 1); val r0 = y0 * sw; val r1 = min(sh - 1, y0 + 1) * sw
                val c0 = s[r0 + x0]; val c1 = s[r0 + x1]; val c2 = s[r1 + x0]; val c3 = s[r1 + x1]
                val w0 = (256 - ax) * (256 - ay); val w1 = ax * (256 - ay); val w2 = (256 - ax) * ay; val w3 = ax * ay
                fun mix(sh2: Int) = ((c0 shr sh2 and 255) * w0 + (c1 shr sh2 and 255) * w1 + (c2 shr sh2 and 255) * w2 + (c3 shr sh2 and 255) * w3) shr 16
                out.px[y * nw + x] = Img.rgb(mix(16), mix(8), mix(0))
            }
        }
        return out
    }
}
