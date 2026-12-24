package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Pairs of photos (GLARE_DIR, name-1.ppm + name-2.ppm, optional corners in name.txt: 8 + 8 numbers) without reflections: app/build/glare-out. */
class GlareExport {
    @Test fun export() {
        val dir = System.getProperty("glareDir"); assumeTrue(dir != null)
        val out = File("build/glare-out").apply { deleteRecursively(); mkdirs() }; val log = StringBuilder()
        for (f in File(dir!!).listFiles()!!.filter { it.name.endsWith("-1.ppm") }.sorted()) {
            val n = f.name.removeSuffix("-1.ppm"); val a = load(f); val b = load(File(dir, "$n-2.ppm")); val t = File(dir, "$n.txt")
            fun q(l: List<Float>) = Quad(Pt(l[0], l[1]), Pt(l[2], l[3]), Pt(l[4], l[5]), Pt(l[6], l[7]))
            val c = if (t.exists()) t.readText().trim().split(Regex("\\s+")).map { it.toFloat() } else null
            val qa = c?.let { q(it) } ?: Detector.exact(a)?.quad ?: Quad.FULL
            val t0 = System.nanoTime(); val qb = Glare.match(a, qa, b, if (c != null) listOf(q(c.drop(8))) else listOfNotNull(Detector.exact(b)?.quad))
            val part = if (qb == null) -2f else Glare.merge(a, qa, b, qb); log.append("$n $part ${(System.nanoTime() - t0) / 1_000_000} ms\n"); a.save(File(out, "$n.ppm"))
        }
        File(out, "log.txt").writeText(log.toString()); print(log)
    }
}
