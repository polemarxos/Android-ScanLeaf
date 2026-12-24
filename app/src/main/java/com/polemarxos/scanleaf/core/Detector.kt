package com.polemarxos.scanleaf.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds the page in a photo: strong straight lines (Hough), then the best four-sided shape they make.
 * Text is removed first, so the lines of a letter do not count as edges.
 */
object Detector {
    data class Found(val quad: Quad, val score: Float)

    private const val SMALL = 240
    private const val ANGLES = 120
    private const val MIN_SCORE = 0.40f
    private val COS = FloatArray(ANGLES) { cos(PI * it / ANGLES).toFloat() }
    private val SIN = FloatArray(ANGLES) { sin(PI * it / ANGLES).toFloat() }

    /** For the live picture: quick, a few pixels of error. */
    fun quick(img: Img): Found? = search(img.shrinkTo(SMALL))

    /** For a taken photo: quick search, then each side is moved onto the real edge. */
    fun exact(img: Img): Found? {
        val mid = img.shrinkTo(1100)
        val f = search(mid.shrinkTo(SMALL)) ?: return null
        return f.copy(quad = refine(mid, f.quad))
    }

    private class Edges(val w: Int, val h: Int, val gx: FloatArray, val gy: FloatArray, val s: FloatArray, val lum: FloatArray)

