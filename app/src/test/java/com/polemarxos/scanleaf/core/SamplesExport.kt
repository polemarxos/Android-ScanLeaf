package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Pictures as binary PPM: Android's class path has no desktop image reader. */
internal fun load(f: File): Img {
    val b = f.readBytes()
    var i = 2
    fun num(): Int { while (b[i] <= 32) i++; var v = 0; while (b[i] > 32) v = v * 10 + (b[i++] - 48); return v }
    val w = num(); val h = num(); num(); i++
    return Img(w, h, IntArray(w * h) { k -> val o = i + k * 3; Img.rgb(b[o].toInt() and 255, b[o + 1].toInt() and 255, b[o + 2].toInt() and 255) })
}

internal fun Img.save(f: File) {
    f.parentFile?.mkdirs()
    val o = ByteArray(w * h * 3)
    for (k in 0 until w * h) { val p = px[k]; o[k * 3] = (p shr 16).toByte(); o[k * 3 + 1] = (p shr 8).toByte(); o[k * 3 + 2] = p.toByte() }
    f.outputStream().use { it.write("P6\n$w $h\n255\n".toByteArray()); it.write(o) }
}

/** Runs the engine on real photos (SAMPLES_DIR, .ppm) and writes the results to app/build/samples-out; see tools/samples.py. */
class SamplesExport {
    @Test fun export() {
        val dir = System.getProperty("samplesDir")
        assumeTrue(dir != null)
        val out = File("build/samples-out").apply { deleteRecursively(); mkdirs() }
        val log = StringBuilder()
        File(dir!!).listFiles()!!.filter { it.extension == "ppm" }.sorted().forEach { f ->
            val img = load(f)
            val small = img.shrinkTo(480)
            val measuring = File(dir, "truth.txt").exists()
            if (!measuring) repeat(3) { Detector.quick(small) }
            val t0 = System.nanoTime(); val q = Detector.quick(small)
            val t1 = System.nanoTime(); val found = Detector.exact(img)
            val t2 = System.nanoTime()
            fun line(kind: String, d: Detector.Found?, ns: Long) = log.append(
                "%s %s %.2f %d %s\n".format(java.util.Locale.US, f.nameWithoutExtension, kind, d?.score ?: 0f, ns / 1_000_000,
                    d?.quad?.points?.joinToString(" ") { "%.4f %.4f".format(java.util.Locale.US, it.x, it.y) } ?: "-"))
            line("quick", q, t1 - t0); line("exact", found, t2 - t1)
            if (measuring) line("parts${Detector.severalQuick(small).size}", found, 0)
            if (!measuring) { val t3 = System.nanoTime(); val many = Detector.severalQuick(small); val t4 = System.nanoTime()
            Detector.severalExact(img).forEachIndexed { i, d -> line("sheet${i + 1}of${many.size}", d, t4 - t3) } }
            val quad = found?.quad ?: Quad.FULL
            if (f.name.startsWith("book")) {
                val whole = Detector.exact(img, book = true)
                line("whole", whole, 0)
                val parts = Book.split(img, whole?.quad ?: Quad.FULL); val (a, b) = parts
                line("left", Detector.Found(a, 1f), 0); line("right", Detector.Found(b, 1f), 0)
                val sa = Snug.page(img, a, parts.bound[0]); val t5 = System.nanoTime(); val sb = Snug.page(img, b, parts.bound[1]); val t6 = System.nanoTime()
                line("pageL", Detector.Found(sa, 1f), 0); line("pageR", Detector.Found(sb, 1f), t6 - t5)
                Warp.page(img, a, 1200).save(File(out, f.nameWithoutExtension + "-left.ppm"))
                Warp.page(img, b, 1200).save(File(out, f.nameWithoutExtension + "-right.ppm"))
            }
            else line("snug", found?.let { it.copy(quad = Snug.page(img, it.quad, -1)) }, 0)
            // Looks take time: not for the measuring sets.
            if (measuring) return@forEach
            val page = Warp.page(img, quad, 1600)
            for (flt in Filter.entries) Filters.apply(Img(page.w, page.h, page.px.copyOf()), flt).save(File(out, "${f.nameWithoutExtension}-${flt.ordinal + 1}.ppm"))
        }
        File(out, "log.txt").writeText(log.toString())
    }
}
