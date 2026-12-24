package com.polemarxos.scanleaf.scan

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Filters
import com.polemarxos.scanleaf.core.Flatten
import com.polemarxos.scanleaf.core.Img
import com.polemarxos.scanleaf.core.Ink
import com.polemarxos.scanleaf.core.Trim
import com.polemarxos.scanleaf.core.Warp
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.Page
import com.polemarxos.scanleaf.data.Store
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun Bitmap.toImg(): Img { val p = IntArray(width * height); getPixels(p, 0, width, 0, 0, width, height); return Img(width, height, p) }
fun Img.toBitmap(): Bitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)

/** Reading, cutting, filtering and saving pictures. */
object Pictures {
    const val PHOTO_SIDE = 4000
    const val PAGE_SIDE = 3000

    /** Reads any picture upright, with its long side at most [maxSide]. */
    fun decode(open: () -> InputStream, maxSide: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) throw IOException("not a picture")
        val turn = runCatching { open().use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val long = max(o.outWidth, o.outHeight)
        o.inJustDecodeBounds = false
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        o.inSampleSize = 1
        while (long / (o.inSampleSize * 2) >= maxSide) o.inSampleSize *= 2
        val raw = open().use { BitmapFactory.decodeStream(it, null, o) } ?: throw IOException("not a picture")
        val s = min(1f, maxSide / max(raw.width, raw.height).toFloat())
        if (s == 1f && turn == 0 && !raw.hasAlpha()) return raw
        val m = Matrix().apply { postScale(s, s); postRotate(turn.toFloat()) }
        val b = if (s == 1f && turn == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (!b.hasAlpha()) return b
        // See-through parts become white paper.
        val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        return flat
    }

    fun decode(f: File, maxSide: Int) = decode({ f.inputStream() }, maxSide)
    fun decode(r: ContentResolver, u: Uri, maxSide: Int) = decode({ r.openInputStream(u) ?: throw IOException("cannot open") }, maxSide)

    fun saveJpeg(b: Bitmap, f: File, quality: Int = 92) {
        f.parentFile?.mkdirs()
        val t = File(f.path + ".tmp")
        t.outputStream().use { if (!b.compress(Bitmap.CompressFormat.JPEG, quality, it)) throw IOException("cannot save") }
        if (!t.renameTo(f)) throw IOException("cannot save")
    }

    fun savePng(b: Bitmap, f: File) {
        val t = File(f.path + ".tmp")
        t.outputStream().use { if (!b.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("cannot save") }
        if (!t.renameTo(f)) throw IOException("cannot save")
    }

    /** Draws the finished page from its photo again and returns the page with its new size. */
    fun render(store: Store, doc: String, p: Page): Page {
        val src = decode(store.photo(doc, p.id), PHOTO_SIDE).toImg()
        Trim.clean(src, p.quad, p.bound)
        // The bound side turns with the page.
        val side = when (if (p.bound < 0) -1 else (p.bound + p.rotation / 90) % 4) { 1 -> Flatten.Bound.RIGHT; 3 -> Flatten.Bound.LEFT; else -> Flatten.Bound.NONE }
        val curve = if (p.flat) Flatten.find(src, p.quad, p.rotation, side) else null
        val page = Filters.apply(if (curve != null) Flatten.page(src, p.quad, PAGE_SIDE, p.rotation, curve) else Warp.page(src, p.quad, PAGE_SIDE).rotate(p.rotation), p.filter)
        val next = p.copy(w = page.w, h = page.h, rev = p.rev + 1)
        val b = page.toBitmap()
        val out = store.result(doc, next)
        if (p.filter == Filter.BW) savePng(b, out) else saveJpeg(b, out, 88)
        return next
    }

    /** Small versions with every filter, for the choice under the page. */
    fun previews(store: Store, doc: String, p: Page, side: Int = 260): List<Pair<Filter, Bitmap>> {
        val src = decode(store.photo(doc, p.id), 1200).toImg()
        Trim.clean(src, p.quad, p.bound)
        val base = Warp.page(src, p.quad, 900).rotate(p.rotation)
        return Filter.entries.map { f -> f to Filters.apply(Img(base.w, base.h, base.px.copyOf()), f).shrinkTo(side).toBitmap() }
    }

    /** Signatures on top of the page picture. */
    fun drawInk(c: Canvas, w: Int, h: Int, ink: List<Ink>) {
        for (k in ink) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = k.color; strokeWidth = k.pen * w
            }
            for (l in k.lines) c.drawPath(path(l.map { android.graphics.PointF(it.x * w, it.y * h) }), paint)
        }
    }

    fun path(l: List<android.graphics.PointF>): Path = Path().apply {
        if (l.isEmpty()) return@apply
        moveTo(l[0].x, l[0].y)
        if (l.size < 3) lineTo(l.last().x + 0.01f, l.last().y)
        else for (i in 1 until l.size) {
            if (i == l.size - 1) quadTo(l[i].x, l[i].y, l[i].x, l[i].y)
            else quadTo(l[i].x, l[i].y, (l[i].x + l[i + 1].x) / 2, (l[i].y + l[i + 1].y) / 2)
        }
    }

    /** The finished page with its signatures, as a picture. */
    fun finished(store: Store, doc: Doc, p: Page, maxSide: Int): Bitmap {
        val b = decode(store.result(doc.id, p), maxSide)
        if (p.signs.isEmpty()) return b
        val m = if (b.isMutable) b else b.copy(Bitmap.Config.ARGB_8888, true)
        drawInk(Canvas(m), m.width, m.height, p.signs.map { it.ink(m.width / m.height.toFloat()) })
        return m
    }

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(doc: Doc, p: Page, side: Int) = "${doc.id}/${p.id}/${p.rev}/${p.signs.hashCode()}/$side"
    fun cached(doc: Doc, p: Page, side: Int): Bitmap? = cache.get(key(doc, p, side))
    fun thumb(store: Store, doc: Doc, p: Page, side: Int): Bitmap? = cached(doc, p, side)
        ?: runCatching { finished(store, doc, p, side) }.getOrNull()?.also { cache.put(key(doc, p, side), it) }

    fun scaled(b: Bitmap, maxSide: Int): Bitmap {
        val s = maxSide / max(b.width, b.height).toFloat()
        return if (s >= 1f) b else Bitmap.createScaledBitmap(b, max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), true)
    }
}
