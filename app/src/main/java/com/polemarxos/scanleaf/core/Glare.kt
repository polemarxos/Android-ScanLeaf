package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Takes reflections off glossy paper with a second photo from a slightly different angle: the shine moves, the print does not.
 * The second photo is laid exactly over the first (also on bent pages), and where the first one shines, the second one is used.
 */
object Glare {
    /** The page [qa] of photo [a] found again in [b]: the best of [found], in any direction. Null when it is another page. */
    fun match(a: Img, qa: Quad, b: Img, found: List<Quad>): Quad? {
        val one = plain(a.shrinkTo(1000), qa); val small = b.shrinkTo(1000); var best: Quad? = null; var most = 0f
        for (q in found + qa) {
            var r = q
            repeat(4) {
                val two = plain(small, r); var s = 0f; var both = 0f
                // The light and drawing as a whole, or the print alone: strong shine upsets the first, large black areas the second.
                for (k in 0..1) { var t = 0f; for (i in one[k].indices) t += one[k][i] * two[k][i]; s = max(s, t / one[k].size); both += t / one[k].size }
                // People hold the phone the same way for both photos: another direction must be clearly better.
                val turn = (r.tr.x - r.tl.x) * (qa.tr.x - qa.tl.x) + (r.tr.y - r.tl.y) * (qa.tr.y - qa.tl.y); val level = abs((r.tr.x - r.tl.x) * (qa.tr.y - qa.tl.y) - (r.tr.y - r.tl.y) * (qa.tr.x - qa.tl.x))
                if (turn > level) both += 0.35f
                if (s > 0.42f && both > most) { most = both; best = r }
                r = Quad(r.tr, r.br, r.bl, r.tl)
            }
        }
        return best
    }

    /** The page small and soft, mean 0 and spread 1: once its light and drawing, once only what is darker than the paper around it. */
    private fun plain(p: Img, q: Quad): List<FloatArray> {
        val w = 72; val h = 96; val s = Warp.sample(p, q.scale(p.w.toFloat(), p.h.toFloat()), w * 4, h * 4)
        val full = FloatArray(s.px.size) { Img.luma(s.px[it]).toFloat() }
        val paper = Detector.spread(Detector.spread(full, s.w, s.h, 7, true), s.w, s.h, 7, false)
        fun small(f: (Int) -> Float): FloatArray { val o = FloatArray(w * h); for (y in 0 until h) for (x in 0 until w) { var t = 0f; for (dy in 0..3) for (dx in 0..3) t += f((y * 4 + dy) * s.w + x * 4 + dx); o[y * w + x] = t / 16 }; return o }
        fun norm(d: FloatArray): FloatArray { val m = d.average().toFloat(); val e = sqrt(d.sumOf { ((it - m) * (it - m)).toDouble() } / d.size).toFloat() + 1e-3f; return FloatArray(d.size) { (d[it] - m) / e } }
        val l = Detector.smooth(small { min(205f, full[it]) }, w, h, 2); val wide = Detector.smooth(l, w, h, 60)
        return listOf(norm(FloatArray(l.size) { l[it] - wide[it] }), Detector.smooth(small { min(60f, paper[it] - full[it]) }, w, h, 2).let { k -> val far = Detector.smooth(k, w, h, 40); norm(FloatArray(k.size) { k[it] - far[it] }) })
    }

    private const val GX = 13
    private const val GY = 17

