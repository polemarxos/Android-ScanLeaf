package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The outline of a page has four straight sides, paper does not: at a bent edge, a round corner or a fold some table shows.
 * Walks in from every side and paints the table with the colour of the paper next to it.
 */
object Trim {
    private const val N = 160
    private const val OUT = 0.05
    private const val DEEP = 0.14

    /** Changes [photo]. [bound]: side that has no table next to it but the other page (0 top, 1 right, 2 bottom, 3 left). Returns how much was painted, 0..1 of the page. */
    fun clean(photo: Img, quad: Quad, bound: Int = -1): Float {
        if (quad == Quad.FULL) return 0f
        val small = photo.shrinkTo(1100)
        val m = Homography.toQuad(quad.scale(small.w.toFloat(), small.h.toFloat()))
        val depth = arrayOfNulls<FloatArray>(4); val paint = arrayOfNulls<IntArray>(4)
        val table = table(small, quad)
        val net = Mask.of(small, quad)
        for (side in 0..3) if (side != bound) { val r = walk(small, m, side, table, true)?.takeIf { it.even } ?: net?.let { seen(small, m, side, it) }; if (r != null) { depth[side] = r.depth; paint[side] = r.color } }
        if (depth.all { it == null }) return 0f
        return paint(photo, quad, depth, paint)
    }

    /** What the network takes for paper, close around the page. */
    private class Mask(val m: FloatArray, val x: Float, val y: Float, val w: Float, val h: Float) {
        /** At a point of the photo, 0..1. */
        fun at(u: Float, v: Float): Float { val n = PageNet.SIDE; val a = ((u - x) / w * n).toInt(); val b = ((v - y) / h * n).toInt(); return if (a in 0 until n && b in 0 until n) m[b * n + a] else 0f }

        companion object {
            fun of(p: Img, q: Quad): Mask? {
                val l = q.points; val x0 = l.minOf { it.x }; val x1 = l.maxOf { it.x }; val y0 = l.minOf { it.y }; val y1 = l.maxOf { it.y }; val mx = 0.08f * (x1 - x0); val my = 0.08f * (y1 - y0)
                val a = floatArrayOf(max(0f, x0 - mx), max(0f, y0 - my), min(1f, x1 + mx), min(1f, y1 + my))
                return PageNet.mask(p, a)?.let { Mask(it, a[0], a[1], a[2] - a[0], a[3] - a[1]) }
            }
        }
    }

    /** The bent edge as the network sees it, for pages whose colour is too much like the table's (black comics on a dark blanket); null when the side is straight or no single colour runs along it. */
    private fun seen(p: Img, m: Homography, side: Int, net: Mask): Edge? {
        val step = 0.002; val most = (0.10 / step).toInt()
        val raw = IntArray(N) { k -> var i = 0
            fun on(i: Int): Boolean { val (u, v) = place(side, (k + 0.5) / N, i * step); val q = m.map(u, v); return net.at(q.x / p.w, q.y / p.h) > 0.5f }
            while (i <= most && !(on(i) && on(i + 2))) i++
            i }
        // Deeper than paper bends: the network is not sure here.
        if (raw.count { it > most } > N / 10) return null
        val even = FloatArray(N) { k -> val l = (max(0, k - 5)..min(N - 1, k + 5)).map { raw[it] }.sorted(); l[l.size / 2].toFloat() }
        val deep = FloatArray(N) { k -> val l = max(0, k - 3)..min(N - 1, k + 3); var t = 0f; for (z in l) t += even[z]; t / l.count() }
        if (deep.max() * step < 0.006) return null
        val color = IntArray(N) { k -> val l = ArrayList<Int>()
            for (kk in max(0, k - 5)..min(N - 1, k + 5)) for (z in 3..8) { val (u, v) = place(side, (kk + 0.5) / N, (deep[k] + z) * step); val q = m.map(u, v); val x = q.x.toInt(); val y = q.y.toInt(); if (x in 0 until p.w && y in 0 until p.h) l += p[x, y] }
            if (l.isEmpty()) 0 else { l.sortBy { Img.luma(it) }; l[l.size / 2] } }
        val ok = (0..2).all { c -> val v = color.map { it shr (16 - 8 * c) and 255 }.sorted(); v[N * 9 / 10] - v[N / 10] < 60 }
        if (!ok) return null
        // One colour runs along the side: places that show another one (a picture close to the edge, a bit of blanket) take the usual one.
        val mid = IntArray(3) { c -> color.map { it shr (16 - 8 * c) and 255 }.sorted()[N / 2] }
        val calm = IntArray(N) { k -> if ((0..2).all { c -> abs((color[k] shr (16 - 8 * c) and 255) - mid[c]) < 14 }) color[k] else Img.rgb(mid[0], mid[1], mid[2]) }
        // A little more than seen: the rim of the paper is half shadow.
        return Edge(FloatArray(N) { ((deep[it] + 2.2f) * step).toFloat() }, calm, true)
    }

