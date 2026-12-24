package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Takes reflections off glossy paper with one photo alone. Shine lies over the print like a bright veil: even the darkest ink under it is no longer dark.
 * Where the veil lets print through, it is taken away and the print comes back. Where it burnt the photo white nothing of the page is left;
 * those places get the colours from both sides, and words that stood there stay missing.
 */
object Shine {
    /** Changes [img] within [pages]. Returns the share of the area that shone, 0 when there was none. [asked]: the user sees shine, so softer shine counts as well. */
    fun clean(img: Img, pages: List<Quad>, asked: Boolean = false): Float {
        val pts = pages.flatMap { it.scale(img.w.toFloat(), img.h.toFloat()).points }; if (pts.isEmpty()) return 0f
        val rim = (0.02f * max(img.w, img.h)).toInt()
        val x0 = (pts.minOf { it.x }.toInt() - rim).coerceIn(0, img.w - 1); val x1 = (pts.maxOf { it.x }.toInt() + rim).coerceIn(x0, img.w - 1)
        val y0 = (pts.minOf { it.y }.toInt() - rim).coerceIn(0, img.h - 1); val y1 = (pts.maxOf { it.y }.toInt() + rim).coerceIn(y0, img.h - 1)
        val w = x1 - x0 + 1; val h = y1 - y0 + 1; if (min(w, h) < 200) return 0f
        var cut = Img(w, h); for (y in 0 until h) System.arraycopy(img.px, (y + y0) * img.w + x0, cut.px, y * w, w)
        // On a bent page shine is a streak along the bend: upright, then lying.
        var part = 0f
        for (level in if (asked) listOf(false, true) else listOf(false)) {
            if (part > 0f) break
            part += upright(cut, level)
            val t = turned(cut); val p = upright(t, level); if (p > 0f) { cut = turned(t); part += p }
        }
        if (part > 0f) for (y in 0 until h) System.arraycopy(cut.px, y * w, img.px, (y + y0) * img.w + x0, w)
        return part
    }

    private fun turned(p: Img): Img { val o = Img(p.h, p.w); rows(p.w) { y -> for (x in 0 until p.h) o.px[y * p.h + x] = p.px[x * p.w + y] }; return o }

    private fun upright(img: Img, soft: Boolean): Float {
        val s = img.shrinkTo(1100); val veil = veil(s, soft) ?: return 0f
        val w = img.w; val h = img.h; val part = veil.count { it > 40f } / veil.size.toFloat()
        // Never more than the darkest colour right there allows: letters that are still dark lie under no veil.
        val low = extreme(soften(FloatArray(w * h) { dark(img.px[it]) }, w, h), w, h, 1, 1, false)
        val v = FloatArray(w * h)
        rows(h) { y -> for (x in 0 until w) { val i = y * w + x; v[i] = min(at(veil, s.w, s.h, (x + 0.5f) * s.w / w - 0.5f, (y + 0.5f) * s.h / h - 0.5f), low[i] + 12f).coerceAtLeast(0f) } }
        rows(h) { y -> for (x in 0 until w) { val i = y * w + x; val k = v[i]; if (k < 1f) continue; val p = img.px[i]; val d = 255f / max(255f - k, 50f)
            fun ch(z: Int) = clamp255((((p shr z and 255) - k) * d).roundToInt())
            img.px[i] = Img.rgb(ch(16), ch(8), ch(0)) } }
        fill(img, FloatArray(w * h) { ((v[it] - 150f) / 45f).coerceIn(0f, 1f) })
        return part
    }

    private fun dark(p: Int) = min(p shr 16 and 255, min(p shr 8 and 255, p and 255)).toFloat()

