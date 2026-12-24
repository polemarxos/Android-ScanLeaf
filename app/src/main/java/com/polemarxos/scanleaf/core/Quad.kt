package com.polemarxos.scanleaf.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Float) = Pt(x * k, y * k)
    fun dist(o: Pt) = hypot(x - o.x, y - o.y)
}

/** The four corners of a page, clockwise from the top left. Stored as fractions (0..1) of the photo. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val points get() = listOf(tl, tr, br, bl)

    fun map(f: (Pt) -> Pt) = Quad(f(tl), f(tr), f(br), f(bl))
    fun scale(sx: Float, sy: Float) = map { Pt(it.x * sx, it.y * sy) }
    fun with(i: Int, p: Pt) = of(points.toMutableList().also { it[i] = p })

    fun area(): Float {
        val p = points
        var s = 0f
        for (i in 0..3) { val a = p[i]; val b = p[(i + 1) % 4]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }

    fun isConvex(): Boolean {
        val p = points
        var sign = 0
        for (i in 0..3) {
            val a = p[i]; val b = p[(i + 1) % 4]; val c = p[(i + 2) % 4]
            val z = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (z > 0) 1 else if (z < 0) -1 else 0
            if (s == 0 || (sign != 0 && s != sign)) return false
            sign = s
        }
        return true
    }

    /** Largest distance between matching corners. */
    fun distance(o: Quad) = points.zip(o.points).maxOf { (a, b) -> a.dist(b) }

    /** Turns with the photo: [degrees] clockwise, quarter turns, corner names follow what is now up. */
    fun rotate(degrees: Int): Quad = when (((degrees % 360) + 360) % 360) {
        90 -> sorted(points.map { Pt(1 - it.y, it.x) })
        180 -> sorted(points.map { Pt(1 - it.x, 1 - it.y) })
        270 -> sorted(points.map { Pt(it.y, 1 - it.x) })
        else -> this
    }

    companion object {
        val FULL = Quad(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))

        fun of(p: List<Pt>) = Quad(p[0], p[1], p[2], p[3])

        /** Puts four corners in order: clockwise, starting from the one nearest the top left. */
        fun sorted(p: List<Pt>): Quad {
            val cx = p.map { it.x }.average().toFloat()
            val cy = p.map { it.y }.average().toFloat()
            val round = p.sortedBy { atan2(it.y - cy, it.x - cx) }
            val start = round.indices.minByOrNull { round[it].x + round[it].y }!!
            return of(List(4) { round[(start + it) % 4] })
        }
    }
}

/** A flat page seen at an angle: maps the straightened page (0..1) to the photo and back. */
class Homography(private val m: DoubleArray) {
    fun map(u: Double, v: Double): Pt {
        val d = m[6] * u + m[7] * v + m[8]
        return Pt(((m[0] * u + m[1] * v + m[2]) / d).toFloat(), ((m[3] * u + m[4] * v + m[5]) / d).toFloat())
    }

    fun values() = m.copyOf()

    /** Photo → page (0..1). */
    fun inverse(p: Pt): Pt {
        val x = p.x.toDouble(); val y = p.y.toDouble()
        val u = (m[4] * m[8] - m[5] * m[7]) * x + (m[2] * m[7] - m[1] * m[8]) * y + (m[1] * m[5] - m[2] * m[4])
        val v = (m[5] * m[6] - m[3] * m[8]) * x + (m[0] * m[8] - m[2] * m[6]) * y + (m[2] * m[3] - m[0] * m[5])
        val d = (m[3] * m[7] - m[4] * m[6]) * x + (m[1] * m[6] - m[0] * m[7]) * y + (m[0] * m[4] - m[1] * m[3])
        return Pt((u / d).toFloat(), (v / d).toFloat())
    }

    companion object {
        /** Unit square → quad. */
        fun toQuad(q: Quad): Homography {
            val x0 = q.tl.x.toDouble(); val y0 = q.tl.y.toDouble()
            val x1 = q.tr.x.toDouble(); val y1 = q.tr.y.toDouble()
            val x2 = q.br.x.toDouble(); val y2 = q.br.y.toDouble()
            val x3 = q.bl.x.toDouble(); val y3 = q.bl.y.toDouble()
            val dx1 = x1 - x2; val dx2 = x3 - x2; val sx = x0 - x1 + x2 - x3
            val dy1 = y1 - y2; val dy2 = y3 - y2; val sy = y0 - y1 + y2 - y3
            val det = dx1 * dy2 - dx2 * dy1
            val g = (sx * dy2 - dx2 * sy) / det
            val h = (dx1 * sy - sx * dy1) / det
            return Homography(doubleArrayOf(x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h, 1.0))
        }
    }
}

object Warp {
    const val A4 = 210.0 / 297.0
    private const val LETTER = 8.5 / 11.0
    private const val CARD = 85.6 / 53.98