    /** [even]: the page has one and the same colour all along the side, so the table can be painted with it. */
    class Edge(val depth: FloatArray, val color: IntArray, val even: Boolean)

    /** Darkest and lightest colour of the table, seen at the border of the photo; null when the page fills the photo. */
    fun table(p: Img, quad: Quad): Array<IntArray>? {
        val back = Homography.toQuad(quad); val l = ArrayList<Int>(); val s = max(2, max(p.w, p.h) / 160)
        fun add(x: Int, y: Int) { val c = back.inverse(Pt((x + 0.5f) / p.w, (y + 0.5f) / p.h)); if (c.x < -0.03f || c.y < -0.03f || c.x > 1.03f || c.y > 1.03f) l += p[x, y] }
        for (d in 0..2) { val e = 2 + d * s; for (x in 0 until p.w step s) { add(x, e); add(x, p.h - 1 - e) }; for (y in 0 until p.h step s) { add(e, y); add(p.w - 1 - e, y) } }
        if (l.size < 120) return null
        return Array(3) { c -> val v = l.map { it shr (16 - 8 * c) and 255 }.sorted(); intArrayOf(v[v.size / 12], v[v.size * 11 / 12]) }
    }

    fun place(side: Int, s: Double, d: Double) = when (side) { 0 -> s to d; 1 -> 1 - d to s; 2 -> s to 1 - d; else -> d to s }

    /** For every place along a side: how far in the table reaches, and the colour of the paper there. */
    fun walk(p: Img, m: Homography, side: Int, border: Array<IntArray>?, paint: Boolean = false): Edge? {
        val step = 0.0025; val count = ((OUT + DEEP + 0.03) / step).toInt()
        // Rows from outside to inside; three points across make grain and thin threads quieter.
        val rows = Array(N) { k -> IntArray(count) { i ->
            var r = 0; var g = 0; var b = 0; var n = 0
            for (j in -1..1) {
                val (u, v) = place(side, (k + 0.5 + j * 0.3) / N, -OUT + i * step)
                val q = m.map(u, v); val x = q.x.toInt(); val y = q.y.toInt()
                if (x in 0 until p.w && y in 0 until p.h) { val c = p[x, y]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++ }
            }
            if (n == 0) 0 else Img.rgb(r / n, g / n, b / n)
        } }
        val zero = (OUT / step).roundToInt(); val ring = zero * 7 / 10
        val far = IntArray(N) { -1 }; val dark = BooleanArray(N)
        for (k in 0 until N) {
            // What the table looks like near here: all colours outside of the outline, a little along the side.
            val lo = IntArray(3); val hi = IntArray(3); var some = 0
            for (c in 0..2) {
                val l = ArrayList<Int>()
                for (kk in max(0, k - 8)..min(N - 1, k + 8) step 2) for (i in 0 until ring step 2) if (rows[kk][i] != 0) l += rows[kk][i] shr (16 - 8 * c) and 255
                some = l.size; if (some < 24) break
                l.sort(); lo[c] = l[l.size / 12]; hi[c] = l[l.size * 11 / 12]
            }
            if (some < 24) continue
            // What lies outside here must be the table, not the margin of a page that was cut too small.
            if (border != null && (0..2).any { c -> val v = (lo[c] + hi[c]) / 2; v < border[c][0] * 0.55f - 25 || v > border[c][1] + 25 }) continue
            // The page throws a shadow on the table: darker is still table.
            fun table(c: Int): Boolean { val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                return r in (lo[0] * 0.55f - 10).toInt()..hi[0] + 12 && g in (lo[1] * 0.55f - 10).toInt()..hi[1] + 12 && b in (lo[2] * 0.55f - 10).toInt()..hi[2] + 12 }
            // In from the outside until the paper begins. Print close to the edge is as dark as the table: the first bit of paper counts.
            var i = 0; var end = -1; var other = 0
            while (i < count) { if (rows[k][i] == 0 || table(rows[k][i])) { other = 0 } else if (++other == 2) { end = i - 1; break }; i++ }
            if (end < 0 || end > ((OUT + DEEP) / step).toInt()) continue
            val inside = (end + 2..min(count - 1, end + 9)).map { rows[k][it] }.sortedBy { Img.luma(it) }
            val c = inside[inside.size / 2]
            if ((0..2).all { abs((c shr (16 - 8 * it) and 255) - (lo[it] + hi[it]) / 2) < 28 }) continue
            // Painting needs plain light paper, or plain black, clearly unlike the table. Otherwise it could be a drawing behind a margin that looks like the table.
            val out = (lo[0] + hi[0] + 2 * (lo[1] + hi[1]) + lo[2] + hi[2]) / 8; val l = Img.luma(c)
            if (paint && !(l >= 105 && l - out >= 28) && !(l < 60 && out - l >= 50)) continue
            dark[k] = l < out
            far[k] = end
        }
        // Black only for a page with a black margin all along this side; dark spots next to a light margin are drawings.
        if (paint && dark.count { it } < N * 0.75f) for (k in 0 until N) if (dark[k]) far[k] = -1
        if (far.count { it >= 0 } < N * 0.3f) return null
        // The edge of paper is an even line: places that disagree with their neighbours take theirs, gaps are bridged only when short.
        val even = IntArray(N) { k -> val l = (max(0, k - 4)..min(N - 1, k + 4)).map { far[it] }.filter { it >= 0 }.sorted(); if (l.size < 4) -1 else l[l.size * 2 / 5] }
        val depth = FloatArray(N) { k -> if (even[k] < 0) -9f else {
            val own = if (far[k] >= 0 && abs(far[k] - even[k]) <= 3) far[k] else even[k]
            // A hair more: the rim of the paper is half shadow.
            (-OUT + (own + 0.8) * step).toFloat()
        } }
        val color = IntArray(N) { k ->
            val i = even[k]; if (i < 0) 0 else {
                val l = ArrayList<Int>(); for (kk in max(0, k - 5)..min(N - 1, k + 5)) for (z in i + 4..min(count - 1, i + 12)) l += rows[kk][z]
                l.sortBy { Img.luma(it) }; l[l.size * 3 / 4]
            }
        }
        // The edge of paper has no holes: between two sure places it runs straight on, and a little past the last one.
        val sure = (0 until N).filter { even[it] >= 0 }
        for ((a, b) in sure.zipWithNext()) if (b - a in 2..N / 5) for (k in a + 1 until b) { val t = (k - a) / (b - a).toFloat(); depth[k] = depth[a] * (1 - t) + depth[b] * t; color[k] = color[if (t < 0.5f) a else b] }
        if (sure[0] <= N / 16) for (k in 0 until sure[0]) { depth[k] = depth[sure[0]]; color[k] = color[sure[0]] }
        if (sure.last() >= N - 1 - N / 16) for (k in sure.last() + 1 until N) { depth[k] = depth[sure.last()]; color[k] = color[sure.last()] }
        // At a picture that runs to the edge there is no single colour to paint with.
        val even2 = sure.count { k -> val near = (max(0, k - 14)..min(N - 1, k + 14)).filter { even[it] >= 0 }
            (0..2).all { c -> val v = near.map { color[it] shr (16 - 8 * c) and 255 }.sorted(); abs((color[k] shr (16 - 8 * c) and 255) - v[v.size / 2]) < 22 } }
        val all = (0..2).all { c -> val v = sure.map { color[it] shr (16 - 8 * c) and 255 }.sorted(); v[v.size * 9 / 10] - v[v.size / 10] < 75 }
        return Edge(depth, color, all && even2 > sure.size * 0.8f)
    }