    /** Height of the veil at each place, or null when the page has no reflection. */
    private fun veil(p: Img, soft: Boolean): FloatArray? {
        val w = p.w; val h = p.h; val l = max(w, h); val m = soften(FloatArray(w * h) { dark(p.px[it]) }, w, h)
        val tall = (0.045f * l).toInt()
        fun open(rx: Int): FloatArray = extreme(extreme(m, w, h, rx, tall, false), w, h, rx, tall, true)
        // What stays bright along a high narrow window, against what is usual around it.
        val e = open(max(1, (0.003f * l).toInt()))
        val base = box(extreme(open((0.025f * l).toInt()), w, h, (0.05f * l).toInt(), 0, false), w, h, 30)
        val v = FloatArray(w * h) { max(0f, e[it] - base[it] - 10f) }
        val d = max(2, (0.004f * l).toInt())
        val step = FloatArray(w * h) { val x = it % w; if (x < d || x >= w - d) 0f else abs(e[it + d] - e[it - d]) }
        val seen = IntArray(w * h); val keep = BooleanArray(w * h); var sure = false; val stack = IntArray(w * h); var n = 0
        for (start in v.indices) {
            if (seen[start] != 0 || v[start] <= 22f) continue
            var top = 0; stack[top++] = start; seen[start] = ++n; val part = ArrayList<Int>()
            while (top > 0) { val i = stack[--top]; part += i; val x = i % w; val y = i / w
                fun go(j: Int) { if (seen[j] == 0 && v[j] > 22f) { seen[j] = n; stack[top++] = j } }
                if (x > 0) go(i - 1); if (x < w - 1) go(i + 1); if (y > 0) go(i - w); if (y < h - 1) go(i + w) }
            if (part.size < 0.0004f * l * l) continue
            val high = FloatArray(part.size) { v[part[it]] }.also { it.sort() }.let { it[(it.size - 1) * 98 / 100] }
            var real = false
            if (part.size >= 0.0015f * l * l && high >= if (soft) 50f else 130f) {
                // Shine fades out at its sides and has a small core; a white balloon or a pale picture ends at an edge.
                val hot = part.filter { v[it] > 0.8f * high }; val edge = HashMap<Int, Float>()
                for (i in hot) { val y = i / w; for (x in max(0, i % w - 3 * d)..min(w - 1, i % w + 3 * d)) edge[y] = max(edge[y] ?: 0f, step[y * w + x]) }
                val steep = edge.values.sorted().let { it[it.size / 2] } / high
                val burnt = hot.count { m[it] >= 245f } > 0.4f * hot.size
                real = steep < 0.75f && hot.size < 0.3f * part.size || burnt && steep < 0.6f && hot.size < 0.6f * part.size
                // Soft shine is hard to tell from pale colours: only narrow long streaks count.
                if (soft) { val wide = part.maxOf { it % w } - part.minOf { it % w }; val long = part.maxOf { it / w } - part.minOf { it / w }; real = real && steep < 0.65f && wide < 0.12f * l && long > 1.5f * wide }
                if (real && (soft || burnt)) sure = true
            }
            if (real || !soft && high < 130f) for (i in part) keep[i] = true
        }
        if (!sure) return null
        for (i in v.indices) if (!keep[i]) v[i] = 0f
        return gauss(arrayOf(v), w, h, 0.003f * l, 0.012f * l)[0]
    }

    /** Burnt places get the colours from their left and right. */
    private fun fill(img: Img, lost: FloatArray) {
        if (lost.none { it > 0f }) return
        val k = 4; val w = img.w / k; val h = img.h / k; val g = Array(3) { FloatArray(w * h) }; val c = FloatArray(w * h)
        rows(h) { y -> for (x in 0 until w) { var r = 0; var gr = 0; var b = 0; var t = 0f
            for (dy in 0 until k) for (dx in 0 until k) { val i = (y * k + dy) * img.w + x * k + dx; val p = img.px[i]; r += p shr 16 and 255; gr += p shr 8 and 255; b += p and 255; t += lost[i] }
            val i = y * w + x; g[0][i] = r / 16f; g[1][i] = gr / 16f; g[2][i] = b / 16f; c[i] = 1f - (t / 16f * 1.5f).coerceIn(0f, 1f) } }
        // Half letters on white paper would be drawn out to grey bars.
        val q = (0.011f * max(w, h)).toInt().coerceAtLeast(1); val shut = Array(3) { extreme(extreme(g[it], w, h, q, q, true), w, h, q, q, false) }
        for (i in c.indices) { val p = ((min(shut[0][i], min(shut[1][i], shut[2][i])) - 185f) / 30f).coerceIn(0f, 1f); for (z in 0..2) g[z][i] = (g[z][i] * (1 - p) + shut[z][i] * p) * c[i] }
        val out = Array(3) { FloatArray(w * h) }; val have = FloatArray(w * h)
        for (r in floatArrayOf(1.5f, 3f, 6f, 12f, 25f, 50f)) {
            val z = gauss(arrayOf(g[0], g[1], g[2], c), w, h, r, max(0.6f, 0.12f * r))
            for (i in c.indices) { val o = z[3][i]; val u = (o / 0.12f).coerceIn(0f, 1f) * (1 - have[i]); if (u <= 0f) continue; for (j in 0..2) out[j][i] += u * z[j][i] / max(o, 1e-4f); have[i] += u }
        }
        for (i in c.indices) for (j in 0..2) out[j][i] /= max(have[i], 1e-3f)
        rows(img.h) { y -> for (x in 0 until img.w) { val i = y * img.w + x; val a = lost[i]; if (a <= 0f) continue
            val fx = (x + 0.5f) / k - 0.5f; val fy = (y + 0.5f) / k - 0.5f; if (at(have, w, h, fx, fy) < 0.5f) continue
            val p = img.px[i]; fun ch(s: Int, j: Int): Int { val o = p shr s and 255; return clamp255((o + (at(out[j], w, h, fx, fy) - o) * a).roundToInt()) }
            img.px[i] = Img.rgb(ch(16, 0), ch(8, 1), ch(0, 2)) } }
    }

