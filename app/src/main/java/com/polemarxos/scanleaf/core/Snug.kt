package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The outline of one page, set once more after the book was divided. In a thick book the two pages lie at different heights,
 * so the outline of the whole book fits neither, and the leaves below stick out at the side like a fan.
 */
object Snug {
    /** [bound]: the side bound into the book (0 top, 1 right, 2 bottom, 3 left), -1 for a loose sheet. */
    fun page(photo: Img, quad: Quad, bound: Int): Quad {
        if (quad == Quad.FULL) return quad
        val small = photo.shrinkTo(1100)
        var q = quad; var leaves = -1
        if (bound >= 0) { val outer = (bound + 2) % 4; withoutLeaves(small, q, outer)?.let { q = it; leaves = outer } }
        val m = Homography.toQuad(q.scale(small.w.toFloat(), small.h.toFloat()))
        val table = Trim.table(small, q)
        val moved = Array(4) { side ->
            if (side == bound || side == leaves) return@Array null
            val e = Trim.walk(small, m, side, table) ?: return@Array null
            line(e.depth)?.takeIf { (a, b) -> max(abs(a), abs(b)) > 0.005f && (max(a, b) < 0.012f || !edge(small, m, side)) }
        }
        if (moved.all { it == null }) return q
        // Each side as two points on the page's own scale, then the corners where they meet.
        fun ends(side: Int): FloatArray { val (a, b) = moved[side] ?: (0f to 0f)
            return when (side) { 0 -> floatArrayOf(0f, a, 1f, b); 1 -> floatArrayOf(1 - a, 0f, 1 - b, 1f); 2 -> floatArrayOf(0f, 1 - a, 1f, 1 - b); else -> floatArrayOf(a, 0f, b, 1f) } }
        fun meet(p: FloatArray, r: FloatArray): Pt {
            val dx = p[2] - p[0]; val dy = p[3] - p[1]; val ex = r[2] - r[0]; val ey = r[3] - r[1]
            val t = ((r[0] - p[0]) * ey - (r[1] - p[1]) * ex) / (dx * ey - dy * ex)
            return m.map((p[0] + dx * t).toDouble(), (p[1] + dy * t).toDouble()).let { Pt((it.x / small.w).coerceIn(0f, 1f), (it.y / small.h).coerceIn(0f, 1f)) }
        }
        val s = List(4) { ends(it) }
        val r = Quad(meet(s[0], s[3]), meet(s[0], s[1]), meet(s[2], s[1]), meet(s[2], s[3]))
        return if (r.isConvex() && r.area() > 0.7f * q.area()) r else q
    }

    /** The light or colour changes a little, but everywhere in the same way, right at this side: a black page on a dark table. */
    private fun edge(p: Img, m: Homography, side: Int): Boolean {
        val n = 40; val d = Array(3) { FloatArray(n) }
        for (k in 0 until n) {
            fun mean(from: Double): FloatArray { val t = FloatArray(3); var c = 0
                for (j in 0..3) for (i in 0..3) { val (u, v) = Trim.place(side, (k + 0.2 + i * 0.2) / n, from + j * 0.004); val q = m.map(u, v); val x = q.x.toInt(); val y = q.y.toInt()
                    if (x in 0 until p.w && y in 0 until p.h) { val z = p[x, y]; t[0] += (z shr 16 and 255).toFloat(); t[1] += (z shr 8 and 255).toFloat(); t[2] += (z and 255).toFloat(); c++ } }
                return if (c == 0) floatArrayOf(0f, 0f, 0f) else FloatArray(3) { t[it] / c } }
            val a = mean(0.006); val b = mean(-0.018); for (c in 0..2) d[c][k] = a[c] - b[c]
        }
        return d.any { c -> val v = c.sorted(); val mid = v[n / 2]; abs(mid) > 4f && c.count { it * mid > 0 && abs(it) > 2f } > n * 0.8f }
    }

