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

    /** For the live picture: quick, a few pixels of error. [book]: both pages are wanted, so the middle of the picture (the fold) lies well inside. */
    fun quick(img: Img, book: Boolean = false): Found? { val s = img.shrinkTo(SMALL); return onPaper(s, search(s, book)) }

    /** For a taken photo: quick search, then each side is moved onto the real edge. */
    fun exact(img: Img, book: Boolean = false): Found? {
        val mid = img.shrinkTo(1100)
        val f = onPaper(mid.shrinkTo(400), search(mid.shrinkTo(SMALL), book, deep = true)) ?: return null
        return f.copy(quad = refine(mid, f.quad))
    }

    /**
     * On a chequered cloth, planks or a carpet the straightest line is often on the table, not on the paper. A side with
     * only table just inside it moves in to where the light paper begins. Without a shape ([f] null) all four sides must be found so.
     */
    private fun onPaper(img: Img, f: Found?): Found? {
        var now = f
        // With one side in its place the others show better.
        repeat(3) { val next = tighter(img, now); if (next === now) return now; now = next }
        return now
    }

    private fun tighter(img: Img, f: Found?): Found? {
        val w = img.w; val h = img.h
        val q = (f?.quad ?: Quad.FULL).scale(w - 1f, h - 1f)
        val m = Homography.toQuad(q)
        val r = max(2, max(w, h) / 90)
        val rgb = List(3) { c -> closed(FloatArray(w * h) { (img.px[it] shr (16 - 8 * c) and 255).toFloat() }, w, h, r) }
        fun at(p: Pt): Int? { val x = p.x.roundToInt(); val y = p.y.roundToInt(); return if (x in 0 until w && y in 0 until h) y * w + x else null }
        fun light(i: Int) = (rgb[0][i] + 2 * rgb[1][i] + rgb[2][i]) / 4
        // The colour of the paper: the lighter part of the middle.
        val middle = (0 until 900).mapNotNull { at(m.map(0.25 + 0.5 * (it % 30) / 29, 0.25 + 0.5 * (it / 30) / 29)) }
        if (middle.size < 400) return f
        val bright = middle.sortedBy { light(it) }.drop(middle.size / 2)
        val ref = FloatArray(3) { c -> bright.map { rgb[c][it] }.average().toFloat() }
        val all = (ref[0] + 2 * ref[1] + ref[2]) / 4
        if (all < 110) return f
        // The light falls off over the page: a plane through the light of 5 x 5 places in the middle.
        val spots = middle.groupBy { (it % w) * 5 / w * 100 + (it / w) * 5 / h }.values.filter { it.size > 12 }.map { c -> val b = c.sortedBy { light(it) }; floatArrayOf(b.map { it % w }.average().toFloat(), b.map { it / w }.average().toFloat(), light(b[b.size * 3 / 4])) }.filter { it[2] > 0.6f * all }
        val mx = spots.map { it[0] }.average().toFloat(); val my = spots.map { it[1] }.average().toFloat(); val ml = spots.map { it[2] }.average().toFloat()
        var xx = 1f; var yy = 1f; var xy = 0f; var xl = 0f; var yl = 0f
        for (c in spots) { val x = c[0] - mx; val y = c[1] - my; val l = c[2] - ml; xx += x * x; yy += y * y; xy += x * y; xl += x * l; yl += y * l }
        val det = xx * yy - xy * xy
        val sx = if (spots.size < 5 || det < 1f) 0f else (xl * yy - yl * xy) / det; val sy = if (spots.size < 5 || det < 1f) 0f else (yl * xx - xl * xy) / det
        fun here(i: Int) = (ml + sx * (i % w - mx) + sy * (i / w - my)).coerceIn(0.62f * all, 1.3f * all)
        if (spots.isEmpty()) return f
        fun paper(i: Int): Boolean { val l = light(i); return l > 0.82f * here(i) && (0..2).all { c -> abs(rgb[c][i] / l - ref[c] / all) < 0.09f } }
        if (middle.count { paper(it) } < middle.size * 0.6f) return f
        // Light threads and squares of the table are small: they go away, the page stays.
        val o = max(3, max(w, h) / 28)
        val mask = spread(spread(FloatArray(w * h) { if (paper(it)) 1f else 0f }, w, h, o, false), w, h, o, true)

        // For each side: how far in the paper begins, as a line s -> a + b * s.
        val n = 48
        val moved = Array(4) { side ->
            fun p(s: Double, d: Double) = when (side) { 0 -> m.map(s, d); 1 -> m.map(1 - d, s); 2 -> m.map(1 - s, 1 - d); else -> m.map(d, 1 - s) }
            val deep = FloatArray(n) { k ->
                val s = 0.04 + 0.92 * k / (n - 1); var d = 0.0
                while (d < 0.46 && at(p(s, d)).let { it == null || mask[it] < 0.5f }) d += 0.004
                if (d >= 0.46) 9f else d.toFloat()
            }
            var line: FloatArray? = null; var most = 0
            for (i in 0 until n) for (j in i + n / 4 until n) {
                if (deep[i] > 1 || deep[j] > 1) continue
                val b = (deep[j] - deep[i]) / (j - i); if (abs(b) * n > 0.3f) continue
                val a = deep[i] - b * i; val c = deep.indices.count { abs(deep[it] - a - b * it) < 0.010f }
                if (c > most) { most = c; line = floatArrayOf(a, a + b * (n - 1)) }
            }
            val l = line
            if (l == null || most < n * (if (f == null) 0.6f else 0.55f)) return@Array if (f == null) return f else null
            if (max(l[0], l[1]) < 0.022f) return@Array null
            // The light really drops at that line: paper that only gets darker towards its edge has no such step.
            val steps = (0 until n).count { k -> val d = l[0] + (l[1] - l[0]) * k / (n - 1); val s = 0.04 + 0.92 * k / (n - 1)
                val u = at(p(s, d + 0.014)); val v = at(p(s, d - 0.016)); u != null && v != null && light(v) < 0.88f * light(u) }
            if (steps < n * 0.5f) return@Array if (f == null) return f else null
            if (f != null) {
                // A coloured frame printed on the page has a colour that is not found outside of it; table does not differ.
                fun look(from: Float, to: Float): List<Int> = (0 until n).flatMap { k -> (0..8).mapNotNull { z -> at(p(0.04 + 0.92 * k / (n - 1), (from + (to - from) * z / 8).toDouble())) } }.map { img.px[it] }
                val mean = (l[0] + l[1]) / 2
                val strip = look(mean * 0.15f, mean * 0.75f); val out = look(-0.12f, -0.01f)
                if (strip.isNotEmpty() && out.size > n * 2 && (0..2).any { c ->
                    val x = strip.sumOf { it shr (16 - 8 * c) and 255 } / strip.size; val o2 = out.map { it shr (16 - 8 * c) and 255 }.sorted()
                    x < o2[o2.size / 12] - 14 || x > o2[o2.size * 11 / 12] + 14
                }) return@Array null
            }
            // Ends of the line at the corners of the old shape.
            val e = (l[1] - l[0]) / 0.92f * 0.04f
            val u = p(0.0, (l[0] - e).toDouble()); val v = p(1.0, (l[1] + e).toDouble())
            floatArrayOf(u.x, u.y, v.x - u.x, v.y - u.y)
        }
        if (moved.all { it == null }) return f
        val p = q.points
        val lines = List(4) { i -> moved[i] ?: floatArrayOf(p[i].x, p[i].y, p[(i + 1) % 4].x - p[i].x, p[(i + 1) % 4].y - p[i].y) }
        val out = List(4) { i ->
            val s = lines[(i + 3) % 4]; val t = lines[i]
            val d = s[2] * t[3] - s[3] * t[2]; if (abs(d) < 1e-3f) return f
            val k = ((t[0] - s[0]) * t[3] - (t[1] - s[1]) * t[2]) / d
            Pt(((s[0] + s[2] * k) / (w - 1)).coerceIn(0f, 1f), ((s[1] + s[3] * k) / (h - 1)).coerceIn(0f, 1f))
        }
        val better = Quad.of(out)
        return if (better.isConvex() && better.area() > 0.12f) Found(better, f?.score ?: 0.5f) else f
    }

    /** Every clear shape in the picture, best first, also those that lie inside of others: a photo on a page, one panel, one card of many. */
    private fun shapes(img: Img, most: Int, fits: (Quad) -> Boolean): List<Found> {
        val e = edges(img, 3); val all = ArrayList<Found>()
        each(e, 0.03f) { q, mean, low, bright, _, area ->
            if (mean > 0.42f && low > 0.24f) {
                val u = Quad.sorted(q.points.map { Pt((it.x / (e.w - 1)).coerceIn(0f, 1f), (it.y / (e.h - 1)).coerceIn(0f, 1f)) })
                // Bare table between a sheet and the border of the photo is not a shape: with one side on the border the light must change at the others all along.
                val c = u.points; val border = (0..3).any { i -> val a = c[i]; val b = c[(i + 1) % 4]; (a.x < 0.01f && b.x < 0.01f) || (a.y < 0.01f && b.y < 0.01f) || (a.x > 0.99f && b.x > 0.99f) || (a.y > 0.99f && b.y > 0.99f) }
                if (border && !framed(img, u)) return@each
                if (fits(u)) all += Found(u, (0.6f * mean + 0.4f * low + 0.08f * bright) * (0.93f + 0.07f * min(1f, sqrt(area / 0.5f))))
            }
        }
        val out = ArrayList<Found>()
        for (f in all.sortedByDescending { it.score }) { if (out.size >= most) break; if (out.none { it.quad.distance(f.quad) < 0.07f }) out += f }
        return out
    }

    /** Each side inside the photo has another colour just outside of it than just inside, nearly all along. */
    private fun framed(img: Img, q: Quad): Boolean {
        val m = Homography.toQuad(q.scale(img.w - 1f, img.h - 1f))
        for (side in 0..3) {
            var seen = 0; var differs = 0
            for (k in 0 until 24) {
                val t = (k + 0.5) / 24
                fun at(d: Double): Int? { val p = when (side) { 0 -> m.map(t, d); 1 -> m.map(1 - d, t); 2 -> m.map(t, 1 - d); else -> m.map(d, t) }; val x = p.x.roundToInt(); val y = p.y.roundToInt(); return if (x in 0 until img.w && y in 0 until img.h) img[x, y] else null }
                val a = at(0.018) ?: continue; val b = at(-0.018) ?: continue
                seen++; if (abs(Img.luma(a) - Img.luma(b)) > 18 || abs(warm(a) - warm(b)) > 18) differs++
            }
            if (seen > 5 && differs < seen * 0.8f) return false
        }
        return true
    }

    /** The shapes around a point that was tapped, best first. */
    fun around(img: Img, p: Pt): List<Quad> = shapes(img.shrinkTo(SMALL), 6) { inside(p, it) }.map { it.quad }.let { l ->
        // After the clearest one first those inside of it, then the larger ones.
        val sheet = severalQuick(img).takeIf { it.size > 1 }?.firstOrNull { inside(p, it.quad) }?.quad
        val first = sheet ?: l.firstOrNull() ?: return emptyList()
        listOf(first) + l.filter { it.distance(first) >= 0.07f }.sortedBy { it.area() > first.area() }
    }

    /** The same shape again a moment later, or null when it cannot be seen now. */
    fun follow(img: Img, q: Quad): Quad? = shapes(img.shrinkTo(SMALL), 1) { it.distance(q) < 0.09f }.firstOrNull()?.quad

    /** A shape chosen on the live picture, with its exact sides in the photo. */
    fun chosen(img: Img, q: Quad): Quad {
        val mid = img.shrinkTo(1100)
        return refine(mid, follow(mid, q) ?: q)
    }

    private const val WIDE = 320

    /**
     * Separate sheets in one photo, in reading order. One page (or none) gives a list of one (or none).
     * Sheets count as separate only when the table shows between them, so columns, boxes and folds never split a page.
     */
    fun severalQuick(img: Img): List<Found> = apart(img.shrinkTo(WIDE)) ?: listOfNotNull(quick(img))

    fun severalExact(img: Img): List<Found> {
        val mid = img.shrinkTo(1100)
        val many = apart(mid.shrinkTo(WIDE)) ?: return listOfNotNull(exact(img))
        return many.map { it.copy(quad = refine(mid, it.quad)) }
    }

    private fun apart(img: Img): List<Found>? {
        val e = edges(img, 2)
        val all = ArrayList<Found>()
        // Of a sheet at least two sides face the open table; a panel has none.
        each(e) { q, mean, low, _, outer, _ -> if (mean > 0.42f && low > 0.28f && outer > 0.27f) all += Found(q, 0.6f * mean + 0.4f * low) }
        if (all.size < 2) return null
        // The best few of each place, then only those that stand out from what is around them on every side.
        val sheets = ArrayList<Found>()
        for (f in all.sortedByDescending { it.score }) {
            if (sheets.size >= 14) break
            if (sheets.none { it.quad.distance(f.quad) < 0.035f * max(e.w, e.h) } && standsOut(img, f.quad)?.let { sameTable(it) } == true) sheets += f
        }
        var best: List<Found>? = null; var top = 0f
        for (i in sheets.indices) for (j in i + 1 until sheets.size) {
            val a = sheets[i]; val b = sheets[j]
            if (!fit(a, b) || !open(img, e, a.quad, b.quad)) continue
            val value = min(a.score, b.score) * sqrt((a.quad.area() + b.quad.area()) / (e.w.toFloat() * e.h))
            if (value > top) { top = value; best = listOf(a, b) }
        }
        val pair = best ?: return null
        val out = pair.toMutableList()
        for (f in sheets) if (out.size < 4 && f !in out && out.all { fit(it, f) } && out.any { open(img, e, it.quad, f.quad) }) out += f
        // White boxes printed on one larger page: that page is clearly bigger than the boxes together.
        val around = hull(out.flatMap { it.quad.points })
        val whole = search(img)?.let { it.copy(quad = it.quad.scale(e.w - 1f, e.h - 1f)) }
        if ((sheets + listOfNotNull(whole)).any { w -> w !in out && w.quad.area() > 1.15f * around && out.all { inside(it.quad, w.quad) } }) return null
        val cut = out.map { f -> Found(Quad.sorted(f.quad.points.map { Pt((it.x / (e.w - 1)).coerceIn(0f, 1f), (it.y / (e.h - 1)).coerceIn(0f, 1f)) }), f.score) }
        return order(cut)
    }

    /** Area of the tightest outline around the points. */
    private fun hull(points: List<Pt>): Float {
        val p = points.sortedWith(compareBy({ it.x }, { it.y }))
        fun half(l: List<Pt>): List<Pt> {
            val h = ArrayList<Pt>()
            for (c in l) {
                while (h.size > 1 && (h[h.size - 1].x - h[h.size - 2].x) * (c.y - h[h.size - 2].y) - (h[h.size - 1].y - h[h.size - 2].y) * (c.x - h[h.size - 2].x) <= 0) h.removeAt(h.size - 1)
                h += c
            }
            return h.dropLast(1)
        }
        val o = half(p) + half(p.reversed())
        var s = 0f
        for (i in o.indices) { val a = o[i]; val b = o[(i + 1) % o.size]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }

    /** Left to right; pages clearly below the others come after them. */
    private fun order(l: List<Found>): List<Found> {
        fun cy(f: Found) = f.quad.points.map { it.y }.average()
        fun cx(f: Found) = f.quad.points.map { it.x }.average()
        val tall = l.minOf { f -> f.quad.points.maxOf { it.y } - f.quad.points.minOf { it.y } }
        val rows = ArrayList<MutableList<Found>>()
        for (f in l.sortedBy { cy(it) }) { val r = rows.lastOrNull(); if (r != null && cy(f) - cy(r[0]) < tall * 0.5) r += f else rows += mutableListOf(f) }
        return rows.flatMap { r -> r.sortedBy { cx(it) } }
    }

    private fun fit(a: Found, b: Found): Boolean {
        val x = a.quad.area(); val y = b.quad.area()
        return min(x, y) / max(x, y) > 0.5f && !overlap(a.quad, b.quad)
    }

    /**
     * Between two sheets the table runs through: a line along the gap, and on past both ends, meets no edge.
     * The white space between the panels of a comic ends at the edge of the paper.
     */
    private fun open(img: Img, e: Edges, a: Quad, b: Quad): Boolean {
        fun centre(q: Quad) = q.points.reduce { x, y -> x + y } * 0.25f
        fun facing(q: Quad, to: Pt): Pair<Pt, Pt> {
            val p = q.points
            return (0..3).map { p[it] to p[(it + 1) % 4] }.minByOrNull { (u, v) -> ((u + v) * 0.5f).dist(to) }!!
        }
        val (a0, a1) = facing(a, centre(b)); val fb = facing(b, centre(a))
        // The corners may run round either way: the ends that lie next to each other belong together.
        val (b0, b1) = if (a0.dist(fb.first) + a1.dist(fb.second) < a0.dist(fb.second) + a1.dist(fb.first)) fb else fb.second to fb.first
        val from = (a0 + b0) * 0.5f; val to = (a1 + b1) * 0.5f
        val len = from.dist(to); if (len < 20) return false
        val d = (to - from) * (1 / len)
        fun at(t: Float): Int? { val x = (from.x + d.x * t).roundToInt(); val y = (from.y + d.y * t).roundToInt(); return if (x in 0 until e.w && y in 0 until e.h) y * e.w + x else null }
        // The same colour just inside and just outside each end; soft shadows change slower than that.
        fun same(out: IntProgression, ins: IntProgression, zero: Float, way: Float, free: Boolean): Boolean {
            fun look(p: IntProgression): Pair<Double, Double>? { val c = p.mapNotNull { k -> at(zero + way * k)?.takeIf { i -> if (!free) return@takeIf true; val on = Pt((i % e.w).toFloat(), (i / e.w).toFloat()); !inside(on, a) && !inside(on, b) }?.let { img.px[it] } }; return if (c.size < 3) null else c.map { Img.luma(it) }.sorted()[c.size / 2].toDouble() to c.map { warm(it) }.sorted()[c.size / 2].toDouble() }
            val o = look(out) ?: return true; val i = look(ins) ?: return true
            // A shadow changes brightness and tint together, so the tint is compared as a part of the brightness.
            return abs(o.first - i.first) < 24 && abs(o.second / (o.first + 12) - i.second / (i.first + 12)) < 0.11
        }
        if (!same(4..9, -9..-4, 0f, -1f, false) || !same(4..9, -9..-4, len, 1f, false) ||
            // A little further out as well, but not where an askew sheet reaches past the end.
            !same(11..16, -9..-4, 0f, -1f, true) || !same(11..16, -9..-4, len, 1f, true)) return false
        var hits = 0
        for (t in 6 until (len - 6).toInt()) {
            val i = at(t.toFloat()) ?: continue
            // Only edges that cross the line; the sheets beside it run along with it.
            if (e.s[i] > 0.42f && abs(e.gx[i] * d.x + e.gy[i] * d.y) > 0.75f) hits++
        }
        return hits < len * 0.12f
    }

    private fun inside(p: Pt, q: Quad): Boolean {
        val c = q.points; var pos = 0; var neg = 0
        for (i in 0..3) { val a = c[i]; val b = c[(i + 1) % 4]; if ((b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x) >= 0) pos++ else neg++ }
        return pos == 0 || neg == 0
    }
    private fun inside(a: Quad, b: Quad): Boolean { val c = a.points.reduce { x, y -> x + y } * 0.25f; return a.points.all { inside(it + (c - it) * 0.06f, b) } }

    /** True when more than a sliver of one lies on the other. */
    private fun overlap(a: Quad, b: Quad): Boolean {
        fun hits(q: Quad, o: Quad): Int {
            var n = 0
            val h = Homography.toQuad(q)
            for (i in 0..9) for (j in 0..9) if (inside(h.map((i + 0.5) / 10, (j + 0.5) / 10), o)) n++
            return n
        }
        return hits(a, b) > 2 || hits(b, a) > 2
    }

    /**
     * Along every side the sheet looks different from what lies next to it. Returns the colours next to it
     * (brightness, tint) side by side, or null when some side just goes on.
     */
    private fun standsOut(img: Img, q: Quad): List<FloatArray>? {
        val p = q.points
        val cx = p.map { it.x }.average().toFloat(); val cy = p.map { it.y }.average().toFloat()
        val next = ArrayList<FloatArray>()
        for (i in 0..3) {
            val a = p[i]; val b = p[(i + 1) % 4]; val len = a.dist(b)
            var nx = -(b.y - a.y) / len; var ny = (b.x - a.x) / len
            if ((cx - a.x) * nx + (cy - a.y) * ny < 0) { nx = -nx; ny = -ny }
            var good = 0; var n = 0
            // A dark band printed across a page ends before the paper does: the table must show at both ends of the side.
            var first = 0; var last = 0
            val light = ArrayList<Float>(); val tint = ArrayList<Float>()
            for (k in 0 until 30) {
                val t = 0.02f + 0.96f * k / 29
                val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                fun at(o: Float): Int? { val xi = (x + nx * o).roundToInt(); val yi = (y + ny * o).roundToInt(); return if (xi in 0 until img.w && yi in 0 until img.h) img[xi, yi] else null }
                val outs = listOfNotNull(at(-2f), at(-3f)); val ins = listOfNotNull(at(3f), at(4f), at(5f))
                if (outs.isEmpty() || ins.isEmpty()) continue
                n++
                // Paper between letters is the brightest of the points inside.
                val paper = ins.maxByOrNull { Img.luma(it) }!!
                val ol = outs.map { Img.luma(it) }.average().toFloat(); val ot = outs.map { warm(it) }.average().toFloat()
                light += ol; tint += ot
                if (abs(Img.luma(paper) - ol) + 1.2f * abs(warm(paper) - ot) > 17) { good++; if (k < 4) first++; if (k > 25) last++ }
            }
            // A side at the border of the picture has nothing next to it.
            if (n <= 8) continue
            if (good < n * 0.72f || first < 2 || last < 2) return null
            light.sort(); tint.sort()
            next += floatArrayOf(light[light.size / 2], tint[tint.size / 2])
        }
        return next
    }

    private fun warm(p: Int) = (p shr 16 and 255) - (p and 255)

    /** The strip between two sheets is the same table that lies around them. */
    private fun sameTable(l: List<FloatArray>) = l.maxOf { it[0] } - l.minOf { it[0] } < 75 && l.maxOf { it[1] } - l.minOf { it[1] } < 38

    private class Edges(val w: Int, val h: Int, val gx: FloatArray, val gy: FloatArray, val s: FloatArray, val outer: BooleanArray)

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
        val lum = if (close > 0) closed(l, w, h, close) else l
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
        val noise = max(2.2f, min(5f, sorted[(n * 0.6).toInt()] * 1.6f))
        val s = FloatArray(n)
        for (i in 0 until n) { val m = mag[i] - noise * 0.5f; s[i] = if (m <= 0) 0f else m / (m + noise * 1.6f) }
        return Edges(w, h, gx, gy, s, outermost(s, gx, gy, w, h))
    }

    /**
     * The first clear edge met from each border of the picture, line by line: that is where the table ends.
     * Panels, boxes and photos printed on the page lie behind it, however strong they are.
     */
    private fun outermost(s: FloatArray, gx: FloatArray, gy: FloatArray, w: Int, h: Int): BooleanArray {
        val o = BooleanArray(s.size)
        fun ray(start: Int, step: Int, count: Int, across: FloatArray) {
            var i = start + step
            for (k in 1 until count - 5) {
                if (s[i] > 0.34f && abs(across[i]) > 0.5f) {
                    // Up to the ridge of this edge, one point wide on both sides.
                    var c = 0
                    while (c < 4 && s[i + step] > s[i]) { i += step; c++ }
                    o[i] = true; o[i - step] = true; o[i + step] = true
                    return
                }
                i += step
            }
        }
        for (y in 3 until h - 3) { ray(y * w, 1, w, gx); ray(y * w + w - 1, -1, w, gx) }
        for (x in 3 until w - 3) { ray(x, w, h, gy); ray((h - 1) * w + x, -w, h, gy) }
        return o
    }

    private class Line(val nx: Float, val ny: Float, val rho: Float, val angle: Float, val votes: Float, val frame: Boolean)

    private fun lines(e: Edges, most: Int): List<Line> {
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
                val v = s * (1f - abs(d) * 0.12f) * (if (e.outer[i]) 2.2f else 1f)
                acc[k * bins + r0] += v * (1 - f)
                acc[k * bins + r0 + 1] += v * f
            }
        }
        val need = min(w, h) * (if (most > 22) 0.045f else 0.07f)
        val out = ArrayList<Line>()
        while (out.size < most) {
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

    /** How much of the side a→b lies on an edge that runs the same way, and whether its left is brighter. */
    private fun support(e: Edges, a: Pt, b: Pt, bright: FloatArray): Float {
        val len = a.dist(b)
        val n = max(12, min(48, (len / 3).toInt()))
        val nx = -(b.y - a.y) / len; val ny = (b.x - a.x) / len
        var sum = 0f; var sign = 0f; var out = 0
        for (k in 0 until n) {
            val t = (k + 0.5f) / n
            val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
            var best = 0f; var bs = 0f; var first = false
            for (o in -2..2) {
                val xi = (x + nx * o).roundToInt(); val yi = (y + ny * o).roundToInt()
                if (xi < 1 || yi < 1 || xi >= e.w - 1 || yi >= e.h - 1) continue
                val i = yi * e.w + xi
                val dot = e.gx[i] * nx + e.gy[i] * ny
                if (abs(dot) < 0.88f) continue
                val v = e.s[i] * (1 - abs(o) * 0.08f)
                if (e.outer[i]) first = true
                if (v > best) { best = v; bs = if (dot > 0) v else -v }
            }
            sum += best; sign += bs; if (first) out++
        }
        bright[0] += sign / n; bright[1] = out / n.toFloat()
        return sum / n
    }

    private class Shape(val quad: Quad, val score: Float, val mean: Float, val outer: Float)

    /** [deep]: weaker lines count too, and the colours decide when the table is not calm. For photos, too slow for the live picture. */
    private fun search(img: Img, book: Boolean = false, deep: Boolean = false): Found? {
        val e = edges(img, 3)
        val all = ArrayList<Shape>()
        each(e, most = if (deep) 40 else 22) { quad, mean, low, bright, outer, area ->
            val score = (0.50f * mean + 0.25f * low + 0.08f * bright + 0.75f * outer) * (0.70f + 0.30f * min(1f, sqrt(area / 0.6f)))
            if (!book || deep || Homography.toQuad(quad).inverse(Pt(e.w / 2f, e.h / 2f)).let { it.x in 0.22f..0.78f && it.y in 0.22f..0.78f }) all += Shape(quad, score, mean, outer)
        }
        var f = all.maxByOrNull { it.score }?.takeIf { it.score > MIN_SCORE } ?: return null
        // On a calm table the first edge all around is the page. Folds of a blanket, a floor or legs make edges as well: there the page is what looks different from everything around it.
        if (deep && f.outer <= 0.85f) {
            val c = Colours(img); val best = all.sortedByDescending { it.score }.take(900); var other = best.maxByOrNull { c.fits(it) }!!
            // Of a book one page alone may differ most from the cloth. With the facing page it is twice as large, and that one is no cloth either.
            if (book) { val one = other; best.firstOrNull { b -> b.quad.area() / one.quad.area() in 1.7f..2.4f && b.mean > 0.75f * one.mean && inside(one.quad, b.quad) && c.rest(one.quad, b.quad) > 0.4f }?.let { other = it } }
            // White paper on a light table: the pictures alone differ more than the page does. They lie inside of it, and its edge comes first.
            fun open(q: Quad) = (0..3).none { i -> val a = q.points[i]; val b = q.points[(i + 1) % 4]; max(a.x, b.x) < 1 || max(a.y, b.y) < 1 || min(a.x, b.x) > e.w - 2 || min(a.y, b.y) > e.h - 2 }
            val frame = open(f.quad) && f.outer > 0.4f && f.outer > other.outer + 0.3f && inside(other.quad, f.quad)
            // Both say nearly the same: then the edges know better exactly where.
            val same = f.outer > 0.45f && Quad.sorted(f.quad.points).distance(Quad.sorted(other.quad.points)) < 0.09f * max(e.w, e.h)
            if (!frame && !same) f = Shape(c.trimmed(other.quad), other.score, other.mean, other.outer)
        }
        val clip = f.quad.map { Pt((it.x / (e.w - 1)).coerceIn(0f, 1f), (it.y / (e.h - 1)).coerceIn(0f, 1f)) }
        return Found(Quad.sorted(clip.points), f.score)
    }

    /** How different the colours in a shape are from those outside. Tints are compared as a part of the light, so that the shadow in a fold stays the same cloth. */
    private class Colours(img: Img) {
        private val w = img.w; private val h = img.h
        private val code = IntArray(w * h)
        private val all = FloatArray(BINS)
        init {
            val c = List(3) { k -> smooth(FloatArray(w * h) { (img.px[it] shr (16 - 8 * k) and 255).toFloat() }, w, h, 2) }
            fun step(v: Float) = ((v / 0.11f).roundToInt() + 3).coerceIn(0, TINTS - 1)
            for (i in code.indices) {
                val r = c[0][i]; val g = c[1][i]; val b = c[2][i]; val l = 0.3f * r + 0.59f * g + 0.11f * b
                code[i] = ((l / 256 * LIGHTS).toInt().coerceIn(0, LIGHTS - 1) * TINTS + step((r - g) / (l + 30))) * TINTS + step((0.5f * (r + g) - b) / (l + 30))
                all[code[i]]++
            }
        }

        /** Weights fitted on 800 photos with a known page (tools/make_*.py). */
        fun fits(s: Shape): Float {
            val m = Homography.toQuad(s.quad)
            val inner = FloatArray(BINS); for (a in 0 until 28) for (b in 0 until 28) count(m, 0.03 + 0.94 * a / 27, 0.03 + 0.94 * b / 27, inner)
            val part = s.quad.area() / (w.toFloat() * h)
            val outer = FloatArray(BINS) { max(0f, all[it] - inner[it] / 784f * part * w * h) }
            val whole = differ(inner, outer)
            // The same close to each side: the weakest one counts. A side on the border of the photo tells nothing.
            var least = 1f; var border = 0
            for (side in 0..3) {
                val u = FloatArray(BINS); val v = FloatArray(BINS); var seen = 0
                for (d in STRIP) for (k in 0 until 24) {
                    val t = 0.03 + 0.94 * k / 23
                    fun put(d: Double, o: FloatArray) = when (side) { 0 -> count(m, t, d, o); 1 -> count(m, 1 - d, t, o); 2 -> count(m, t, 1 - d, o); else -> count(m, d, t, o) }
                    put(d, u); if (put(-d, v)) seen++
                }
                if (seen < 36) { border++; least = min(least, 0.5f) } else least = min(least, differ(u, v))
            }
            return 4.9f * s.mean + 10.87f * whole + 15.14f * min(whole, 0.3f) - 18.73f * min(whole, 0.12f) + 1.21f * least - 0.35f * border + 4.21f * whole * kotlin.math.ln(max(part, 0.01f))
        }

        /** How much the part of [whole] outside of [one] differs from what lies around it. */
        fun rest(one: Quad, whole: Quad): Float {
            val m = Homography.toQuad(whole); val a = FloatArray(BINS); val b = FloatArray(BINS)
            for (i in 0 until 40) for (k in 0 until 40) { val u = 0.03 + 0.94 * i / 39; val v = 0.03 + 0.94 * k / 39; if (!inside(m.map(u, v), one)) count(m, u, v, a) }
            for (d in STRIP) for (k in 0 until 40) { val t = k / 39.0; count(m, t, -d, b); count(m, t, 1 + d, b); count(m, -d, t, b); count(m, 1 + d, t, b) }
            return if (a.sum() < 200 || b.sum() < 100) 0f else differ(a, b)
        }

        /** Cloth that is still inside at one side is cut off: a side moves to where the colours of the outside end. */
        fun trimmed(quad: Quad): Quad {
            var q = quad
            repeat(3) { q = cut(q) ?: return q }
            return q
        }

        private fun cut(q: Quad): Quad? {
            val m = Homography.toQuad(q)
            val inner = FloatArray(BINS); for (a in 0 until 40) for (b in 0 until 40) count(m, 0.01 + 0.98 * a / 39, 0.01 + 0.98 * b / 39, inner)
            val part = q.area() / (w.toFloat() * h)
            val outer = FloatArray(BINS) { max(0f, all[it] - inner[it] / 1600f * part * w * h) }
            if (outer.sum() < 0.05f * w * h || differ(inner, outer) < 0.25f) return null
            val a = soft(inner); val sa = a.sum()
            val n = 40; val near = -0.06; val step = 0.01; val deep = 41
            val moved = Array(4) { side ->
                fun at(t: Double, z: Double) = when (side) { 0 -> m.map(t, z); 1 -> m.map(1 - z, t); 2 -> m.map(t, 1 - z); else -> m.map(z, t) }
                // The cloth right next to this side.
                val next = FloatArray(BINS); var seen = 0
                for (d in 2..12) for (k in 0 until n) { val p = at(0.03 + 0.94 * k / (n - 1), -0.01 * d); val x = p.x.roundToInt(); val y = p.y.roundToInt(); if (x in 0 until w && y in 0 until h) { next[code[y * w + x]]++; seen++ } }
                // At the border of the photo nothing lies next to it: then what is around the page elsewhere.
                val b = soft(if (seen < 5 * n) outer else next); val sb = b.sum()
                // Above 0: more often on the page than next to it.
                val odds = FloatArray(BINS) { kotlin.math.ln((a[it] / sa + 2e-3f) / (b[it] / sb + 2e-3f)).coerceIn(-2f, 2f) }
                // sums[k][d]: all that would be cut off along line k up to depth d.
                val sums = Array(n) { k -> val t = 0.03 + 0.94 * k / (n - 1); val o = FloatArray(deep + 1)
                    for (d in 0 until deep) { val z = near + step * d
                        val p = at(t, z); val x = p.x.roundToInt(); val y = p.y.roundToInt()
                        o[d + 1] = o[d] + (if (x in 0 until w && y in 0 until h) odds[code[y * w + x]] else 0f) }
                    o }
                fun loss(i: Int, j: Int): Float { var s = 0f; for (k in 0 until n) s += sums[k][((i * (n - 1 - k) + j * k).toFloat() / (n - 1)).roundToInt()]; return s }
                val stay = loss(6, 6); var best = stay; var bi = 6; var bj = 6
                for (i in 0..deep) for (j in 0..deep) { val l = loss(i, j); if (l < best) { best = l; bi = i; bj = j } }
                // Clearly more table than page, all along the strip that goes.
                if (stay - best < GAIN * n) return@Array null
                // What goes must be the same cloth as next to it, not a margin or a black frame of the page.
                val strip = FloatArray(BINS)
                for (k in 0 until n) { val to = ((bi * (n - 1 - k) + bj * k).toFloat() / (n - 1)).roundToInt(); for (d in 6 until to) { val p = at(0.03 + 0.94 * k / (n - 1), near + step * d); val x = p.x.roundToInt(); val y = p.y.roundToInt(); if (x in 0 until w && y in 0 until h) strip[code[y * w + x]]++ } }
                if (strip.sum() > n / 2 && differ(strip, if (seen < 5 * n) outer else next) > SAME) null else floatArrayOf((near + step * bi).toFloat(), (near + step * bj).toFloat())
            }
            if (moved.all { it == null }) return null
            val lines = List(4) { side -> val z = moved[side] ?: floatArrayOf(0f, 0f)
                val (u, v) = when (side) { 0 -> m.map(0.03, z[0].toDouble()) to m.map(0.97, z[1].toDouble()); 1 -> m.map(1.0 - z[0], 0.03) to m.map(1.0 - z[1], 0.97); 2 -> m.map(0.03, 1.0 - z[0]) to m.map(0.97, 1.0 - z[1]); else -> m.map(z[0].toDouble(), 0.03) to m.map(z[1].toDouble(), 0.97) }
                floatArrayOf(u.x, u.y, v.x - u.x, v.y - u.y) }
            val out = List(4) { i -> val s = lines[(i + 3) % 4]; val t = lines[i]; val d = s[2] * t[3] - s[3] * t[2]; if (abs(d) < 1e-3f) return null
                val k = ((t[0] - s[0]) * t[3] - (t[1] - s[1]) * t[2]) / d; Pt(s[0] + s[2] * k, s[1] + s[3] * k) }
            val r = Quad(out[0], out[1], out[2], out[3])
            return if (r.isConvex() && r.area() > 0.4f * q.area()) r else null
        }

        private fun count(m: Homography, u: Double, v: Double, o: FloatArray): Boolean {
            val p = m.map(u, v); val x = p.x.roundToInt(); val y = p.y.roundToInt()
            if (x !in 0 until w || y !in 0 until h) return false
            o[code[y * w + x]]++; return true
        }

        /** 0 = the same colours, 1 = none in common. */
        private fun differ(a: FloatArray, b: FloatArray): Float {
            val p = soft(a); val q = soft(b); val sp = max(1e-3f, p.sum()); val sq = max(1e-3f, q.sum()); var s = 0f
            for (i in p.indices) { val x = p[i] / sp; val y = q[i] / sq; val z = (x + y) / 2; if (x > 0) s += x * kotlin.math.ln(x / z); if (y > 0) s += y * kotlin.math.ln(y / z) }
            return s / 2 / kotlin.math.ln(2f)
        }
        private fun soft(a: FloatArray): FloatArray { val n = TINTS * TINTS; return FloatArray(BINS) { a[it] + 0.5f * ((if (it >= n) a[it - n] else 0f) + (if (it < BINS - n) a[it + n] else 0f)) } }

        private companion object { const val GAIN = 1.5f; const val SAME = 0.35f; const val LIGHTS = 6; const val TINTS = 7; const val BINS = LIGHTS * TINTS * TINTS; val STRIP = doubleArrayOf(0.02, 0.035, 0.05, 0.065, 0.08) }
    }

    /** Every four-sided shape the lines make: support of its sides (mean, weakest), brightness step, how much is outermost, part of the picture. */
    private fun each(e: Edges, least: Float = 0.07f, most: Int = 22, use: (Quad, Float, Float, Float, Float, Float) -> Unit) {
        val ls = lines(e, most)
        val w = e.w; val h = e.h
        val frameArea = w.toFloat() * h
        val pairs = ArrayList<IntArray>()
        for (i in ls.indices) for (j in i + 1 until ls.size) {
            if (turn(ls[i], ls[j]) > 32f) continue
            if (ls[i].frame && ls[j].frame) continue
            pairs += intArrayOf(i, j)
        }
        val m = 0.04f
        val bright = FloatArray(1); val step = FloatArray(2)
        val count = ls.size
        val known = FloatArray(count * count * count) { Float.NaN }; val steps = FloatArray(count * count * count); val firsts = FloatArray(count * count * count)
        val out = FloatArray(4)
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
            if (area < least) continue
            val s1 = ac.dist(bc); val s2 = bc.dist(bd); val s3 = bd.dist(ad); val s4 = ad.dist(ac)
            if (min(s1, s3) / max(s1, s3) < 0.4f || min(s2, s4) / max(s2, s4) < 0.4f) continue
            if (min(s1 + s3, s2 + s4) / max(s1 + s3, s2 + s4) < 0.12f) continue
            val cx = (ac.x + bc.x + bd.x + ad.x) / 4; val cy = (ac.y + bc.y + bd.y + ad.y) / 4
            bright[0] = 0f
            fun side(n: Int, on: Int, from: Int, to: Int, a: Pt, b: Pt): Float {
                if (ls[on].frame) { out[n] = 0.75f; return FRAME }
                // The same side belongs to many shapes: measured once. The step is kept as seen from its left.
                val lo = min(from, to); val hi = max(from, to)
                val key = (on * count + lo) * count + hi
                if (known[key].isNaN()) { step[0] = 0f; known[key] = if (from < to) support(e, a, b, step) else support(e, b, a, step); steps[key] = step[0]; firsts[key] = step[1] }
                val p = if (from < to) a else b; val q = if (from < to) b else a
                val left = (cx - p.x) * -(q.y - p.y) + (cy - p.y) * (q.x - p.x) > 0
                bright[0] += if (left) steps[key] else -steps[key]
                out[n] = firsts[key]
                return known[key]
            }
            val ia = pairs[p][0]; val ib = pairs[p][1]; val ic = pairs[q][0]; val id = pairs[q][1]
            val s1w = side(0, ic, ia, ib, ac, bc); if (s1w < 0.12f) continue
            val s2w = side(1, ib, ic, id, bc, bd); if (s2w < 0.12f) continue
            val s3w = side(2, id, ib, ia, bd, ad); if (s3w < 0.12f) continue
            val s4w = side(3, ia, id, ic, ad, ac)
            val sides = floatArrayOf(s1w, s2w, s3w, s4w)
            val mean = sides.sum() / 4
            val low = sides.min()
            if (mean < 0.3f || low < 0.12f) continue
            use(quad, mean, low, abs(bright[0]) / 4, out.sum() / 4 * 0.6f + out.min() * 0.4f, area)
        }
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
                val v = e.s[i] * (1 - 0.35f * abs(o) / reach) * (if (e.outer[i]) 1f else 0.6f)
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

    /** Removes thin dark things (text). The table goes on past the border, so a narrow strip of it there is kept. */
    private fun closed(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val m = 2 * r; val pw = w + 2 * m; val ph = h + 2 * m
        val big = FloatArray(pw * ph) { i -> a[(i / pw - m).coerceIn(0, h - 1) * w + (i % pw - m).coerceIn(0, w - 1)] }
        val c = erode(dilate(big, pw, ph, r), pw, ph, r)
        return FloatArray(w * h) { i -> c[(i / w + m) * pw + i % w + m] }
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
