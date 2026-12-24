package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class Filter { ORIGINAL, NO_SHADOWS, CLEAN, ENHANCED, GRAY, BW }

object Filters {
    fun apply(src: Img, f: Filter): Img = when (f) {
        Filter.ORIGINAL -> src
        Filter.NO_SHADOWS -> flatten(src, soft = true)
        Filter.CLEAN -> paper(src).let { crisp(curve(flatten(src, false, it), it.pictures, it.trust), 0.55f, 0f, 1f) }
        Filter.ENHANCED -> paper(src).let { crisp(curve(flatten(src, false, it), it.pictures, it.trust), 1.0f, 0.38f * it.pictures, 1.14f) }
        Filter.GRAY -> paper(src).let { gray(curve(flatten(src, false, it), it.pictures, it.trust)) }
        Filter.BW -> bw(src)
    }

    /**
     * The colour of the bare paper across the page: a small copy where ink is painted over by the paper around it.
     * Shadows change slowly, so they stay in it and can be divided out.
     */
    private class Paper(val w: Int, val h: Int, val c: Array<FloatArray>, val white: FloatArray, val pictures: Float, val trust: Float)

    private fun paper(src: Img): Paper {
        val small = src.resize(max(8, src.w * 96 / max(src.w, src.h)), max(8, src.h * 96 / max(src.w, src.h)))
        // Brightest part of each cell, not the average, so dense text does not look like a shadow.
        val w = small.w; val h = small.h
        val c = Array(3) { FloatArray(w * h) }
        val twice = src.resize(min(src.w, w * 4), min(src.h, h * 4))
        for (y in 0 until h) for (x in 0 until w) {
            var br = 0; var bg = 0; var bb = 0; var bl = -1
            for (yy in y * twice.h / h until (y + 1) * twice.h / h) for (xx in x * twice.w / w until (x + 1) * twice.w / w) {
                val p = twice[xx, yy]; val l = Img.luma(p)
                if (l > bl) { bl = l; br = p shr 16 and 255; bg = p shr 8 and 255; bb = p and 255 }
            }
            if (bl < 0) { val p = small[x, y]; br = p shr 16 and 255; bg = p shr 8 and 255; bb = p and 255 }
            c[0][y * w + x] = br.toFloat(); c[1][y * w + x] = bg.toFloat(); c[2][y * w + x] = bb.toFloat()
        }
        // Text goes, larger dark things stay for the next step.
        for (k in 0..2) c[k] = Detector.spread(Detector.spread(c[k], w, h, 2, true), w, h, 2, false)
        val ok = bare(c, w, h)
        val found = ok.count { it }
        val white = FloatArray(3)
        for (k in 0..2) {
            val v = FloatArray(found); var i = 0
            for (j in ok.indices) if (ok[j]) v[i++] = c[k][j]
            v.sort(); white[k] = if (found > 0) v[(found * 0.8f).toInt().coerceAtMost(found - 1)] else 235f
        }
        // Hardly any bare paper (a page full of pictures): even light is assumed.
        if (found < w * h * 0.04f) for (k in 0..2) c[k].fill(white[k])
        else fill(c, ok, w, h)
        // Little bare paper (black pages, pictures to the edge): what looks like paper may be a speech bubble or a bright spot
        // of the drawing. Then the light is hardly evened out, or the drawing would burn out.
        val pictures = ((0.80f - found / (w * h).toFloat()) / 0.30f).coerceIn(0f, 1f)
        val some = ((found / (w * h).toFloat() - 0.10f) / 0.20f).coerceIn(0f, 1f) * (1 - 0.85f * pictures)
        // Bare paper all around is a real margin: then the light can be read from it, however many pictures there are.
        var rim = 0; var on = 0
        for (y in 0 until h) for (x in 0 until w) if (min(min(x, w - 1 - x), min(y, h - 1 - y)) in 1..2) { rim++; if (ok[y * w + x]) on++ }
        val trust = max(some, ((on / max(1, rim).toFloat() - 0.45f) / 0.30f).coerceIn(0f, 1f))
        for (k in 0..2) { c[k] = Detector.smooth(c[k], w, h, 4); if (trust < 1f) for (i in c[k].indices) c[k][i] = c[k][i] * trust + white[k] * (1 - trust) }
        // 0 = a page of text, 1 = mostly pictures (a comic, a magazine).
        return Paper(w, h, c, white, pictures, trust)
    }