    /** A straight side for a wavy edge: it follows the edge and leaves nearly all of the paper inside. Depths at both ends. */
    private fun line(depth: FloatArray): Pair<Float, Float>? {
        val n = depth.size; val k = depth.indices.filter { depth[it] > -1 }
        if (k.size < n * 0.45f || k.last() - k.first() < n * 0.6f) return null
        var use = k; var a = 0f; var b = 0f
        for (pass in 0 until 4) {
            val mx = use.average().toFloat(); val my = use.map { depth[it] }.average().toFloat()
            var xx = 1e-6f; var xy = 0f; for (i in use) { xx += (i - mx) * (i - mx); xy += (i - mx) * (depth[i] - my) }
            b = xy / xx; a = my - b * mx
            val left = k.filter { abs(depth[it] - a - b * it) < 0.03f }; if (left.size < n * 0.35f) return null
            use = left
        }
        val rest = use.map { depth[it] - a - b * it }.sorted()[use.size * 15 / 100]
        a += rest
        val from = a - 0.5f * b; val to = a + (n - 0.5f) * b
        return if (from < -0.06f || to < -0.06f || max(from, to) > 0.15f) null else from to to
    }

    /**
     * Cuts off the leaves below. They show as several straight lines next to each other along the whole side; the first one,
     * seen from the page, is the edge of the page itself.
     */
    private fun withoutLeaves(p: Img, quad: Quad, outer: Int): Quad? {
        val w = 300; val h = 900; val blocks = 30; val rows = h / blocks
        val hm = Homography.toQuad(quad)
        // The outer fifth, turned so that the outer side is on the right.
        fun at(x: Double, y: Double): Pt { val d = (1 - x) * 0.2; return when (outer) { 1 -> hm.map(1 - d, y); 3 -> hm.map(d, 1 - y); 0 -> hm.map(y, d); else -> hm.map(1 - y, 1 - d) } }
        val part = Quad(at(0.0, 0.0), at(1.0, 0.0), at(1.0, 1.0), at(0.0, 1.0))
        val a = Warp.sample(p, part.scale(p.w.toFloat(), p.h.toFloat()), w, h)
        val c = Array(3) { k -> Detector.smooth(FloatArray(w * h) { (a.px[it] shr (16 - 8 * k) and 255).toFloat() }, w, h, 1) }
        val step = Array(blocks) { FloatArray(w) }; val v = FloatArray(rows)
        for (b in 0 until blocks) for (x in 1 until w - 1) {
            for (r in 0 until rows) { val i = (b * rows + r) * w + x; var d = 0f; for (k in c) { val e = k[i + 1] - k[i - 1]; if (abs(e) > abs(d)) d = e }; v[r] = d }
            v.sort(); step[b][x] = abs((v[rows / 2 - 1] + v[rows / 2]) / 2)
        }
        val peak = Array(blocks) { b -> BooleanArray(w) { x -> val s = step[b]; (max(0, x - 1)..min(w - 1, x + 1)).any { it in 1 until w - 1 && s[it] > 5f && s[it] >= s[it - 1] && s[it] >= s[it + 1] } } }
        val sup = FloatArray(w); val lean = IntArray(w)
        for (s in -12..12) for (x in 0 until w) {
            var n = 0; for (b in 0 until blocks) { val xx = x + ((b / (blocks - 1f) - 0.5f) * s).roundToInt(); if (xx in 0 until w && peak[b][xx]) n++ }
            val f = n / blocks.toFloat(); if (f > sup[x] || (f == sup[x] && abs(s) < abs(lean[x]))) { sup[x] = f; lean[x] = s }
        }
        fun cut(x: Int, lean: Int): Quad {
            val u = at((x - lean / 2.0) / w, 0.0); val z = at((x + lean / 2.0) / w, 1.0)
            return when (outer) { 1 -> Quad(quad.tl, u, z, quad.bl); 3 -> Quad(z, quad.tr, quad.br, u); 0 -> Quad(u, z, quad.br, quad.bl); else -> Quad(quad.tl, quad.tr, u, z) }
        }
        val lines = ArrayList<Int>()
        for (x in (0 until w).sortedByDescending { sup[it] }) { if (sup[x] < 0.62f) break; if (lines.none { abs(it - x) < 3 }) lines += x }
        lines.sort()
        // How much a column changes from top to bottom: a margin does not.
        val change = FloatArray(w) { x ->
            var t = 0f
            for (k in c) { val mean = FloatArray(blocks) { b -> var z = 0f; for (r in 0 until rows) z += k[(b * rows + r) * w + x]; z / rows }; val m = mean.average().toFloat(); for (z in mean) t += (z - m) * (z - m) }
            sqrt(t / (3 * blocks))
        }
        for (x in lines) {
            if (x < w * 0.30f || x > w - 6) continue
            val more = lines.count { it > x && it <= x + 58 && it < w - 3 }
            val before = (x - 14 until x - 3).map { change[it] }.sorted()
            if ((before[before.size / 2] < 20 && more >= 2) || more >= 4) {
                return cut(x - 1, lean[x])
            }
        }
        return afterMargin(c, w, h, blocks)?.let { cut(it.first, it.second) }
    }

