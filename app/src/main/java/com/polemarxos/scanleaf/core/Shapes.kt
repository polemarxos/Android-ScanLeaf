package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** From the network's mask to four sides. */
object Shapes {
    /** [quad] in 0..1 of the mask; [score] = how well it covers the mask (1 = exactly). */
    class Shape(val quad: Quad, val score: Float, val size: Int)

    /** The sheets in the mask, largest first. [one]: everything found belongs together (an open book). */
    fun find(m: FloatArray, w: Int, h: Int, one: Boolean = false): List<Shape> {
        val label = IntArray(w * h); val stack = IntArray(w * h); val parts = ArrayList<IntArray>()
        for (s in m.indices) {
            if (label[s] != 0 || m[s] <= 0.5f) continue
            var top = 0; stack[top++] = s; label[s] = parts.size + 1; val all = IntArrayList()
            while (top > 0) {
                val i = stack[--top]; all.add(i); val x = i % w; val y = i / w
                fun go(j: Int) { if (label[j] == 0 && m[j] > 0.5f) { label[j] = parts.size + 1; stack[top++] = j } }
                if (x > 0) go(i - 1)
                if (x < w - 1) go(i + 1)
                if (y > 0) go(i - w)
                if (y < h - 1) go(i + w)
            }
            parts += all.toArray()
        }
        val most = parts.maxOfOrNull { it.size } ?: return emptyList()
        if (most < 0.004f * w * h) return emptyList()
        val large = parts.filter { it.size > (if (one) 0.25f else 0.30f) * most }.sortedByDescending { it.size }.take(4)
        return if (one) listOfNotNull(shape(large.flatMap { it.asList() }.toIntArray(), m, w, h)) else large.mapNotNull { shape(it, m, w, h) }
    }

    private class IntArrayList { private var a = IntArray(256); private var n = 0; fun add(v: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }; fun toArray() = a.copyOf(n) }

    private fun shape(part: IntArray, m: FloatArray, w: Int, h: Int): Shape? {
        val on = BooleanArray(w * h); for (i in part) on[i] = true
        val rim = ArrayList<Pt>()
        for (i in part) { val x = i % w; val y = i / w; if (x == 0 || y == 0 || x == w - 1 || y == h - 1 || !on[i - 1] || !on[i + 1] || !on[i - w] || !on[i + w]) rim += Pt(x.toFloat(), y.toFloat()) }
        val hull = hull(rim); if (hull.size < 3) return null
        val first = listOfNotNull(four(hull), box(hull))
        // The mask of this part alone, with its soft rim.
        val soft = FloatArray(w * h); var sum = 0f
        for (i in part) { val x = i % w; val y = i / w; for (dy in -2..2) for (dx in -2..2) { val u = x + dx; val v = y + dy; if (u in 0 until w && v in 0 until h) { val j = v * w + u; if (soft[j] == 0f && m[j] > 0f) { soft[j] = m[j]; sum += m[j] } } } }
        var best: Quad? = null; var top = 0f
        for (q in first + first.mapNotNull { lines(it, rim, w, h) }) { if (!q.isConvex()) continue; val v = covers(q, soft, sum, w, h); if (v > top) { top = v; best = q } }
        val q = best ?: return null
        return Shape(Quad.sorted(q.points.map { Pt(((it.x + 0.5f) / w).coerceIn(0f, 1f), ((it.y + 0.5f) / h).coerceIn(0f, 1f)) }), top, part.size)
    }

