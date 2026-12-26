package com.polemarxos.scanleaf.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class CoreTests {
    /** A photo of a page: table, paper with text lines, uneven light, noise. */
    private fun photo(q: Quad, table: Int, paper: Int, shadow: Float = 0.25f, fold: Boolean = false, seed: Int = 1): Img {
        val w = 900; val h = 1200
        val rnd = Random(seed)
        val out = Img(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val grain = (kotlin.math.sin(y * 0.05 + kotlin.math.sin(x * 0.01) * 3) * 5).toInt()
            out.px[y * w + x] = Img.rgb(clamp255((table shr 16 and 255) + grain), clamp255((table shr 8 and 255) + grain), clamp255((table and 255) + grain))
        }
        val hm = Homography.toQuad(q.scale(w.toFloat(), h.toFloat()))
        for (j in 0 until 2600) for (i in 0 until 2000) {
            val u = i / 2000.0; val v = j / 2600.0
            val p = hm.map(u, v)
            val text = v in 0.1..0.9 && u in 0.1..0.9 && (v * 45 % 1.0) < 0.45 && ((u * 60).toInt() * 7 + (v * 45).toInt() * 13) % 5 != 0 && !(fold && u in 0.42..0.58)
            var c = if (text) 60 else 255
            if (fold) c = (c * (1 - 0.55 * kotlin.math.exp(-abs(u - 0.5) * 60))).toInt()
            val x = p.x.toInt(); val y = p.y.toInt()
            if (x in 0 until w && y in 0 until h) out.px[y * w + x] = Img.rgb((paper shr 16 and 255) * c / 255, (paper shr 8 and 255) * c / 255, (paper and 255) * c / 255)
        }
        for (y in 0 until h) for (x in 0 until w) {
            val k = 1 - shadow * (x / w.toFloat()) - shadow * 0.6f * ((x + y - 1260) / 80f).coerceIn(0f, 1f)
            val o = out.px[y * w + x]; val n = rnd.nextInt(-5, 6)
            out.px[y * w + x] = Img.rgb(clamp255(((o shr 16 and 255) * k).toInt() + n), clamp255(((o shr 8 and 255) * k).toInt() + n), clamp255(((o and 255) * k).toInt() + n))
        }
        return out
    }

    private val tilted = Quad(Pt(0.16f, 0.12f), Pt(0.80f, 0.17f), Pt(0.88f, 0.86f), Pt(0.09f, 0.80f))

    private fun check(name: String, img: Img, q: Quad, limit: Float) {
        val f = Detector.exact(img)
        assertNotNull("$name: page not found", f)
        assertTrue("$name: off by ${f!!.quad.distance(q)} score ${f.score}", f.quad.distance(q) < limit)
    }

    @Test fun findsPages() {
        check("dark table", photo(tilted, 0x503828, 0xF0EEE8), tilted, 0.012f)
        check("light wood", photo(tilted, 0xC9A878, 0xF0EEE8), tilted, 0.012f)
        check("grey desk", photo(tilted, 0xC4C4C4, 0xF2F2F0), tilted, 0.012f)
        check("white desk", photo(tilted, 0xDEDEDC, 0xF6F6F4, 0.15f), tilted, 0.02f)
        val turned = Quad(Pt(0.45f, 0.10f), Pt(0.93f, 0.40f), Pt(0.55f, 0.90f), Pt(0.06f, 0.58f))
        check("turned", photo(turned, 0x405060, 0xF0EEE8), Quad.sorted(turned.points), 0.015f)
    }

    @Test fun findsPagesWithoutTheNetwork() { assertTrue(PageNet.ready); PageNet.on = false; try { assertFalse(PageNet.ready); findsPages(); assertTrue(Detector.exact(blanket().first)?.quad != null) } finally { PageNet.on = true } }

    /** A phone on which the network ended the app twice must open the camera without it; one bad end may have been the user's. */
    @Test fun networkThatCrashedIsLeftAlone() {
        val f = java.io.File.createTempFile("net", null)
        try {
            PageNet.guard = f
            f.writeText("1"); PageNet.forget(); assertTrue(PageNet.ready); assertFalse(f.exists())
            f.writeText("2"); PageNet.forget(); assertFalse(PageNet.ready); assertTrue(f.exists()); assertTrue(Detector.exact(blanket().first)?.quad != null)
        } finally { PageNet.guard = null; f.delete(); PageNet.forget() }
    }

    /** A sheet on a crumpled, striped blanket. */
    private fun blanket(): Pair<Img, Quad> {
        val img = photo(tilted, 0xC87828, 0xEDE6DA, 0.1f); val w = img.w; val h = img.h; val m = Homography.toQuad(tilted.scale(w.toFloat(), h.toFloat())); val on = BooleanArray(w * h)
        for (j in 0 until 2600) for (i in 0 until 2000) { val p = m.map(i / 2000.0, j / 2600.0); val x = p.x.toInt(); val y = p.y.toInt(); if (x in 0 until w && y in 0 until h) on[y * w + x] = true }
        for (y in 0 until h) for (x in 0 until w) if (!on[y * w + x]) {
            val f = 0.75 + 0.35 * kotlin.math.sin(x * 0.021 + 2.5 * kotlin.math.sin(y * 0.011)) * kotlin.math.cos(y * 0.017 + 1.7 * kotlin.math.sin(x * 0.013)) + if ((x + 40 * kotlin.math.sin(y * 0.01)).toInt() / 45 % 2 == 0) 0.2 else 0.0
            val c = img.px[y * w + x]; img.px[y * w + x] = Img.rgb(clamp255(((c shr 16 and 255) * f).toInt()), clamp255(((c shr 8 and 255) * f).toInt()), clamp255(((c and 255) * f).toInt()))
        }
        return img to tilted
    }

    @Test fun findsPageOnBlanket() {
        val (img, q) = blanket(); check("blanket", img, q, 0.012f)
        val live = Detector.quick(img.shrinkTo(480))!!.quad; assertTrue("live off by ${live.distance(q)}", live.distance(q) < 0.02f)
        assertEquals(1, Detector.severalExact(img).size)
        assertTrue(Detector.around(img, Pt(0.5f, 0.5f)).first().distance(q) < 0.02f)
    }

    /** Several sheets on one table: each photo is painted over the last, only inside its page. */
    private fun sheets(qs: List<Quad>, table: Int, paper: Int, shadow: Float = 0.25f): Img {
        val base = photo(qs[0], table, paper, shadow)
        for (q in qs.drop(1)) {
            val o = photo(q, table, paper, shadow, seed = 7)
            val c = q.points
            for (y in 0 until base.h) for (x in 0 until base.w) {
                val px = (x + 0.5f) / base.w; val py = (y + 0.5f) / base.h
                if ((0..3).all { i -> val a = c[i]; val b = c[(i + 1) % 4]; (b.x - a.x) * (py - a.y) - (b.y - a.y) * (px - a.x) >= 0 }) base.px[y * base.w + x] = o.px[y * base.w + x]
            }
        }
        return base
    }

    private fun checkMany(name: String, qs: List<Quad>, table: Int, paper: Int = 0xF0EEE8) {
        val f = Detector.severalExact(sheets(qs, table, paper))
        assertEquals("$name: ${f.map { it.quad }}", qs.size, f.size)
        f.zip(qs).forEach { (a, b) -> assertTrue("$name off ${a.quad.distance(b)}", a.quad.distance(b) < 0.02f) }
        assertEquals("$name live", qs.size, Detector.severalQuick(sheets(qs, table, paper).shrinkTo(320)).size)
    }

    @Test fun twoPagesInOnePhoto() {
        fun side(gap: Float) = listOf(Quad(Pt(0.06f, 0.30f), Pt(0.5f - gap / 2, 0.29f), Pt(0.49f - gap / 2, 0.74f), Pt(0.04f, 0.75f)), Quad(Pt(0.5f + gap / 2, 0.29f), Pt(0.94f, 0.30f), Pt(0.96f, 0.75f), Pt(0.49f + gap / 2, 0.74f)))
        for (g in listOf(0.03f, 0.06f, 0.12f)) { checkMany("dark, gap $g", side(g), 0x503828); checkMany("wood, gap $g", side(g), 0xC9A878) }
        checkMany("grey desk", side(0.05f), 0xB4B4B4)
        checkMany("one above the other", listOf(Quad(Pt(0.2f, 0.04f), Pt(0.8f, 0.05f), Pt(0.81f, 0.47f), Pt(0.19f, 0.46f)), Quad(Pt(0.19f, 0.52f), Pt(0.81f, 0.53f), Pt(0.82f, 0.96f), Pt(0.18f, 0.95f))), 0x405060)
        checkMany("askew", listOf(Quad(Pt(0.10f, 0.20f), Pt(0.48f, 0.12f), Pt(0.53f, 0.52f), Pt(0.14f, 0.60f)), Quad(Pt(0.58f, 0.42f), Pt(0.93f, 0.46f), Pt(0.89f, 0.88f), Pt(0.53f, 0.83f))), 0x503828)
    }

    @Test fun onePageStaysOne() {
        for (t in listOf(0x503828, 0xC9A878, 0xC4C4C4, 0xDEDEDC)) Detector.severalExact(photo(tilted, t, 0xF0EEE8)).let { assertEquals("${t.toString(16)} ${it.map { f -> f.quad }}", 1, it.size) }
        // An open book: a fold is not a gap.
        val q = Quad(Pt(0.06f, 0.25f), Pt(0.95f, 0.27f), Pt(0.93f, 0.75f), Pt(0.05f, 0.73f))
        assertEquals(1, Detector.severalExact(photo(q, 0x503828, 0xF0EEE8, fold = true)).size)
        // Two white boxes printed on a tinted page.
        val page = photo(tilted, 0x503828, 0xB8C8D8, 0.1f)
        val hm = Homography.toQuad(tilted.scale(page.w.toFloat(), page.h.toFloat()))
        for (j in 0..1500) for (i in 0..1500) for (k in 0..1) { val p = hm.map(0.08 + k * 0.45 + 0.39 * i / 1500, 0.12 + 0.75 * j / 1500); page.px[p.y.toInt() * page.w + p.x.toInt()] = Img.rgb(246, 246, 246) }
        assertEquals(1, Detector.severalExact(page).size)
    }

    @Test fun noPageNoGuess() {
        val rnd = Random(4)
        val plain = Img(600, 800); for (i in plain.px.indices) { val v = 180 + rnd.nextInt(-6, 7); plain.px[i] = Img.rgb(v, v, v) }
        assertNull(Detector.quick(plain))
    }

    @Test fun flattensToRealShape() {
        // A real A4 page seen by a camera from the side.
        val w = 3000; val h = 4000; val f = 0.75 * 4000
        val a = Math.toRadians(35.0)
        fun see(x: Double, y: Double): Pt {
            val yy = y * Math.cos(a); val z = 520 + y * Math.sin(a)
            return Pt(((x * f / z + w / 2) / w).toFloat(), ((yy * f / z + h / 2) / h).toFloat())
        }
        val q = Quad(see(-105.0, -148.5), see(105.0, -148.5), see(105.0, 148.5), see(-105.0, 148.5))
        assertEquals(210 / 297.0, Warp.aspect(q.scale(3000f, 4000f), w, h), 0.02)
        val page = Warp.page(photo(tilted, 0x503828, 0xF0EEE8), tilted, 800)
        assertTrue(maxOf(page.w, page.h) <= 800)
    }

    @Test fun removesShadow() {
        val img = photo(tilted, 0x503828, 0xF0EEE8, shadow = 0.45f)
        val page = Warp.page(img, tilted, 900)
        // Average of small patches: single points have noise.
        fun light(i: Img, x: Int, y: Int): Double { var s = 0; for (a in -4..4) for (b in -4..4) s += Img.luma(i[x + a, y + b]); return s / 81.0 }
        fun unevenness(i: Img) = abs(light(i, i.w / 30, i.h / 30) - light(i, i.w * 29 / 30, i.h * 29 / 30))
        assertTrue(unevenness(page) > 35)
        val left = unevenness(Filters.apply(page, Filter.NO_SHADOWS)); assertTrue("before ${unevenness(page)} after $left", left < 14)
        val clean = Filters.apply(page, Filter.CLEAN)
        val a = light(clean, clean.w / 30, clean.h / 30); val b = light(clean, clean.w * 29 / 30, clean.h * 29 / 30)
        assertTrue("clean $a $b", a > 244 && b > 244)
        val bw = Filters.apply(page, Filter.BW)
        assertTrue(bw.px.all { it == -1 || it == 0xFF000000.toInt() })
        val ink = bw.px.count { it != -1 } / bw.px.size.toFloat()
        assertTrue("ink $ink", ink in 0.12f..0.36f)
    }

    /** Panels keep their colours and a black box stays black, while the paper around them becomes white. */
    @Test fun picturesSurvive() {
        val w = 800; val h = 1200
        val img = Img(w, h)
        fun box(x: Int, y: Int) = when { x in 60..740 && y in 60..500 -> Img.rgb(110, 190, 70); x in 60..380 && y in 560..1140 -> Img.rgb(14, 14, 16); x in 430..740 && y in 560..1140 -> Img.rgb(50, 20, 70); else -> Img.rgb(240, 238, 232) }
        for (y in 0 until h) for (x in 0 until w) { val c = box(x, y); val k = 1 - 0.35f * x / w; img.px[y * w + x] = Img.rgb(((c shr 16 and 255) * k).toInt(), ((c shr 8 and 255) * k).toInt(), ((c and 255) * k).toInt()) }
        val c = Filters.apply(Img(w, h, img.px.copyOf()), Filter.CLEAN)
        for (x in listOf(25, 400, 775)) assertTrue("paper", Img.luma(c[x, 30]) > 240)
        val green = c[400, 280]; assertTrue("green ${green.toString(16)}", (green shr 8 and 255) - (green and 255) > 70 && Img.luma(green) < 215)
        assertTrue("black", Img.luma(c[220, 850]) < 20)
        val violet = c[600, 850]; assertTrue("violet ${violet.toString(16)}", (violet and 255) in 30..140 && (violet and 255) - (violet shr 8 and 255) > 18)
    }

    @Test fun splitsBook() {
        val q = Quad(Pt(0.06f, 0.25f), Pt(0.95f, 0.27f), Pt(0.93f, 0.75f), Pt(0.05f, 0.73f))
        val (l, r) = Book.split(photo(q, 0x503828, 0xF0EEE8, fold = true), q)
        val mid = Homography.toQuad(q).map(0.5, 0.0)
        assertEquals(-mid.x.toDouble() + Homography.toQuad(q).inverse(mid).x + mid.x, 0.5, 1e-3)
        assertTrue("${l.tr} $mid", l.tr.dist(mid) < 0.012f && l.tr == r.tl && l.br == r.bl)
    }

    /** A thin booklet lies flat: no dark fold, only the strip without print, a trace of light, and the book is not in the middle of the photo. */
    @Test fun splitsFlatBooklet() {
        for (table in listOf(0x5A2E22, 0x202022, 0xB8B8B8)) for (off in listOf(-0.06f, 0f, 0.05f)) for (turned in listOf(false, true)) {
            val q = Quad(Pt(0.12f + off, 0.22f), Pt(0.88f + off, 0.24f), Pt(0.87f + off, 0.72f), Pt(0.11f + off, 0.70f))
            val img = photo(q, table, 0xF4F2EE, 0.12f, fold = false)
            val hm = Homography.toQuad(q.scale(img.w.toFloat(), img.h.toFloat()))
            for (j in 0..1500) for (i in 0..2200) {
                val u = i / 2200f; val v = j / 1500f; val x = if (u < 0.5f) u else u - 0.5f
                val line = v in 0.06f..0.93f && (v * 40) % 1f < 0.4f && x in 0.045f..(if ((v * 40).toInt() % 7 == 3) 0.2f else 0.455f) && (u * 90) % 1f < 0.75f
                val p = hm.map(u.toDouble(), v.toDouble()); val k = p.y.toInt() * img.w + p.x.toInt()
                img.px[k] = if (line) Img.rgb(40, 40, 40) else if (u < 0.5f) Img.rgb(232, 230, 226) else Img.rgb(224, 222, 218)
            }
            val whole = Detector.exact(if (turned) img.rotate(90) else img, book = true)
            val b = Book.split(if (turned) img.rotate(90) else img, whole!!.quad)
            val t = Homography.toQuad(q).map(0.5, 0.0); val e = Homography.toQuad(q).map(0.5, 1.0)
            val got = if (turned) b.first.rotate(270) else b.first
            assertTrue("table ${table.toString(16)} off $off turned $turned: $got, fold $t $e", got.tr.dist(t) < 0.014f && got.br.dist(e) < 0.014f)
        }
    }

    /** The phone turned to landscape over the book, lying flat: the photo comes out sideways. */
    @Test fun splitsBookSideways() {
        val q = Quad(Pt(0.06f, 0.25f), Pt(0.95f, 0.27f), Pt(0.93f, 0.75f), Pt(0.05f, 0.73f))
        val up = photo(q, 0x503828, 0xF0EEE8, fold = true)
        val straight = Book.split(up, q); assertEquals(0, straight.turn)
        val side = Book.split(up.rotate(90), q.rotate(90)); assertEquals(270, side.turn)
        assertTrue(side.first.distance(straight.first.rotate(90)) < 0.02f && side.second.distance(straight.second.rotate(90)) < 0.02f)
    }

    /** Comic pages: white space between panels is not a gap between sheets, and a black panel is not the page. */
    @Test fun comicPageIsOnePage() {
        for ((table, paper) in listOf(0x503828 to 0xF0EEE8, 0xC9A878 to 0xF0EEE8, 0xC8C8C8 to 0xF4F4F2)) {
            val img = photo(tilted, table, paper, 0.15f, fold = false)
            val hm = Homography.toQuad(tilted.scale(img.w.toFloat(), img.h.toFloat()))
            val panels = listOf(floatArrayOf(.07f, .05f, .93f, .34f), floatArrayOf(.07f, .37f, .48f, .66f), floatArrayOf(.52f, .37f, .93f, .66f), floatArrayOf(.07f, .69f, .93f, .95f))
            val inks = listOf(0x101012, 0x3A7D44, 0x7A2F8F, 0x101012)
            for (j in 0..2600) for (i in 0..2000) {
                val u = i / 2000f; val v = j / 2600f
                val k = panels.indexOfFirst { u in it[0]..it[2] && v in it[1]..it[3] }
                val inside = u in 0.03f..0.97f && v in 0.03f..0.97f
                if (!inside) continue
                val p = hm.map(u.toDouble(), v.toDouble()); img.px[p.y.toInt() * img.w + p.x.toInt()] = (255 shl 24) or if (k >= 0) inks[k] else paper
            }
            val f = Detector.severalExact(img)
            assertEquals("${table.toString(16)} ${f.map { it.quad }}", 1, f.size)
            assertTrue("${table.toString(16)} ${f[0].quad.distance(tilted)}", f[0].quad.distance(tilted) < 0.02f)
        }
    }

    @Test fun idCardRealSize() {
        val card = Img(856, 540).also { it.px.fill(Img.rgb(20, 90, 160)) }
        val s = IdCard.sheet(listOf(card, card))
        val across = (0 until s.w).count { s[it, s.h / 3] != -1 }
        assertEquals(85.6 / 210 * s.w, across.toDouble(), 4.0)
        assertTrue(s[s.w / 2, s.h * 2 / 3] != -1 && s[s.w / 2, s.h / 2] == -1)
    }

    @Test fun autoShutterOncePerPage() {
        val a = photo(tilted, 0x503828, 0xF0EEE8).shrinkTo(120)
        val b = Img(a.w, a.h, IntArray(a.w * a.h) { if (it % a.w > a.w / 2) a.px[it] else Img.rgb(30, 30, 30) })
        val s = AutoShutter(900)
        var shots = 0
        for (t in 0..4000 step 100) if (s.feed(tilted, a, t.toLong())) shots++
        assertEquals(1, shots)
        for (t in 4100..8000 step 100) if (s.feed(tilted, b, t.toLong())) shots++
        assertEquals(2, shots)
        // A shaking hand never triggers it.
        s.reset()
        for (t in 0..4000 step 100) if (s.feed(tilted.map { Pt(it.x + (t / 100 % 3) * 0.04f, it.y) }, a, t.toLong())) shots++
        assertEquals(2, shots)
    }

    @Test fun rotation() {
        val i = Img(3, 2, intArrayOf(1, 2, 3, 4, 5, 6))
        assertArrayEquals(intArrayOf(4, 1, 5, 2, 6, 3), i.rotate(90).px)
        assertArrayEquals(i.px, i.rotate(90).rotate(270).px)
        assertArrayEquals(i.rotate(180).px, i.rotate(90).rotate(90).px)
        assertEquals(0f, tilted.rotate(90).rotate(270).distance(tilted), 1e-4f)
    }

    @Test fun texts() {
        assertTrue(Texts.isWord("κεραμικής", 17f) && Texts.isWord("έως", 0f) && Texts.isWord("7", 90f))
        assertFalse(Texts.isWord("—", 21f) || Texts.isWord("|", 5f) || Texts.isWord("", 95f))
        assertTrue(Texts.matches("αθηνα λογαριασμός", "Λογαριασμοί", "λογαριασμος ρεύματος ΑΘΉΝΑ"))
        assertFalse(Texts.matches("πατρα", "Αθήνα"))
        assertEquals(listOf(1..3, 5..5, 8..10), Texts.ranges("1-3, 5; 8-", 10))
        assertEquals(listOf(12..12), Texts.ranges("12", 20))
        for (bad in listOf("", "0", "4-2", "11", "a", "-", "1--2")) assertNull(bad, Texts.ranges(bad, 10))
        assertEquals("a-b-c", Texts.fileName("a/b:c"))
        assertEquals("ScanLeaf", Texts.fileName("  "))
    }

    @Test fun writesPdf() {
        val font = File("src/main/res/raw/glyphless.ttf").readBytes()
        val o = ByteArrayOutputStream()
        val p = PdfWriter(o, font, "Δοκιμή", Paper.A4, "20261224031200+02'00'")
        val w = 200; val h = 283; val row = (w + 7) / 8
        p.page(PageImage.Bits(w, h, ByteArray(row * h) { if ((it / row) % 20 < 3) 0 else -1 }),
            listOf(Word("Καλημέρα", 0.1f, 0.1f, 0.4f, 0.14f), Word("κόσμε", 0.45f, 0.1f, 0.6f, 0.14f), Word("Hello", 0.1f, 0.2f, 0.3f, 0.24f)),
            listOf(Placed(Signature("s", listOf(listOf(Pt(0f, 0f), Pt(0.5f, 1f), Pt(1f, 0f))), 2f), 0.5f, 0.8f, 0.3f, 10f, Placed.BLUE).ink(w / h.toFloat())))
        p.page(PageImage.Bits(h, w, ByteArray((h + 7) / 8 * w) { -1 }))
        p.finish()
        val f = File("build/test-out/writer.pdf"); f.parentFile!!.mkdirs(); f.writeBytes(o.toByteArray())
        val s = String(o.toByteArray(), Charsets.ISO_8859_1)
        assertTrue(s.startsWith("%PDF-1.7") && s.trimEnd().endsWith("%%EOF"))
        // Every entry of the table points at its object.
        val start = Regex("startxref\n(\\d+)").find(s)!!.groupValues[1].toInt()
        val rows = s.substring(start).lines().drop(3).takeWhile { it.endsWith(" n ") }
        rows.forEachIndexed { i, l -> assertTrue(s.startsWith("${i + 1} 0 obj", l.take(10).toInt())) }
        assertTrue(rows.size > 8)
    }

    /** Tapping chooses: each of two sheets, a picture on one of them after the second tap, and it is followed when the hand moves. */
    @Test fun tapChooses() {
        fun scene(dx: Int): Img {
            val img = Img(600, 800); val rnd = Random(4)
            fun box(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) { for (y in y0..y1) for (x in x0 + dx..x1 + dx) img.px[y * 600 + x] = c }
            img.px.fill(Img.rgb(92, 66, 48))
            box(30, 200, 285, 560, Img.rgb(238, 236, 230)); box(325, 200, 575, 560, Img.rgb(238, 236, 230)); box(350, 230, 550, 400, Img.rgb(60, 100, 140))
            for (i in img.px.indices) { val n = rnd.nextInt(-5, 6); val p = img.px[i]; img.px[i] = Img.rgb(clamp255((p shr 16 and 255) + n), clamp255((p shr 8 and 255) + n), clamp255((p and 255) + n)) }
            return img
        }
        fun q(x0: Int, y0: Int, x1: Int, y1: Int) = Quad(Pt(x0 / 600f, y0 / 800f), Pt(x1 / 600f, y0 / 800f), Pt(x1 / 600f, y1 / 800f), Pt(x0 / 600f, y1 / 800f))
        val a = scene(0); val left = q(30, 200, 285, 560); val right = q(325, 200, 575, 560); val pic = q(350, 230, 550, 400)
        val p = Picker(); assertNull(p.feed(a))
        p.tap(Pt(0.2f, 0.4f)); assertTrue("left ${p.feed(a)}", p.quad!!.distance(left) < 0.03f)
        p.tap(Pt(0.75f, 0.4f)); val first = p.feed(a)!!; p.tap(Pt(0.76f, 0.4f)); val second = p.feed(a)!!
        val both = listOf(first, second)
        assertTrue("$both", both.any { it.distance(right) < 0.03f } && both.any { it.distance(pic) < 0.03f })
        // Moves with the hand, and the photo gives the exact sides.
        val shifted = q(if (second.distance(pic) < 0.03f) 370 else 345, if (second.distance(pic) < 0.03f) 230 else 200, if (second.distance(pic) < 0.03f) 570 else 595, if (second.distance(pic) < 0.03f) 400 else 560)
        repeat(6) { p.feed(scene(20)) }; assertTrue("moved ${p.quad}", p.quad!!.distance(shifted) < 0.02f)
        assertTrue(Detector.chosen(scene(20), second).distance(shifted) < 0.012f)
        p.tap(Pt(0.5f, 0.05f)); assertNull(p.feed(a))
    }

    /** Lines that sink towards the fold come out straight, straight ones stay as they are, and nothing printed is lost. */
    @Test fun straightensLines() {
        fun page(bend: Float): Img {
            val w = 1000; val h = 1400; val img = Img(w, h); val rnd = Random(2)
            val gaps = Array(60) { BooleanArray(80) { rnd.nextInt(6) == 0 } }
            for (y in 0 until h) for (x in 0 until w) {
                val d = bend * h * kotlin.math.exp(-(w - x) / 140f); val v = y / h.toFloat(); val yy = (y - d * (1 - v) + d * 0.6f * v) / 30f
                val r = yy.toInt(); val on = r in 2..44 && x in 80..930 && yy % 1f < 0.4f && !gaps[r][x / 13] && x % 13 < 9
                img.px[y * w + x] = if (on) Img.rgb(45, 45, 45) else Img.rgb(240, 238, 234)
            }
            return img
        }
        assertNull(Flatten.find(page(0f), Quad.FULL, 0))
        val bent = page(0.045f)
        for (turn in listOf(0, 90, 180, 270)) {
            val photo = bent.rotate((360 - turn) % 360)
            val c = Flatten.find(photo, Quad.FULL, turn, Flatten.Bound.RIGHT); assertNotNull("turn $turn", c)
            assertTrue("${c!!.top.last()}", c.top.last() in 0.018f..0.05f && abs(c.top.first()) < 0.004f && c.bottom.last() < 0f)
            val flat = Flatten.page(photo, Quad.FULL, 1400, turn, c)
            assertTrue(flat.w < flat.h && abs(flat.w - 1000) < 3)
            // Straight now: nothing more to do.
            assertTrue(Flatten.find(flat, Quad.FULL, 0).let { it == null || it.size < 0.006f })
        }
    }

    /** A bent upper edge and a round corner show table; it is painted like paper, and the print stays. */
    @Test fun paintsTableAway() {
        for (table in listOf(0x5A3A28, 0x26282A)) {
            val w = 900; val h = 1200; val rnd = Random(3); val img = Img(w, h); val black = ArrayList<Int>()
            fun paper(x: Int, y: Int): Boolean { val u = (x - 100) / 700f; val bend = 100 + 26 * (4 * u * (1 - u)); val dx = x - 760; val dy = y - 1060; return x in 100..800 && y > bend && y < 1100 && !(dx > 0 && dy > 0 && dx * dx + dy * dy > 1600) }
            for (y in 0 until h) for (x in 0 until w) {
                val on = paper(x, y); val print = on && y in 160..1040 && x in 150..750 && y % 24 < 9 && x % 17 < 11
                if (print) black += y * w + x
                val c = if (print) 0x282828 else if (on) 0xECEAE4 else table; val n = rnd.nextInt(-5, 6)
                img.px[y * w + x] = Img.rgb(clamp255((c shr 16 and 255) + n), clamp255((c shr 8 and 255) + n), clamp255((c and 255) + n))
            }
            val q = Quad(Pt(100f / w, 100f / h), Pt(800f / w, 100f / h), Pt(800f / w, 1100f / h), Pt(100f / w, 1100f / h)); val old = img.px.copyOf()
            assertTrue(Trim.clean(img, q) > 0.005f)
            val page = Warp.page(img, q, 1000); val dark = (0 until page.h).sumOf { y -> (0 until page.w).count { x -> (x < 25 || y < 40 || x > page.w - 25 || y > page.h - 40) && Img.luma(page[x, y]) < 170 } }
            assertTrue("table left: $dark", dark < 60)
            assertTrue(black.all { img.px[it] == old[it] })
        }
    }

    /** One bad picture among good ones does not move the live outline; a new page is taken after a few pictures. */
    @Test fun liveOutlineIsCalm() {
        val q = Quad(Pt(0.2f, 0.2f), Pt(0.8f, 0.2f), Pt(0.8f, 0.8f), Pt(0.2f, 0.8f)); val bad = Quad(Pt(0.2f, 0.2f), Pt(0.8f, 0.2f), Pt(0.8f, 0.5f), Pt(0.2f, 0.5f))
        val empty = Img(240, 320).also { it.px.fill(-0x777778) }
        val s = Steady(); assertTrue(s.feed(empty, emptyList()).isEmpty())
        repeat(6) { s.feed(empty, listOf(q)) }
        for (f in listOf(listOf(bad), emptyList(), listOf(q), listOf(bad), listOf(q))) assertTrue(s.feed(empty, f).single().distance(q) < 0.01f)
        var n = 0; while (s.feed(empty, listOf(bad)).single().distance(bad) > 0.01f) { n++; assertTrue(n < 8) }
        // Nothing there any more.
        n = 0; while (s.feed(empty, emptyList()).isNotEmpty()) { n++; assertTrue(n < 12) }
    }

    /** A black page full of pictures keeps its light in the clean look; a sheet of text still becomes white. */
    @Test fun cleanLookKeepsPictures() {
        val rnd = Random(9); val comic = Img(600, 900); comic.px.fill(Img.rgb(18, 18, 20))
        for (r in 0..2) for (c in 0..2) for (y in 20 + r * 295..295 + r * 295) for (x in 20 + c * 192..200 + c * 192) {
            val g = (x * 3 + y * 2) % 130; comic.px[y * 600 + x] = if ((x - 80 - c * 192) * (x - 80 - c * 192) + (y - 70 - r * 295) * (y - 70 - r * 295) < 1600) Img.rgb(214, 210, 200) else Img.rgb(40 + g, 60 + g * (r + 1) / 3, 50 + g * (c + 1) / 3)
        }
        fun mean(i: Img) = i.px.map { Img.luma(it) }.average()
        val before = mean(comic); val out = Filters.apply(Img(600, 900, comic.px.copyOf()), Filter.CLEAN)
        assertTrue("$before -> ${mean(out)}", mean(out) in before * 0.85..before * 1.15)
        assertTrue(out.px.count { Img.luma(it) > 250 } < out.px.size * 0.03)
        val text = Img(600, 900); for (i in text.px.indices) { val x = i % 600; val y = i / 600; val n = rnd.nextInt(-3, 4); text.px[i] = if (y % 30 < 9 && x in 60..540 && x % 13 < 8) Img.rgb(60, 58, 55) else Img.rgb(190 - x / 12 + n, 186 - x / 12 + n, 176 - x / 12 + n) }
        assertTrue(Filters.apply(text, Filter.CLEAN).px.count { Img.luma(it) > 240 } > text.px.size * 0.6)
    }

    /** A thick book: the page lies lower than the outline says, and leaves below stick out at its side. Both go, the page stays. */
    @Test fun pageWithoutLeavesAndTable() {
        val w = 1000; val h = 1300; val rnd = Random(5); val img = Img(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = when {
                y !in 150..1149 || x < 100 || x > 899 -> 0xC8B8A0
                x > 850 -> intArrayOf(0xE0E0E0, 0x303030, 0xB0B0B0, 0x202428, 0xF0F0F0, 0x484848)[((x - 851) / 5) % 6]
                y in 200..1100 && x in 150..800 && (y - 200) % 230 > 14 && (x - 150) % 220 > 12 -> if ((x / 40 + y / 50) % 2 == 0) 0x3A7A58 else 0x9A5030
                else -> 0x121214
            }
            val n = rnd.nextInt(-5, 6); img.px[y * w + x] = Img.rgb(clamp255((c shr 16 and 255) + n), clamp255((c shr 8 and 255) + n), clamp255((c and 255) + n))
        }
        fun q(x0: Int, y0: Int, x1: Int, y1: Int) = Quad(Pt(x0 / 1000f, y0 / 1300f), Pt(x1 / 1000f, y0 / 1300f), Pt(x1 / 1000f, y1 / 1300f), Pt(x0 / 1000f, y1 / 1300f))
        val got = Snug.page(img, q(100, 110, 900, 1200), 3)
        assertTrue("$got", got.distance(q(100, 150, 851, 1150)) < 0.012f)
    }

    /** Two photos of a glossy, bent page: the shine is at another place in each; together they show the whole print. */
    @Test fun twoPhotosTakeShineAway() {
        val rnd = Random(11); val letters = Array(40) { IntArray(40) { rnd.nextInt(1 shl 12) } }
        fun print(u: Float, v: Float): Int {
            val x = (u * 40).toInt().coerceIn(0, 39); val y = (v * 40).toInt().coerceIn(0, 39)
            val fx = u * 40 - x; val fy = v * 40 - y
            if (u < 0.05f || u > 0.95f || v < 0.05f || v > 0.95f) return 0xEEECE6
            if (y in 12..18) { return if ((x / 5 + y / 3) % 2 == 0) 0x3A7050 else 0x8A5A30 }
            val bit = (fy / 0.7f * 4).toInt() * 3 + (fx / 0.8f * 3).toInt()
            return if (fy < 0.7f && fx < 0.8f && ((letters[y][x] shr bit) and 1) == 1) 0x282828 else 0xEEECE6
        }
        fun photo(q: Quad, shine: Float, bend: Float, light: Float): Img {
            val img = Img(900, 1200); val hm = Homography.toQuad(q.scale(900f, 1200f))
            for (y in 0 until 1200) for (x in 0 until 900) {
                val c = hm.inverse(Pt(x + 0.5f, y + 0.5f)); val on = c.x in 0f..1f && c.y in 0f..1f
                val p = if (on) print(c.x, (c.y + bend * kotlin.math.sin(c.x * 3.1f) * c.y).coerceIn(0f, 1f)) else 0x3C2E24
                val d = (c.x - shine - 0.05f * c.y) / 0.045f; val s = if (on) 330f * kotlin.math.exp(-d * d) else 0f; val n = rnd.nextInt(-4, 5)
                fun ch(z: Int): Int { val v = (p shr z) and 255; return clamp255((v * light + s + n).toInt()) }
                img.px[y * 900 + x] = Img.rgb(ch(16), ch(8), ch(0))
            }
            return img
        }
        val qa = Quad(Pt(.10f, .08f), Pt(.90f, .10f), Pt(.89f, .92f), Pt(.09f, .90f)); val qb = Quad(Pt(.13f, .09f), Pt(.91f, .07f), Pt(.88f, .90f), Pt(.12f, .93f))
        val clean = photo(qa, 9f, 0f, 1f); val a = photo(qa, 0.35f, 0f, 1f); val b = photo(qb, 0.55f, 0.012f, 0.9f)
        // Compared small: the light counts, not the rims of single dots.
        fun off(p: Img): Float { val x = Warp.page(p, qa, 800).shrinkTo(80); val y = Warp.page(clean, qa, 800).shrinkTo(80); var t = 0L; for (i in x.px.indices) t += abs(Img.luma(x.px[i]) - Img.luma(y.px[i])); return t / x.px.size.toFloat() }
        // With this one photo alone the shine goes, but what it burnt white stays lost. A page without shine stays as it is.
        val alone = Img(a.w, a.h, a.px.copyOf()); val share = Shine.clean(alone, listOf(qa)); assertTrue("$share: ${off(a)} -> ${off(alone)}", share > 0.01f && off(alone) < off(a) * 0.85f)
        val same = Img(clean.w, clean.h, clean.px.copyOf()); assertEquals(0f, Shine.clean(same, listOf(qa)), 0f); assertArrayEquals(clean.px, same.px)
        val before = off(a); val found = Glare.match(a, qa, b, listOf(Quad(qb.tr, qb.br, qb.bl, qb.tl))); assertNotNull(found); assertTrue("$found", found!!.distance(qb) < 0.01f)
        val part = Glare.merge(a, qa, b, found); val after = off(a)
        assertTrue("$part: $before -> $after", part in 0.03f..0.4f && after < before * 0.35f)
        // Another page is refused.
        val other = Img(900, 1200); for (i in other.px.indices) other.px[i] = if ((i % 900 / 60 + i / 900 / 90) % 3 == 0) Img.rgb(30, 30, 30) else Img.rgb(230, 230, 230)
        assertNull(Glare.match(a, qa, other, listOf(qa)))
    }

    /** The clean look sharpens the print and leaves grain alone. */
    @Test fun printGetsSharper() {
        val rnd = Random(3); val p = Img(600, 800)
        for (y in 0 until 800) for (x in 0 until 600) { val on = x in 60..540 && y in 60..740; val e = if (on) (kotlin.math.sin(x * 0.7) * 90).toInt() else 0; val n = rnd.nextInt(-2, 3); val v = clamp255((if (on) 130 else 225) + e + n); p.px[y * 600 + x] = Img.rgb(v, v, v) }
        val out = Filters.apply(Img(600, 800, p.px.copyOf()), Filter.CLEAN)
        assertTrue("${Filters.sharpness(p, Quad.FULL)} ${Filters.sharpness(out, Quad.FULL)}", Filters.sharpness(out, Quad.FULL) > Filters.sharpness(p, Quad.FULL) * 1.2f)
        fun rim(i: Img): Double { val l = ArrayList<Int>(); for (y in 10 until 40) for (x in 100 until 500) l += Img.luma(i[x, y]); val m = l.average(); return l.sumOf { (it - m) * (it - m) } / l.size }
        assertTrue("${rim(p)} ${rim(out)}", rim(out) < rim(p) * 1.8 + 1)
    }
}
