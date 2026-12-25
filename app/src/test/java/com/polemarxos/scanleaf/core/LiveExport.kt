package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.sin

/** A trembling hand over still photos (LIVE_DIR, .ppm + truth.txt): how steady the outline is, plain and with [Steady]. */
class LiveExport {
    @Test fun export() {
        val dir = System.getProperty("liveDir"); assumeTrue(dir != null)
        val truth = File(dir!!, "truth.txt").readLines().filter { it.isNotBlank() }.associate { l -> l.split(" ").let { it[0] to it.drop(1).map { v -> v.toFloat() } } }
        class Sum { var right = 0; var all = 0; var jumps = 0; var gone = 0; var tremble = 0f; var small = 0 }
        val sums = java.util.TreeMap<String, Sum>(); var ms = 0L; var frames = 0
        for (f in File(dir).listFiles()!!.filter { it.extension == "ppm" }.sorted()) {
            val t = truth[f.nameWithoutExtension] ?: continue; val book = f.name.startsWith("book")
            val img = load(f).shrinkTo(700); val rnd = Random(f.name.hashCode().toLong()); val steady = Steady()
            val grain = 4 + rnd.nextInt(12); val pale = 0.45f + 0.55f * rnd.nextFloat(); val finger = rnd.nextInt(3); val fs = rnd.nextInt(4); val fa = 0.2 + 0.6 * rnd.nextDouble()
            var o1: Quad? = null; var o2: Quad? = null; var plain = emptyList<Quad>()
            for (k in 0 until 24) {
                // The hand: a slow drift, a tremble, a turn; the camera: noise, changing light, sometimes a blurred picture.
                val dx = sin(k * 0.21) * 0.012 + rnd.nextGaussian() * 0.0016; val dy = sin(k * 0.16 + 1) * 0.012 + rnd.nextGaussian() * 0.0016; val a = sin(k * 0.13) * 0.012
                fun move(x: Double, y: Double) = Pt((x + dx + (y - 0.5) * a).toFloat(), (y + dy - (x - 0.5) * a).toFloat())
                fun real(p: Pt): Pt { var x = p.x.toDouble(); var y = p.y.toDouble(); repeat(4) { val m = move(x, y); x += p.x - m.x; y += p.y - m.y }; return Pt(x.toFloat(), y.toFloat()) }
                val view = Quad(move(0.0, 0.0), move(1.0, 0.0), move(1.0, 1.0), move(0.0, 1.0)).scale(img.w.toFloat(), img.h.toFloat())
                var s = Warp.sample(img.shrinkTo(480), view.scale(img.shrinkTo(480).w / img.w.toFloat(), img.shrinkTo(480).h / img.h.toFloat()), 240 * img.w / minOf(img.w, img.h), 240 * img.h / minOf(img.w, img.h))
                if (k % 7 == 5) s = s.shrinkTo(110).let { Warp.sample(it, Quad.FULL.scale(it.w.toFloat(), it.h.toFloat()), s.w, s.h) }
                if (finger == 0) {
                    // A thumb holds the paper at one side.
                    val a0 = Pt(t[fs * 2], t[fs * 2 + 1]); val b0 = Pt(t[(fs + 1) % 4 * 2], t[(fs + 1) % 4 * 2 + 1]); val c = real(a0 * (1 - fa.toFloat()) + b0 * fa.toFloat()); val rad = s.w * 0.075f
                    for (y in 0 until s.h) for (x in 0 until s.w) if (Pt(x.toFloat(), y.toFloat()).dist(Pt(c.x * s.w, c.y * s.h)) < rad) s.px[y * s.w + x] = Img.rgb(196, 142, 118)
                }
                for (i in s.px.indices) { val p = s.px[i]; val f = { v: Int -> (120 + (v - 120) * pale).toInt() }; s.px[i] = Img.rgb(f(p shr 16 and 255), f(p shr 8 and 255), f(p and 255)) }
                val light = 1 + 0.08 * sin(k * 0.5)
                for (i in s.px.indices) { val n = (rnd.nextGaussian() * grain).toInt(); val p = s.px[i]; s.px[i] = Img.rgb(clamp255(((p shr 16 and 255) * light).toInt() + n), clamp255(((p shr 8 and 255) * light).toInt() + n), clamp255(((p and 255) * light).toInt() + n)) }
                val want = Quad.of((0..3).map { real(Pt(t[it * 2], t[it * 2 + 1])) })
                val found = listOfNotNull(Detector.quick(s, book)?.quad)
                plain = if (plain.size == found.size) plain.zip(found) { o, n -> if (o.distance(n) < 0.05f) Quad.of(o.points.zip(n.points).map { (p, q) -> p * 0.5f + q * 0.5f }) else n } else found
                val t0 = System.nanoTime(); val calm = steady.feed(s, found); ms += (System.nanoTime() - t0) / 1000; frames++
                val kind = if (book) "book" else "page"
                fun count(name: String, q: Quad?, old: Quad?) {
                    val u = sums.getOrPut("$kind $name") { Sum() }; if (k == 0) return
                    u.all++; if (q == null) { u.gone++; return }
                    if (Quad.of(q.points).let { x -> (0..3).minOf { r -> (0..3).maxOf { i -> x.points[(i + r) % 4].dist(want.points[i]) } } } < 0.035f) u.right++
                    if (old != null) { val d = old.distance(q); if (d > 0.05f) u.jumps++ else { u.tremble += d; u.small++ } }
                }
                count("before", plain.firstOrNull(), o1); count("steady", calm.firstOrNull(), o2); o1 = plain.firstOrNull(); o2 = calm.firstOrNull()
            }
        }
        File("build/live.txt").printWriter().use { o -> for ((k, s) in sums) o.println("%-12s right %.1f%%  gone %d  jumps %d  tremble %.2f%%  of %d".format(k, 100f * s.right / s.all, s.gone, s.jumps, 100 * s.tremble / s.small, s.all)); o.println("extra ${ms / 1000f / frames} ms per picture") }
    }
}