    /**
     * Which cells are bare paper. It starts from the brightest ones and walks to neighbours of nearly the same brightness
     * and tint: a shadow gets darker step by step, a black box or a panel starts at once.
     */
    private fun bare(c: Array<FloatArray>, w: Int, h: Int): BooleanArray {
        val light = FloatArray(w * h) { 0.3f * c[0][it] + 0.59f * c[1][it] + 0.11f * c[2][it] }
        val top = light.copyOf().also { it.sort() }[(w * h * 0.97f).toInt().coerceAtMost(w * h - 1)]
        fun red(i: Int) = c[0][i] / (light[i] + 8f)
        fun blue(i: Int) = c[2][i] / (light[i] + 8f)
        val ok = BooleanArray(w * h)
        val queue = IntArray(w * h); var head = 0; var tail = 0
        // The paper's own tint: from the bright cells with the least colour.
        val bright = light.indices.filter { light[it] > top * 0.80f }.sortedBy { abs(red(it) - 1f) + abs(blue(it) - 1f) }
        if (bright.isEmpty()) return ok
        val some = bright.take(max(1, bright.size / 2))
        val pr = some.map { red(it) }.average().toFloat(); val pb = some.map { blue(it) }.average().toFloat()
        fun paperTint(i: Int) = abs(red(i) - pr) < 0.14f && abs(blue(i) - pb) < 0.20f
        for (i in bright) if (paperTint(i)) { ok[i] = true; queue[tail++] = i }
        while (head < tail) {
            val i = queue[head++]; val x = i % w; val y = i / w
            for (d in 0..3) {
                val nx = x + (if (d == 0) 1 else if (d == 1) -1 else 0); val ny = y + (if (d == 2) 1 else if (d == 3) -1 else 0)
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (ok[j] || !paperTint(j)) continue
                val step = light[j] / max(1f, light[i])
                if (step > 0.86f && light[j] > top * 0.22f) { ok[j] = true; queue[tail++] = j }
            }
        }
        // A cell at the rim of a box is part box: not used.
        val out = ok.copyOf()
        for (y in 0 until h) for (x in 0 until w) if (ok[y * w + x]) {
            for (d in 0..3) {
                val nx = x + (if (d == 0) 1 else if (d == 1) -1 else 0); val ny = y + (if (d == 2) 1 else if (d == 3) -1 else 0)
                if (nx in 0 until w && ny in 0 until h && !ok[ny * w + nx] && light[ny * w + nx] < light[y * w + x] * 0.7f) out[y * w + x] = false
            }
        }
        return if (out.count { it } > w * h * 0.04f) out else ok
    }