    /** Changes [a]. Returns how much of the page was taken from [b], 0..1, or -1 when the two do not fit each other. */
    fun merge(a: Img, qa: Quad, b: Img, qb: Quad): Float {
        val ha = Homography.toQuad(qa.scale(a.w.toFloat(), a.h.toFloat())); val hb = Homography.toQuad(qb.scale(b.w.toFloat(), b.h.toFloat()))
        val ratio = Warp.aspect(qa.scale(a.w.toFloat(), a.h.toFloat()), a.w, a.h).toFloat().coerceIn(0.4f, 2.5f)
        val dx = FloatArray(GX * GY); val dy = FloatArray(GX * GY)
        // Coarse first, then fine.
        var sure = 0
        for ((long, half, reach) in listOf(Triple(420, 26, 20), Triple(1300, 34, 9))) {
            val w = if (ratio > 1) long else (long * ratio).roundToInt(); val h = if (ratio > 1) (long / ratio).roundToInt() else long
            val la = luma(take(a, ha, w, h, null, null)); val lb = luma(take(b, hb, w, h, dx, dy))
            val mx = FloatArray(GX * GY); val my = FloatArray(GX * GY); val c = FloatArray(GX * GY)
            rows(GY) { gy -> for (gx in 0 until GX) block(la, lb, w, h, (gx * (w - 1f) / (GX - 1)).roundToInt(), (gy * (h - 1f) / (GY - 1)).roundToInt(), half, reach)?.let { (x, y, s) -> val i = gy * GX + gx; mx[i] = x / w; my[i] = y / h; c[i] = s } }
            sure = c.count { it > 0 }; if (sure < 8) return -1f
            even(mx, c); even(my, c)
            for (i in dx.indices) { dx[i] += mx[i]; dy[i] += my[i] }
        }
        // How much brighter the first photo is, place by place.
        val w = if (ratio > 1) 1100 else (1100 * ratio).roundToInt(); val h = if (ratio > 1) (1100 / ratio).roundToInt() else 1100
        val pa = take(a, ha, w, h, null, null); val pb = take(b, hb, w, h, dx, dy)
        val gain = gains(pa, pb)
        val la = luma(pa); val lb = luma(pb); val d = FloatArray(w * h)
        rows(h) { y -> for (x in 0 until w) { val i = y * w + x; d[i] = la[i] - lb[i] * gain.at(3, (x + 0.5f) / w, (y + 0.5f) / h) } }
        // Print that is off by a hair is brighter on one side and darker on the other: it cancels out here, shine does not.
        val even = Detector.smooth(d, w, h, 7)
        // Shine only adds light. Next to it a little more is taken, so no bright rim is left.
        val hot = Detector.spread(FloatArray(w * h) { ((even[it] - 13f) / 16f).coerceIn(0f, 1f) }, w, h, 3, true)
        val use = Detector.smooth(hot, w, h, 5)
        val part = use.count { it > 0.5f } / use.size.toFloat()
        // Nearly everything "shines": then the light changed, or it is another page.
        if (part > 0.6f) return -1f
        if (part < 0.0005f) return 0f

        val pts = qa.scale(a.w.toFloat(), a.h.toFloat()).points
        val rim = (0.04f * max(a.w, a.h)).toInt()
        val y0 = (pts.minOf { it.y }.toInt() - rim).coerceIn(0, a.h - 1); val y1 = (pts.maxOf { it.y }.toInt() + rim).coerceIn(0, a.h - 1); val x0 = (pts.minOf { it.x }.toInt() - rim).coerceIn(0, a.w - 1); val x1 = (pts.maxOf { it.x }.toInt() + rim).coerceIn(0, a.w - 1)
        val m = hb.values()
        rows(y1 - y0 + 1) { yy ->
            val y = y0 + yy
            for (x in x0..x1) {
                val c = ha.inverse(Pt(x + 0.5f, y + 0.5f)); if (c.x < -0.04f || c.y < -0.04f || c.x > 1.04f || c.y > 1.04f) continue
                val k = lookup(use, w, h, c.x, c.y); if (k < 0.02f) continue
                val u = c.x + node(dx, c.x, c.y).toDouble(); val v = c.y + node(dy, c.x, c.y).toDouble()
                val z = m[6] * u + m[7] * v + m[8]; val q = sample(b, (m[0] * u + m[1] * v + m[2]) / z - 0.5, (m[3] * u + m[4] * v + m[5]) / z - 0.5)
                val i = y * a.w + x; val p = a.px[i]
                fun other(s: Int, g: Int) = min(255f, (q shr s and 255) * gain.at(g, c.x, c.y))
                val r = other(16, 0); val g = other(8, 1); val bl = other(0, 2)
                // Shine only adds light: what is brighter in the second photo is not the page under it.
                if (0.299f * r + 0.587f * g + 0.114f * bl > Img.luma(p) + 2f) continue
                fun ch(s: Int, n: Float): Int { val o = p shr s and 255; return clamp255((o + (n - o) * k).roundToInt()) }
                a.px[i] = Img.rgb(ch(16, r), ch(8, g), ch(0, bl))
            }
        }
        return part
    }