    private fun at(a: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val fx = x.coerceIn(0f, w - 1f); val fy = y.coerceIn(0f, h - 1f); val xi = min(w - 2, fx.toInt()); val yi = min(h - 2, fy.toInt()); val ax = fx - xi; val ay = fy - yi; val i = yi * w + xi
        return (a[i] * (1 - ax) + a[i + 1] * ax) * (1 - ay) + (a[i + w] * (1 - ax) + a[i + w + 1] * ax) * ay
    }

    private fun soften(a: FloatArray, w: Int, h: Int): FloatArray = gauss(arrayOf(a), w, h, 0.8f, 0.8f)[0]

    /** Largest ([up]) or smallest value within rx and ry; the time does not depend on their size. */
    private fun extreme(a: FloatArray, w: Int, h: Int, rx: Int, ry: Int, up: Boolean): FloatArray {
        var o = a
        if (rx > 0) { val i = o; o = FloatArray(w * h); rows(h) { y -> line(i, o, y * w, 1, w, rx, up) } }
        if (ry > 0) { val i = o; o = FloatArray(w * h); rows(w) { x -> line(i, o, x, w, h, ry, up) } }
        return o
    }

    private fun line(a: FloatArray, o: FloatArray, from: Int, by: Int, n: Int, r: Int, up: Boolean) {
        val q = IntArray(n); var head = 0; var tail = 0
        for (i in 0 until n + r) {
            if (i < n) { val v = a[from + i * by]; while (tail > head && (if (up) a[from + q[tail - 1] * by] <= v else a[from + q[tail - 1] * by] >= v)) tail--; q[tail++] = i }
            val c = i - r; if (c < 0) continue
            while (q[head] < c - r) head++
            o[from + c * by] = a[from + q[head] * by]
        }
    }

    private fun box(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        fun run(i: FloatArray, o: FloatArray, from: Int, by: Int, n: Int) { var t = 0f; for (k in -r..r) t += i[from + k.coerceIn(0, n - 1) * by]; for (k in 0 until n) { o[from + k * by] = t / (2 * r + 1); t += i[from + min(n - 1, k + r + 1) * by] - i[from + max(0, k - r) * by] } }
        val t = FloatArray(w * h); val o = FloatArray(w * h); rows(h) { run(a, t, it * w, 1, w) }; rows(w) { run(t, o, it, w, h) }; return o
    }

    private fun gauss(a: Array<FloatArray>, w: Int, h: Int, sx: Float, sy: Float): Array<FloatArray> {
        fun bell(s: Float): FloatArray { val r = max(1, (s * 2.6f).roundToInt()); val k = FloatArray(2 * r + 1) { val d = it - r; exp(-d * d / (2 * s * s)) }; val t = k.sum(); return FloatArray(k.size) { k[it] / t } }
        val kx = bell(sx); val ky = bell(sy); val rx = kx.size / 2; val ry = ky.size / 2
        return Array(a.size) { n -> val i = a[n]; val t = FloatArray(w * h); val o = FloatArray(w * h)
            rows(h) { y -> for (x in 0 until w) { var s = 0f; for (k in kx.indices) s += kx[k] * i[y * w + (x + k - rx).coerceIn(0, w - 1)]; t[y * w + x] = s } }
            rows(h) { y -> for (k in ky.indices) { val f = ky[k]; val r = (y + k - ry).coerceIn(0, h - 1) * w; for (x in 0 until w) o[y * w + x] += f * t[r + x] } }
            o }
    }
}