    /** Continues the light of the bare paper over the rest, coarse to fine. */
    private fun fill(c: Array<FloatArray>, ok: BooleanArray, w: Int, h: Int) {
        if (w < 2 || h < 2 || ok.all { it }) return
        val sw = (w + 1) / 2; val sh = (h + 1) / 2
        val small = Array(3) { FloatArray(sw * sh) }; val has = BooleanArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            var n = 0; val t = FloatArray(3)
            for (yy in 2 * y..min(h - 1, 2 * y + 1)) for (xx in 2 * x..min(w - 1, 2 * x + 1)) if (ok[yy * w + xx]) { n++; for (k in 0..2) t[k] += c[k][yy * w + xx] }
            if (n > 0) { has[y * sw + x] = true; for (k in 0..2) small[k][y * sw + x] = t[k] / n }
        }
        fill(small, has, sw, sh)
        for (k in 0..2) {
            val soft = Detector.smooth(small[k], sw, sh, 2)
            for (y in 0 until h) for (x in 0 until w) if (!ok[y * w + x]) c[k][y * w + x] = soft[y / 2 * sw + x / 2]
        }
    }

    private fun flatten(src: Img, soft: Boolean, p: Paper = paper(src)): Img {
        val out = Img(src.w, src.h)
        val w = src.w; val h = src.h
        // soft: even light, the paper keeps its own colour. Otherwise the paper becomes white.
        val top = FloatArray(3) { if (soft) p.white[it] else 250f * p.trust + min(240f, p.white[it] * 1.10f).coerceAtLeast(p.white[it]) * (1 - p.trust) }
        rows(h) { y ->
            val fy = ((y + 0.5f) * p.h / h - 0.5f).coerceIn(0f, p.h - 1f)
            val y0 = fy.toInt(); val y1 = min(p.h - 1, y0 + 1); val ay = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * p.w / w - 0.5f).coerceIn(0f, p.w - 1f)
                val x0 = fx.toInt(); val x1 = min(p.w - 1, x0 + 1); val ax = fx - x0
                val px = src.px[y * w + x]
                var v = 255 shl 24
                for (k in 0..2) {
                    val b = p.c[k]
                    val bg = (b[y0 * p.w + x0] * (1 - ax) + b[y0 * p.w + x1] * ax) * (1 - ay) + (b[y1 * p.w + x0] * (1 - ax) + b[y1 * p.w + x1] * ax) * ay
                    val sh = 16 - 8 * k
                    v = v or (min(255, ((px shr sh and 255) * top[k] / max(bg, 1f)).toInt()) shl sh)
                }
                out.px[y * w + x] = v
            }
        }
        return out
    }

    /** White paper, dark ink: everything near white becomes white, everything near black becomes darker. */
    private fun curve(src: Img, pictures: Float, trust: Float): Img {
        // Dark drawings keep their detail; faint text on plain paper needs the push.
        val dark = 34f - 28f * pictures; val power = 1.55 - 0.55 * pictures
        val lut = IntArray(256) { i ->
            val t = ((i - dark) / (234f + 21f * (1 - trust) - dark)).coerceIn(0f, 1f)
            (255 * t.toDouble().pow(power)).roundToInt()
        }
        rows(src.h) { y ->
            for (i in y * src.w until (y + 1) * src.w) {
                val p = src.px[i]
                val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
                // Scale by brightness so colours (stamps, blue ink) stay the same hue.
                val l = max(1, Img.luma(p)); val n = lut[l]
                val k = n * 256 / l
                val pull = if (n > 235) (n - 235) * 256 / 20 else 0
                fun ch(v: Int): Int { val s = clamp255(v * k shr 8); return s + ((255 - s) * pull shr 8) }
                src.px[i] = Img.rgb(ch(r), ch(g), ch(b))
            }
        }
        return src
    }

    /**
     * Sharper lines without more grain: only steps larger than the grain are raised. [local] brings out drawings in flat light
     * (a veil of soft shine too), [colour] makes colours stronger; coloured grain is smoothed away.
     */
    private fun crisp(src: Img, sharp: Float, local: Float, colour: Float): Img {
        val w = src.w; val h = src.h; val px = src.px
        val l = ByteArray(w * h); rows(h) { y -> for (i in y * w until (y + 1) * w) l[i] = Img.luma(px[i]).toByte() }
        fun at(x: Int, y: Int) = l[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)].toInt() and 255
        // Light of the surroundings, from a small copy.
        val s = max(1, max(w, h) / 260); val sw = max(2, w / s); val sh = max(2, h / s)
        val wide = if (local <= 0f) null else src.resize(sw, sh).let { q -> Detector.smooth(FloatArray(sw * sh) { Img.luma(q.px[it]).toFloat() }, sw, sh, 5) }
        val out = IntArray(w * h); val far = if (max(w, h) > 1800) 2 else 1
        rows(h) { y ->
            for (x in 0 until w) {
                val i = y * w + x; val p = px[i]; val v = at(x, y)
                val near = (4 * v + 2 * (at(x - far, y) + at(x + far, y) + at(x, y - far) + at(x, y + far)) + at(x - far, y - far) + at(x + far, y - far) + at(x - far, y + far) + at(x + far, y + far)) / 16f
                val d = v - near; val e = if (d > 2.5f) d - 2.5f else if (d < -2.5f) d + 2.5f else 0f
                var n = v + (e * sharp * 2f).coerceIn(-46f, 34f)
                if (wide != null) {
                    val fx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, sw - 1.001f); val fy = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, sh - 1.001f); val xi = fx.toInt(); val yi = fy.toInt(); val ax = fx - xi; val ay = fy - yi; val k = yi * sw + xi
                    val m = (wide[k] * (1 - ax) + wide[k + 1] * ax) * (1 - ay) + (wide[k + sw] * (1 - ax) + wide[k + sw + 1] * ax) * ay
                    // Softer towards black and white, so nothing burns out.
                    n += (v - m) * local * (1 - abs(v - 128) / 150f).coerceAtLeast(0f)
                }
                // Colour from the 3 x 3 points around: grain in colour goes, the lines stay sharp through the brightness.
                var r = 0; var g = 0; var b = 0
                for (dy in -1..1) { val yy = (y + dy).coerceIn(0, h - 1) * w; for (dx in -1..1) { val c = px[yy + (x + dx).coerceIn(0, w - 1)]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 } }
                val gray = (r * 0.299f + g * 0.587f + b * 0.114f) / 9f; val keep = 0.6f
                fun ch(sum: Int, own: Int) = (n + ((sum / 9f - gray) * keep + (own - v) * (1 - keep)) * colour).roundToInt()
                out[i] = Img.rgb(clamp255(ch(r, p shr 16 and 255)), clamp255(ch(g, p shr 8 and 255)), clamp255(ch(b, p and 255)))
            }
        }
        return Img(w, h, out)
    }

    /** How sharp the print is, to choose between two photos of the same page. */
    fun sharpness(p: Img, q: Quad): Float {
        val s = Warp.page(p, q, 1100); var t = 0.0; var n = 0
        for (y in 2 until s.h - 2 step 2) for (x in 2 until s.w - 2 step 2) { val d = 4 * Img.luma(s[x, y]) - Img.luma(s[x - 1, y]) - Img.luma(s[x + 1, y]) - Img.luma(s[x, y - 1]) - Img.luma(s[x, y + 1]); t += min(160, abs(d)); n++ }
        return (t / max(1, n)).toFloat()
    }

    private fun gray(src: Img): Img {
        rows(src.h) { y -> for (i in y * src.w until (y + 1) * src.w) { val l = Img.luma(src.px[i]); src.px[i] = Img.rgb(l, l, l) } }
        return src
    }

    /** Pure black and white: each point is compared with its own surroundings. */
    private fun bw(src: Img): Img {
        val flat = flatten(src, soft = false)
        val w = flat.w; val h = flat.h
        val g = IntArray(w * h)
        rows(h) { y -> for (i in y * w until (y + 1) * w) g[i] = Img.luma(flat.px[i]) }
        val sum = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var line = 0L
            for (x in 0 until w) { line += g[y * w + x]; sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + line }
        }
        val r = max(8, max(w, h) / 90)
        rows(h) { y ->
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
                val mean = (sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0]).toInt() / ((y1 - y0) * (x1 - x0))
                val v = g[y * w + x]
                // Inside large dark areas the surroundings are dark too: a fixed limit keeps them black.
                val ink = v < 105 || (v < 225 && v < mean * 0.90f)
                flat.px[y * w + x] = if (ink) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return flat
    }
}