    /** Real width / height of the page, from how its sides converge (Zhang & He, whiteboard scanning). */
    fun aspect(q: Quad, w: Int, h: Int): Double {
        val cx = w / 2.0; val cy = h / 2.0
        fun v(p: Pt) = doubleArrayOf(p.x - cx, p.y - cy, 1.0)
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val m1 = v(q.tl); val m2 = v(q.tr); val m3 = v(q.bl); val m4 = v(q.br)
        val plain = ((q.tl.dist(q.tr) + q.bl.dist(q.br)) / (q.tl.dist(q.bl) + q.tr.dist(q.br))).toDouble()
        val c14 = cross(m1, m4)
        val k2 = dot(c14, m3) / dot(cross(m2, m4), m3)
        val k3 = dot(c14, m2) / dot(cross(m3, m4), m2)
        if (!k2.isFinite() || !k3.isFinite()) return plain
        val n2 = DoubleArray(3) { k2 * m2[it] - m1[it] }
        val n3 = DoubleArray(3) { k3 * m3[it] - m1[it] }
        val long = max(w, h).toDouble()
        var f2 = -(n2[0] * n3[0] + n2[1] * n3[1]) / (n2[2] * n3[2])
        // Phone main cameras: focal length 0.55–1.6 × the long side. Anything else is noise from a nearly flat view.
        if (!f2.isFinite() || f2 < (0.55 * long).let { it * it } || f2 > (1.6 * long).let { it * it }) f2 = (0.75 * long).let { it * it }
        val a = sqrt((n2[0] * n2[0] + n2[1] * n2[1]) / f2 + n2[2] * n2[2])
        val b = sqrt((n3[0] * n3[0] + n3[1] * n3[1]) / f2 + n3[2] * n3[2])
        val r = a / b
        return if (r.isFinite() && r > plain * 0.6 && r < plain * 1.7) r else plain
    }

    /** Paper sizes people actually scan: a small measuring error should not make A4 slightly wrong. */
    fun snap(r: Double): Double {
        for (s in doubleArrayOf(A4, 1 / A4, LETTER, 1 / LETTER, CARD, 1 / CARD)) if (abs(r / s - 1) < 0.03) return s
        return r
    }

    /** Width and height of the finished page. */
    fun size(src: Img, quad: Quad, maxSide: Int): Pair<Int, Int> {
        val q = quad.scale(src.w.toFloat(), src.h.toFloat())
        val r = if (quad == Quad.FULL) src.w.toDouble() / src.h else snap(aspect(q, src.w, src.h))
        val oh = max(max(q.tl.dist(q.bl), q.tr.dist(q.br)).toDouble(), max(q.tl.dist(q.tr), q.bl.dist(q.br)) / r)
        val s = min(1.0, maxSide / max(oh * r, oh))
        return max(8, (oh * r * s).roundToInt()) to max(8, (oh * s).roundToInt())
    }

    /** Cuts the page out of the photo and makes it flat. */
    fun page(src: Img, quad: Quad, maxSide: Int, aspect: Double? = null): Img {
        val q = quad.scale(src.w.toFloat(), src.h.toFloat())
        val r = aspect ?: if (quad == Quad.FULL) src.w.toDouble() / src.h else snap(aspect(q, src.w, src.h))
        val wide = max(q.tl.dist(q.tr), q.bl.dist(q.br)).toDouble()
        val tall = max(q.tl.dist(q.bl), q.tr.dist(q.br)).toDouble()
        // Keep the sharper direction's detail.
        var oh = max(tall, wide / r)
        var ow = oh * r
        val s = min(1.0, maxSide / max(ow, oh))
        ow *= s; oh *= s
        val nw = max(8, ow.roundToInt()); val nh = max(8, oh.roundToInt())
        // The outermost half percent often shows a hair of the table behind the page.
        val cut = if (quad == Quad.FULL) q else Homography.toQuad(q).let { m -> val e = 0.005; Quad(m.map(e, e), m.map(1 - e, e), m.map(1 - e, 1 - e), m.map(e, 1 - e)) }
        if (quad == Quad.FULL && aspect == null) return if (nw < src.w * 0.6) src.resize(nw, nh) else sample(src, q, nw, nh)
        return sample(src, cut, nw, nh)
    }

    fun sample(src: Img, q: Quad, nw: Int, nh: Int): Img {
        val m = Homography.toQuad(q).values()
        val out = Img(nw, nh)
        val sw = src.w; val sh = src.h; val s = src.px
        rows(nh) { y ->
            val v = (y + 0.5) / nh
            var xn = m[1] * v + m[2]; var yn = m[4] * v + m[5]; var dn = m[7] * v + m[8]
            val du = 1.0 / nw
            xn += m[0] * du / 2; yn += m[3] * du / 2; dn += m[6] * du / 2
            var o = y * nw
            for (x in 0 until nw) {
                val fx = xn / dn - 0.5; val fy = yn / dn - 0.5
                xn += m[0] * du; yn += m[3] * du; dn += m[6] * du
                val cx = if (fx < 0) 0.0 else if (fx > sw - 1) (sw - 1).toDouble() else fx
                val cy = if (fy < 0) 0.0 else if (fy > sh - 1) (sh - 1).toDouble() else fy
                val x0 = cx.toInt(); val y0 = cy.toInt()
                val ax = ((cx - x0) * 256).toInt(); val ay = ((cy - y0) * 256).toInt()
                val x1 = if (x0 + 1 < sw) x0 + 1 else x0
                val row0 = y0 * sw; val row1 = if (y0 + 1 < sh) row0 + sw else row0
                val a = s[row0 + x0]; val b = s[row0 + x1]; val c = s[row1 + x0]; val d = s[row1 + x1]
                val wa = (256 - ax) * (256 - ay); val wb = ax * (256 - ay); val wc = (256 - ax) * ay; val wd = ax * ay
                val r = ((a shr 16 and 255) * wa + (b shr 16 and 255) * wb + (c shr 16 and 255) * wc + (d shr 16 and 255) * wd) shr 16
                val g = ((a shr 8 and 255) * wa + (b shr 8 and 255) * wb + (c shr 8 and 255) * wc + (d shr 8 and 255) * wd) shr 16
                val bl = ((a and 255) * wa + (b and 255) * wb + (c and 255) * wc + (d and 255) * wd) shr 16
                out.px[o++] = Img.rgb(r, g, bl)
            }
        }
        return out
    }
}
