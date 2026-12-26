package com.polemarxos.scanleaf.core

/**
 * The outline on the live picture, kept calm. One picture alone often errs (grain, a thumb on the edge, a blur), so the last
 * ones vote: the shape seen most often is shown, it follows the page without trembling, and stays when it is missed for a moment.
 */
class Steady {
    private var shown = emptyList<Quad>()
    private val seen = ArrayDeque<List<Quad>>()
    private val track = ArrayDeque<List<Quad>>()
    private var missed = 0

    fun reset() { shown = emptyList(); seen.clear(); track.clear(); missed = 0 }

    /** [found]: what was seen in [img] just now. */
    fun feed(img: Img, found: List<Quad>): List<Quad> {
        seen.addFirst(found); while (seen.size > 12) seen.removeLast()
        if (shown.isEmpty()) return take(found)
        // Where it is now: seen directly, or still there but not as the best shape of this picture.
        val now = if (same(shown, found, 0.045f)) found else if (PageNet.ready) null else shown.map { Detector.follow(img, it) }.let { l -> if (l.all { it != null }) l.filterNotNull() else null }
        val best = seen.filter { it.isNotEmpty() }.maxByOrNull { votes(it) }
        // Several sheets are only looked for now and then: they need fewer votes.
        val more = if (best != null && best.size > shown.size) 0.8f else 1.6f
        if (best != null && !same(best, shown, NEAR) && votes(best) > votes(shown) + more) return take(seen.first { same(it, best, NEAR) })
        if (now == null) { missed++; if (missed > 8) return take(found); return shown }
        missed = 0
        track.addFirst(match(shown, now)); while (track.size > 3) track.removeLast()
        shown = shown.mapIndexed { i, o -> calm(o, middle(track.map { it[i] })) }
        return shown
    }

    private fun votes(q: List<Quad>): Float { var w = 1f; var s = 0f; for (l in seen) { if (same(l, q, NEAR)) s += w; w *= 0.88f }; return s }

    private fun take(l: List<Quad>): List<Quad> { shown = l; missed = 0; track.clear(); if (l.isNotEmpty()) track.addFirst(l); return l }

    /** The middle one of the last three places of every corner: a single slip does not count. */
    private fun middle(l: List<Quad>): Quad {
        if (l.size < 3) return l[0]
        fun mid(f: (Pt) -> Float, i: Int) = l.map { f(it.points[i]) }.sorted()[1]
        return Quad.of(List(4) { i -> Pt(mid({ it.x }, i), mid({ it.y }, i)) })
    }

    /** Trembling is filtered away, real movement is followed at once. */
    private fun calm(o: Quad, n: Quad): Quad {
        val m = o.points.zip(n.points).map { (a, b) -> b - a }.reduce { a, b -> a + b } * 0.25f
        // The whole page moved, or only one corner shakes.
        val all = m.dist(Pt(0f, 0f)); val k = (0.22f + all * 60f).coerceAtMost(0.85f)
        return Quad.of(o.points.zip(n.points).map { (a, b) -> val rest = (b - a) - m; a + m * k + rest * 0.25f })
    }

    private fun match(a: List<Quad>, b: List<Quad>) = a.map { x -> b.minByOrNull { it.distance(x) }!! }
    private fun same(a: List<Quad>, b: List<Quad>, near: Float) = a.size == b.size && a.isNotEmpty() && a.all { x -> b.any { it.distance(x) < near } }

    private companion object { const val NEAR = 0.07f }
}