    private fun paint(p: Img, quad: Quad, depth: Array<FloatArray?>, color: Array<IntArray?>): Float {
        val q = quad.scale(p.w.toFloat(), p.h.toFloat()); val back = Homography.toQuad(q)
        val pts = q.points; val pad = 0.06f * max(p.w, p.h)
        val x0 = (pts.minOf { it.x } - pad).toInt().coerceAtLeast(0); val x1 = (pts.maxOf { it.x } + pad).toInt().coerceAtMost(p.w - 1)
        val y0 = (pts.minOf { it.y } - pad).toInt().coerceAtLeast(0); val y1 = (pts.maxOf { it.y } + pad).toInt().coerceAtMost(p.h - 1)
        val done = java.util.concurrent.atomic.AtomicInteger()
        rows(y1 - y0 + 1) { yy ->
            val y = y0 + yy; var n = 0
            for (x in x0..x1) {
                val c = back.inverse(Pt(x + 0.5f, y + 0.5f))
                if (c.x < -OUT || c.y < -OUT || c.x > 1 + OUT || c.y > 1 + OUT) continue
                if (c.x > DEEP && c.x < 1 - DEEP && c.y > DEEP && c.y < 1 - DEEP) continue
                for (s in 0..3) {
                    val dl = depth[s] ?: continue
                    val along: Float; val d: Float
                    when (s) { 0 -> { along = c.x; d = c.y }; 1 -> { along = c.y; d = 1 - c.x }; 2 -> { along = c.x; d = 1 - c.y }; else -> { along = c.y; d = c.x } }
                    if (d > DEEP) continue
                    val t = along * N - 0.5f; val k = t.toInt().coerceIn(0, N - 2); val f = (t - k).coerceIn(0f, 1f)
                    val a = dl[k]; val b = dl[k + 1]
                    val far = if (a < -1) b else if (b < -1) a else a * (1 - f) + b * f
                    if (far > -1 && d < far) { p.px[y * p.w + x] = color[s]!!.let { l -> if (dl[k] > -1) l[k] else l[k + 1] }; if (d > 0 && along in 0f..1f) n++; break }
                }
            }
            done.addAndGet(n)
        }
        return done.get() / q.area()
    }
}