    /** Common part of quad and mask against both together. */
    private fun covers(q: Quad, m: FloatArray, sum: Float, w: Int, h: Int): Float {
        val p = q.points; var inside = 0f; var n = 0; val xs = FloatArray(4)
        for (y in 0 until h) {
            var k = 0
            for (i in 0..3) { val a = p[i]; val b = p[(i + 1) % 4]; if ((a.y > y) != (b.y > y)) xs[k++] = a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y) }
            if (k < 2) continue
            val l = max(0, kotlin.math.ceil(min(xs[0], xs[1])).toInt()); val r = min(w - 1, kotlin.math.floor(max(xs[0], xs[1])).toInt())
            for (x in l..r) { inside += m[y * w + x]; n++ }
        }
        return inside / max(1e-3f, n + sum - inside)
    }

    private fun cross(o: Pt, a: Pt, b: Pt) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun hull(l: List<Pt>): List<Pt> {
        val s = l.sortedWith(compareBy({ it.x }, { it.y }))
        fun half(p: List<Pt>): List<Pt> { val o = ArrayList<Pt>(); for (v in p) { while (o.size > 1 && cross(o[o.size - 2], o.last(), v) <= 0) o.removeAt(o.size - 1); o += v }; return o.dropLast(1) }
        return half(s) + half(s.reversed())
    }

    private fun meet(a: Pt, u: Pt, b: Pt, v: Pt): Pt? { val d = u.x * v.y - u.y * v.x; if (abs(d) < 1e-6f) return null; val k = ((b.x - a.x) * v.y - (b.y - a.y) * v.x) / d; return a + u * k }

    /** The outline with all but four sides taken away, always the one whose loss adds the least. */
    private fun four(hull: List<Pt>): Quad? {
        val p = hull.toMutableList(); if (p.size < 4) return null
        while (p.size > 4) {
            var least = Float.MAX_VALUE; var at = -1; var point: Pt? = null
            for (i in p.indices) {
                val a = p[(i + p.size - 1) % p.size]; val b = p[i]; val c = p[(i + 1) % p.size]; val d = p[(i + 2) % p.size]
                val x = meet(a, b - a, d, c - d) ?: continue
                if ((x.x - b.x) * (b.x - a.x) + (x.y - b.y) * (b.y - a.y) < -1e-3f || (x.x - c.x) * (c.x - d.x) + (x.y - c.y) * (c.y - d.y) < -1e-3f) continue
                val more = abs(cross(b, c, x)) / 2; if (more < least) { least = more; at = i; point = x }
            }
            val x = point ?: return null
            val j = (at + 1) % p.size; p[at] = x; p.removeAt(j)
        }
        return Quad.of(p)
    }

    /** The smallest rectangle around it. */
    private fun box(hull: List<Pt>): Quad? {
        var least = Float.MAX_VALUE; var best: Quad? = null
        for (i in hull.indices) {
            val a = hull[i]; val d = hull[(i + 1) % hull.size] - a; val l = hypot(d.x, d.y); if (l < 1e-3f) continue
            val u = Pt(d.x / l, d.y / l); val n = Pt(-u.y, u.x); val s = hull.map { it.x * u.x + it.y * u.y }; val t = hull.map { it.x * n.x + it.y * n.y }
            val area = (s.max() - s.min()) * (t.max() - t.min())
            if (area < least) { least = area; val at = { x: Float, y: Float -> u * x + n * y }; best = Quad(at(s.min(), t.min()), at(s.max(), t.min()), at(s.max(), t.max()), at(s.min(), t.max())) }
        }
        return best
    }

    /** Every side as the line through the rim there; round corners, bent parts and dents count little. */
    private fun lines(q: Quad, rim: List<Pt>, w: Int, h: Int): Quad? {
        var now = q
        val free = rim.filter { it.x > 1 && it.y > 1 && it.x < w - 2 && it.y < h - 2 }
        repeat(4) { round ->
            val p = now.points
            val l = List(4) { i ->
                val a = p[i]; val d = p[(i + 1) % 4] - a; val len = hypot(d.x, d.y) + 1e-6f; val u = Pt(d.x / len, d.y / len); val near = max(4f, 0.06f * len) / (1 + round * 0.5f)
                val on = free.filter { val x = it.x - a.x; val y = it.y - a.y; (x * u.x + y * u.y) / len in 0.08f..0.92f && abs(-x * u.y + y * u.x) < near }
                if (on.size < 8) return@List a to u
                val g = FloatArray(on.size) { 1f }; var c = a; var v = u
                repeat(4) {
                    var s = 0f; var mx = 0f; var my = 0f; for (k in on.indices) { s += g[k]; mx += g[k] * on[k].x; my += g[k] * on[k].y }
                    mx /= s; my /= s; var xx = 0f; var xy = 0f; var yy = 0f
                    for (k in on.indices) { val x = on[k].x - mx; val y = on[k].y - my; xx += g[k] * x * x; xy += g[k] * x * y; yy += g[k] * y * y }
                    val t = 0.5 * kotlin.math.atan2(2.0 * xy, (xx - yy).toDouble()); c = Pt(mx, my); v = Pt(kotlin.math.cos(t).toFloat(), kotlin.math.sin(t).toFloat())
                    for (k in on.indices) g[k] = 1 / max(1f, abs(-(on[k].x - mx) * v.y + (on[k].y - my) * v.x))
                }
                c to v
            }
            val o = List(4) { i -> val a = l[(i + 3) % 4]; val b = l[i]; meet(a.first, a.second, b.first, b.second) ?: return null }
            now = Quad.of(o)
        }
        return now
    }
}