    /** The page flat, w x h; with the shifts of the grid when given. */
    private fun take(p: Img, hm: Homography, w: Int, h: Int, dx: FloatArray?, dy: FloatArray?): Img {
        val s = max(1.0, p.w.toDouble() * 0.5 / w); val src = if (s > 1.6) p.shrinkTo((max(p.w, p.h) / s).roundToInt()) else p
        val fx = src.w / p.w.toDouble(); val fy = src.h / p.h.toDouble(); val m = hm.values(); val o = Img(w, h)
        rows(h) { y -> for (x in 0 until w) {
            val cu = (x + 0.5f) / w; val cv = (y + 0.5f) / h
            val u = cu + (if (dx != null) node(dx, cu, cv) else 0f).toDouble(); val v = cv + (if (dy != null) node(dy, cu, cv) else 0f).toDouble()
            val z = m[6] * u + m[7] * v + m[8]
            o.px[y * w + x] = sample(src, (m[0] * u + m[1] * v + m[2]) / z * fx - 0.5, (m[3] * u + m[4] * v + m[5]) / z * fy - 0.5)
        } }
        return o
    }

    private fun luma(p: Img) = FloatArray(p.px.size) { Img.luma(p.px[it]).toFloat() }

    private fun sample(p: Img, x: Double, y: Double): Int {
        val fx = x.coerceIn(0.0, p.w - 1.0); val fy = y.coerceIn(0.0, p.h - 1.0); val xi = fx.toInt(); val yi = fy.toInt()
        val ax = ((fx - xi) * 256).toInt(); val ay = ((fy - yi) * 256).toInt(); val x1 = min(p.w - 1, xi + 1); val r0 = yi * p.w; val r1 = min(p.h - 1, yi + 1) * p.w
        val a = p.px[r0 + xi]; val b = p.px[r0 + x1]; val c = p.px[r1 + xi]; val d = p.px[r1 + x1]
        fun ch(s: Int) = ((a shr s and 255) * (256 - ax) * (256 - ay) + (b shr s and 255) * ax * (256 - ay) + (c shr s and 255) * (256 - ax) * ay + (d shr s and 255) * ax * ay) shr 16
        return Img.rgb(ch(16), ch(8), ch(0))
    }

    private fun node(a: FloatArray, u: Float, v: Float) = lookup(a, GX, GY, u, v, true)

    private fun lookup(a: FloatArray, w: Int, h: Int, u: Float, v: Float, corners: Boolean = false): Float {
        val fx = (if (corners) u * (w - 1) else u * w - 0.5f).coerceIn(0f, w - 1f); val fy = (if (corners) v * (h - 1) else v * h - 0.5f).coerceIn(0f, h - 1f)
        val x = min(w - 2, fx.toInt()); val y = min(h - 2, fy.toInt()); val ax = fx - x; val ay = fy - y; val i = y * w + x
        return (a[i] * (1 - ax) + a[i + 1] * ax) * (1 - ay) + (a[i + w] * (1 - ax) + a[i + w + 1] * ax) * ay
    }

    /** Where the surroundings of a point in [a] lie in [b]: shift and how sure (0..1), or null when nothing is to be seen there. */
    private fun block(a: FloatArray, b: FloatArray, w: Int, h: Int, cx: Int, cy: Int, half: Int, reach: Int): Triple<Float, Float, Float>? {
        // Not beyond the page.
        val x0 = max(cx - half, 0); val x1 = min(cx + half, w - 1); val y0 = max(cy - half, 0); val y1 = min(cy + half, h - 1)
        val side = 2 * reach + 1; val s = FloatArray(side * side) { -1f }
        for (oy in -reach..reach) for (ox in -reach..reach) {
            var n = 0; var sa = 0f; var sb = 0f; var saa = 0f; var sbb = 0f; var sab = 0f
            var y = y0
            while (y <= y1) { val yb = y + oy; if (yb in 0 until h) { var x = x0; while (x <= x1) { val xb = x + ox
                if (xb in 0 until w) { val p = a[y * w + x]; val q = b[yb * w + xb]
                    // Burnt places say nothing about where they are.
                    if (p < 240f && q < 240f) { n++; sa += p; sb += q; saa += p * p; sbb += q * q; sab += p * q } }
                x += 2 } }; y += 2 }
            if (n < 150) continue
            val va = saa - sa * sa / n; val vb = sbb - sb * sb / n
            if (va < 60f * n || vb < 40f * n) continue
            s[(oy + reach) * side + ox + reach] = (sab - sa * sb / n) / sqrt(va * vb)
        }
        val k = s.indices.maxByOrNull { s[it] - 0.0006f * (abs(it % side - reach) + abs(it / side - reach)) }!!
        val bx = k % side; val by = k / side; val top = s[k]
        if (top < 0.6f || bx == 0 || by == 0 || bx == side - 1 || by == side - 1) return null
        fun peak(l: Float, r: Float): Float { val z = l - 2 * top + r; return if (l < -0.5f || r < -0.5f || abs(z) < 1e-6f) 0f else ((l - r) / (2 * z)).coerceIn(-0.5f, 0.5f) }
        return Triple(bx - reach + peak(s[k - 1], s[k + 1]), by - reach + peak(s[k - side], s[k + side]), ((top - 0.55f) / 0.4f).coerceIn(0.05f, 1f))
    }