    /**
     * Speckled or slanted leaves show no clear lines. But the page ends with a plain margin, and from there on to the side
     * nothing is plain any more. Column in the middle of the height and how far it leans, or null.
     */
    private fun afterMargin(c: Array<FloatArray>, w: Int, h: Int, blocks: Int): Pair<Int, Int>? {
        val rows = h / blocks
        val mean = Array(3) { Array(blocks) { FloatArray(w) } }; val rough = Array(blocks) { FloatArray(w) }
        for (k in 0..2) for (b in 0 until blocks) for (x in 0 until w) {
            var t = 0f; var tt = 0f; for (r in 0 until rows) { val v = c[k][(b * rows + r) * w + x]; t += v; tt += v * v }
            mean[k][b][x] = t / rows; rough[b][x] += max(0f, tt / rows - (t / rows) * (t / rows)) / 3
        }
        var best: Pair<Int, Int>? = null; var most = 0f; val change = FloatArray(w)
        for (s in -40..40 step 2) {
            for (x in 0 until w) {
                var n = 0; var ro = 0f; val t = FloatArray(3); val tt = FloatArray(3)
                for (b in 0 until blocks) { val xx = x + ((b / (blocks - 1f) - 0.5f) * s).roundToInt(); if (xx !in 0 until w) continue; n++; ro += rough[b][xx]; for (k in 0..2) { val v = mean[k][b][xx]; t[k] += v; tt[k] += v * v } }
                change[x] = if (n < blocks * 0.6f) Float.NaN else sqrt(ro / n + (0..2).sumOf { max(0f, tt[it] / n - (t[it] / n) * (t[it] / n)).toDouble() }.toFloat() / 3)
            }
            // At least 3 % of the page, or 1 % when it runs along the side; less is only the rim of the outline.
            for (x in w / 2..(if (abs(s) <= 14) w * 19 / 20 else w * 5 / 6)) {
                var top = 0f; var sum = 0f; for (i in x - 13 until x - 1) { val v = change[i]; if (v.isNaN()) { top = 99f; break }; top = max(top, v); sum += v }
                if (top >= 13f) continue
                sum /= 12
                var o = 0f; for (i in x + 2 until x + 10) o += change[i]; o /= 8
                if (o.isNaN() || o <= 19f || o <= 2 * sum || o - 1.5f * sum <= most) continue
                // A plain strip further out is the real margin: then this was only a gap between pictures.
                var plain = false; var i = x + 2
                while (i + 8 <= w - 3 && !plain) { var t = 0f; for (j in i until i + 8) t += change[j]; if (t / 8 < 15f) plain = true; i++ }
                if (!plain) { most = o - 1.5f * sum; best = x to s }
            }
        }
        return best
    }
}