    private fun edges(img: Img, close: Int): Edges {
        val w = img.w; val h = img.h; val n = w * h
        val l = FloatArray(n); val a = FloatArray(n); val b = FloatArray(n)
        for (i in 0 until n) {
            val p = img.px[i]
            val r = (p shr 16 and 255).toFloat(); val g = (p shr 8 and 255).toFloat(); val bl = (p and 255).toFloat()
            l[i] = 0.3f * r + 0.59f * g + 0.11f * bl
            a[i] = (r - g) * 1.2f
            b[i] = (0.5f * (r + g) - bl) * 0.9f
        }
        val lum = if (close > 0) erode(dilate(l, w, h, close), w, h, close) else l
        val planes = arrayOf(blur(blur(lum, w, h), w, h), blur(blur(a, w, h), w, h), blur(blur(b, w, h), w, h))
        val gx = FloatArray(n); val gy = FloatArray(n); val mag = FloatArray(n)
        for (pl in planes) for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val dx = (pl[i + 1] - pl[i - 1]) * 2 + pl[i - w + 1] - pl[i - w - 1] + pl[i + w + 1] - pl[i + w - 1]
            val dy = (pl[i + w] - pl[i - w]) * 2 + pl[i + w - 1] - pl[i - w - 1] + pl[i + w + 1] - pl[i - w + 1]
            val m = sqrt(dx * dx + dy * dy) / 4
            if (m > mag[i]) { mag[i] = m; gx[i] = dx / 4 / max(m, 1e-3f); gy[i] = dy / 4 / max(m, 1e-3f) }
        }
        // Strength 0..1: a weak but clear edge (white paper on a white table) should count almost as much as a hard one.
        val sorted = mag.copyOf().also { it.sort() }
        val noise = max(2.2f, sorted[(n * 0.6).toInt()] * 1.6f)
        val s = FloatArray(n)
        for (i in 0 until n) { val m = mag[i] - noise * 0.5f; s[i] = if (m <= 0) 0f else m / (m + noise * 1.6f) }
        return Edges(w, h, gx, gy, s, planes[0])
    }

    private class Line(val nx: Float, val ny: Float, val rho: Float, val angle: Float, val votes: Float, val frame: Boolean)

    private fun lines(e: Edges): List<Line> {
        val w = e.w; val h = e.h
        val diag = sqrt((w * w + h * h).toFloat())
        val bins = (diag * 2 / 1.5f).toInt() + 3
        val acc = FloatArray(ANGLES * bins)
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            val s = e.s[i]
            if (s < 0.12f) continue
            // Only the ridge of the edge votes.
            val sx = if (abs(e.gx[i]) > 0.4f) (if (e.gx[i] > 0) 1 else -1) else 0
            val sy = if (abs(e.gy[i]) > 0.4f) (if (e.gy[i] > 0) 1 else -1) else 0
            if (e.s[i + sy * w + sx] > s || e.s[i - sy * w - sx] > s) continue
            var t = kotlin.math.atan2(e.gy[i], e.gx[i]) / PI.toFloat() * ANGLES
            if (t < 0) t += ANGLES
            val t0 = t.roundToInt()
            for (d in -3..3) {
                val k = ((t0 + d) % ANGLES + ANGLES) % ANGLES
                val r = ((x * COS[k] + y * SIN[k] + diag) / 1.5f)
                val r0 = r.toInt(); val f = r - r0
                val v = s * (1f - abs(d) * 0.12f)
                acc[k * bins + r0] += v * (1 - f)
                acc[k * bins + r0 + 1] += v * f
            }
        }
        val need = min(w, h) * 0.07f
        val out = ArrayList<Line>()
        while (out.size < 22) {
            var best = need; var bi = -1
            for (i in acc.indices) if (acc[i] > best) { best = acc[i]; bi = i }
            if (bi < 0) break
            val k = bi / bins; val r = bi % bins
            out += Line(COS[k], SIN[k], r * 1.5f - diag, k * 180f / ANGLES, best, false)
            for (dk in -5..5) for (dr in -3..3) {
                var kk = k + dk; var rr = r + dr
                // Past half a turn the same line has the opposite sign.
                if (kk < 0 || kk >= ANGLES) { kk = (kk + ANGLES) % ANGLES; rr = ((2 * diag) / 1.5f).toInt() - rr }
                if (rr in 0 until bins) acc[kk * bins + rr] = 0f
            }
        }
        // The page may run out of the picture: its border can stand in for a side.
        out += Line(1f, 0f, 0f, 0f, 0f, true); out += Line(1f, 0f, w - 1f, 0f, 0f, true)
        out += Line(0f, 1f, 0f, 90f, 0f, true); out += Line(0f, 1f, h - 1f, 90f, 0f, true)
        return out
    }

    private fun cross(a: Line, b: Line): Pt? {
        val d = a.nx * b.ny - a.ny * b.nx
        if (abs(d) < 0.35f) return null
        return Pt((a.rho * b.ny - b.rho * a.ny) / d, (a.nx * b.rho - b.nx * a.rho) / d)
    }

    private fun turn(a: Line, b: Line): Float { val d = abs(a.angle - b.angle); return min(d, 180 - d) }

    /** How much of the side a→b lies on an edge that runs the same way, and whether the inside is brighter. */
    private fun support(e: Edges, a: Pt, b: Pt, cx: Float, cy: Float, bright: FloatArray): Float {
        val len = a.dist(b)
        val n = max(12, min(48, (len / 3).toInt()))
        val nx = -(b.y - a.y) / len; val ny = (b.x - a.x) / len
        val inward = if ((cx - a.x) * nx + (cy - a.y) * ny > 0) 1f else -1f
        var sum = 0f; var sign = 0f
        for (k in 0 until n) {
            val t = (k + 0.5f) / n
            val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
            var best = 0f; var bs = 0f
            for (o in -2..2) {
                val xi = (x + nx * o).roundToInt(); val yi = (y + ny * o).roundToInt()
                if (xi < 1 || yi < 1 || xi >= e.w - 1 || yi >= e.h - 1) continue
                val i = yi * e.w + xi
                val dot = e.gx[i] * nx + e.gy[i] * ny
                if (abs(dot) < 0.88f) continue
                val v = e.s[i] * (1 - abs(o) * 0.08f)
                if (v > best) { best = v; bs = if (dot * inward > 0) v else -v }
            }
            sum += best; sign += bs
        }
        bright[0] += sign / n
        return sum / n
    }

    private fun search(img: Img): Found? {
        val e = edges(img, 3)
        val ls = lines(e)
        val w = e.w; val h = e.h
        val frameArea = w.toFloat() * h
        val pairs = ArrayList<IntArray>()
        for (i in ls.indices) for (j in i + 1 until ls.size) {
            if (turn(ls[i], ls[j]) > 32f) continue
            if (ls[i].frame && ls[j].frame) continue
            pairs += intArrayOf(i, j)
        }
        var best: Found? = null
        var bestScore = MIN_SCORE
        val m = 0.04f
        val bright = FloatArray(1)
        for (p in pairs.indices) for (q in p + 1 until pairs.size) {
            val a = ls[pairs[p][0]]; val b = ls[pairs[p][1]]; val c = ls[pairs[q][0]]; val d = ls[pairs[q][1]]
            if (a === c || a === d || b === c || b === d) continue
            if ((if (a.frame) 1 else 0) + (if (b.frame) 1 else 0) + (if (c.frame) 1 else 0) + (if (d.frame) 1 else 0) > 1) continue
            if (turn(a, c) < 48f || turn(b, d) < 48f) continue
            val ac = cross(a, c) ?: continue; val bc = cross(b, c) ?: continue
            val bd = cross(b, d) ?: continue; val ad = cross(a, d) ?: continue
            val pts = arrayOf(ac, bc, bd, ad)
            if (pts.any { it.x < -m * w || it.y < -m * h || it.x > (1 + m) * w || it.y > (1 + m) * h }) continue
            val quad = Quad(ac, bc, bd, ad)
            if (!quad.isConvex()) continue
            val area = quad.area() / frameArea
            if (area < 0.07f) continue
            val s1 = ac.dist(bc); val s2 = bc.dist(bd); val s3 = bd.dist(ad); val s4 = ad.dist(ac)
            if (min(s1, s3) / max(s1, s3) < 0.4f || min(s2, s4) / max(s2, s4) < 0.4f) continue
            if (min(s1 + s3, s2 + s4) / max(s1 + s3, s2 + s4) < 0.12f) continue
            val cx = (ac.x + bc.x + bd.x + ad.x) / 4; val cy = (ac.y + bc.y + bd.y + ad.y) / 4
            bright[0] = 0f
            val sides = floatArrayOf(
                if (c.frame) FRAME else support(e, ac, bc, cx, cy, bright),
                if (b.frame) FRAME else support(e, bc, bd, cx, cy, bright),
                if (d.frame) FRAME else support(e, bd, ad, cx, cy, bright),
                if (a.frame) FRAME else support(e, ad, ac, cx, cy, bright),
            )
            val mean = sides.sum() / 4
            val low = sides.min()
            if (mean < 0.3f || low < 0.12f) continue
            var score = (0.65f * mean + 0.35f * low)
            score += 0.12f * (abs(bright[0]) / 4)
            score *= 0.62f + 0.38f * min(1f, sqrt(area / 0.6f))
            if (score > bestScore) { bestScore = score; best = Found(quad, score) }
        }
        val f = best ?: return null
        val clip = f.quad.map { Pt((it.x / (w - 1)).coerceIn(0f, 1f), (it.y / (h - 1)).coerceIn(0f, 1f)) }
        return Found(Quad.sorted(clip.points), f.score)
    }

    private const val FRAME = 0.34f

    private fun refine(img: Img, quad: Quad): Quad {
        val e = edges(img, 0)
        val w = e.w; val h = e.h
        val q = quad.scale((w - 1).toFloat(), (h - 1).toFloat())
        val p = q.points
        val reach = (max(w, h) / SMALL.toFloat() * 2.6f).roundToInt()
        // Each side as a line: point + direction.
        val fitted = Array(4) { i ->
            val a = p[i]; val b = p[(i + 1) % 4]
            fit(e, a, b, reach) ?: floatArrayOf(a.x, a.y, b.x - a.x, b.y - a.y)
        }
        val out = List(4) { i ->
            val s = fitted[(i + 3) % 4]; val t = fitted[i]
            val d = s[2] * t[3] - s[3] * t[2]
            val hit = if (abs(d) < 1e-3f) p[i] else {
                val k = ((t[0] - s[0]) * t[3] - (t[1] - s[1]) * t[2]) / d
                Pt(s[0] + s[2] * k, s[1] + s[3] * k)
            }
            if (hit.dist(p[i]) > reach * 3.5f) p[i] else hit
        }
        val r = Quad.of(out.map { Pt((it.x / (w - 1)).coerceIn(0f, 1f), (it.y / (h - 1)).coerceIn(0f, 1f)) })
        return if (r.isConvex()) r else quad
    }

    private fun fit(e: Edges, a: Pt, b: Pt, reach: Int): FloatArray? {
        val len = a.dist(b)
        if (len < 20) return null
        val dx = (b.x - a.x) / len; val dy = (b.y - a.y) / len
        val nx = -dy; val ny = dx
        val ts = ArrayList<Float>(); val os = ArrayList<Float>(); val ws = ArrayList<Float>()
        for (k in 0 until 90) {
            val t = len * (0.04f + 0.92f * k / 89)
            var best = 0.15f; var bo = 0
            for (o in -reach..reach) {
                val x = (a.x + dx * t + nx * o).roundToInt(); val y = (a.y + dy * t + ny * o).roundToInt()
                if (x < 1 || y < 1 || x >= e.w - 1 || y >= e.h - 1) continue
                val i = y * e.w + x
                if (abs(e.gx[i] * nx + e.gy[i] * ny) < 0.9f) continue
                val v = e.s[i] * (1 - 0.35f * abs(o) / reach)
                if (v > best) { best = v; bo = o }
            }
            if (best > 0.15f) { ts += t; os += bo.toFloat(); ws += best }
        }
        if (ts.size < 18) return null
        // The line most points agree on, then a least-squares fit of those.
        var bi = 0; var bj = 0; var most = -1f
        val step = max(1, ts.size / 26)
        for (i in ts.indices step step) for (j in i + ts.size / 4 until ts.size step step) {
            val s = (os[j] - os[i]) / (ts[j] - ts[i])
            var c = 0f
            for (k in ts.indices) if (abs(os[i] + s * (ts[k] - ts[i]) - os[k]) < 1.6f) c += ws[k]
            if (c > most) { most = c; bi = i; bj = j }
        }
        if (most <= 0f) return null
        val s0 = (os[bj] - os[bi]) / (ts[bj] - ts[bi])
        var sw = 0f; var st = 0f; var so = 0f; var stt = 0f; var sto = 0f
        for (k in ts.indices) if (abs(os[bi] + s0 * (ts[k] - ts[bi]) - os[k]) < 2.2f) {
            val g = ws[k]; sw += g; st += g * ts[k]; so += g * os[k]; stt += g * ts[k] * ts[k]; sto += g * ts[k] * os[k]
        }
        val det = sw * stt - st * st
        if (abs(det) < 1e-3f) return null
        val s = (sw * sto - st * so) / det
        val c = (so - s * st) / sw
        return floatArrayOf(a.x + nx * c, a.y + ny * c, dx + nx * s, dy + ny * s)
    }

    private fun blur(a: FloatArray, w: Int, h: Int): FloatArray {
        val t = FloatArray(a.size); val o = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            t[i] = (a[if (x > 0) i - 1 else i] + 2 * a[i] + a[if (x < w - 1) i + 1 else i]) / 4
        }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            o[i] = (t[if (y > 0) i - w else i] + 2 * t[i] + t[if (y < h - 1) i + w else i]) / 4
        }
        return o
    }

    private fun dilate(a: FloatArray, w: Int, h: Int, r: Int) = spread(a, w, h, r, true)
    private fun erode(a: FloatArray, w: Int, h: Int, r: Int) = spread(a, w, h, r, false)

    internal fun spread(a: FloatArray, w: Int, h: Int, r: Int, up: Boolean): FloatArray {
        val t = FloatArray(a.size); val o = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) {
            var v = a[y * w + x]
            for (k in max(0, x - r)..min(w - 1, x + r)) { val c = a[y * w + k]; if (up) { if (c > v) v = c } else if (c < v) v = c }
            t[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = t[y * w + x]
            for (k in max(0, y - r)..min(h - 1, y + r)) { val c = t[k * w + x]; if (up) { if (c > v) v = c } else if (c < v) v = c }
            o[y * w + x] = v
        }
        return o
    }

    internal fun smooth(a: FloatArray, w: Int, h: Int, times: Int): FloatArray { var b = a; repeat(times) { b = blur(b, w, h) }; return b }
}