    /** Fills the places that are not sure from those around, and takes out single slips. */
    private fun even(a: FloatArray, c: FloatArray) {
        val ok = c.copyOf()
        for (y in 0 until GY) for (x in 0 until GX) { val i = y * GX + x; if (c[i] <= 0) continue
            val l = ArrayList<Float>(); for (yy in max(0, y - 2)..min(GY - 1, y + 2)) for (xx in max(0, x - 2)..min(GX - 1, x + 2)) if (c[yy * GX + xx] > 0) l += a[yy * GX + xx]
            l.sort(); if (l.size < 3 || abs(a[i] - l[l.size / 2]) > 0.012f) ok[i] = 0f }
        val seen = a.indices.filter { ok[it] > 0 }.map { a[it] }.sorted(); val mid = if (seen.isEmpty()) 0f else seen[seen.size / 2]
        val v = FloatArray(a.size) { if (ok[it] > 0) a[it] else mid }
        repeat(300) { for (y in 0 until GY) for (x in 0 until GX) {
            var t = 0f; var n = 0; if (x > 0) { t += v[y * GX + x - 1]; n++ }; if (x < GX - 1) { t += v[y * GX + x + 1]; n++ }; if (y > 0) { t += v[(y - 1) * GX + x]; n++ }; if (y < GY - 1) { t += v[(y + 1) * GX + x]; n++ }
            val i = y * GX + x; val k = ok[i] * 1.6f; v[i] = (a[i] * k + t / n) / (k + 1)
        } }
        v.copyInto(a)
    }

    /** Light of the first photo divided by that of the second: 3 colours and brightness, on a coarse grid. */
    private class Gains(val g: Array<FloatArray>) { fun at(k: Int, u: Float, v: Float) = lookup(g[k], CX, CY, u, v) }
    private const val CX = 9
    private const val CY = 12

    private fun gains(a: Img, b: Img): Gains {
        val w = a.w; val h = a.h
        fun part(p: Int, k: Int) = if (k == 3) Img.luma(p) else p shr (16 - 8 * k) and 255
        return Gains(Array(4) { k ->
            val cell = Array(CX * CY) { ArrayList<Float>() }; val all = ArrayList<Float>()
            for (y in 0 until h step 3) for (x in 0 until w step 3) { val p = part(a.px[y * w + x], k); val q = part(b.px[y * w + x], k); if (p in 25..250 && q in 25..250) { val r = p / q.toFloat(); cell[y * CY / h * CX + x * CX / w] += r; all += r } }
            all.sort(); val mid = if (all.size < 50) 1f else all[all.size / 2]
            // The darker ones count: shine in the first photo makes the quotient larger.
            val g = FloatArray(CX * CY) { cell[it].let { l -> if (l.size < 60) mid else { l.sort(); l[l.size * 4 / 10] } }.coerceIn(mid * 0.82f, mid * 1.12f) }
            val e = FloatArray(g.size) { i -> val l = ArrayList<Float>(); for (yy in max(0, i / CX - 1)..min(CY - 1, i / CX + 1)) for (xx in max(0, i % CX - 1)..min(CX - 1, i % CX + 1)) l += g[yy * CX + xx]; l.sort(); l[l.size / 2] }
            Detector.smooth(e, CX, CY, 1)
        })
    }
}
