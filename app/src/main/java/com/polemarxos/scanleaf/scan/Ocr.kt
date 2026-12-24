package com.polemarxos.scanleaf.scan

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel
import com.polemarxos.scanleaf.core.GreekFix
import com.polemarxos.scanleaf.core.Texts
import com.polemarxos.scanleaf.core.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** A language file of the text reader, with its size and checksum. */
data class Lang(val code: String, val size: Long, val sha256: String) {
    fun name(shown: Locale): String {
        if (code == "grc") return if (shown.language == "el") "Αρχαία ελληνικά" else "Ancient Greek"
        if (code == "chi_sim") return Locale.SIMPLIFIED_CHINESE.getDisplayName(shown).replaceFirstChar { it.uppercase(shown) }
        val two = mapOf("ell" to "el", "eng" to "en", "ara" to "ar", "bul" to "bg", "ces" to "cs", "dan" to "da", "deu" to "de", "fin" to "fi", "fra" to "fr", "heb" to "he",
            "hrv" to "hr", "hun" to "hu", "ita" to "it", "jpn" to "ja", "kor" to "ko", "mkd" to "mk", "nld" to "nl", "nor" to "no", "pol" to "pl", "por" to "pt", "ron" to "ro",
            "rus" to "ru", "spa" to "es", "sqi" to "sq", "srp" to "sr", "swe" to "sv", "tur" to "tr", "ukr" to "uk")
        return Locale.forLanguageTag(two[code] ?: code).getDisplayLanguage(shown).replaceFirstChar { it.uppercase(shown) }
    }
}

object Langs {
    private const val BASE = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/"
    val all = listOf(
        Lang("ell", 1419514, "4fba8a0b461038d51f1c20d043d4f2ac38c4e778f1b90830847f7bd8fa3ba726"),
        Lang("eng", 4113088, "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"),
        Lang("ara", 1432056, "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729"),
        Lang("bul", 1675212, "aebc9b0fcc8cfaf8a9f38a02bb7b85052bd850744696a2c11cf0081820e5b21e"),
        Lang("ces", 3795684, "934bcaf97ef3348413263331131c9fa7f55f30db333c711929c124fb635f7e1b"),
        Lang("chi_sim", 2469156, "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730"),
        Lang("dan", 2580059, "acb1fd074487a31d1294fcdfd7d7c673467ffd8aeacb2ccd61ebcbf04eb4e2fa"),
        Lang("deu", 1525436, "19d219bbb6672c869d20a9636c6816a81eb9a71796cb93ebe0cb1530e2cdb22d"),
        Lang("fin", 7865732, "61a04cd62b507c3d9ae0e1cda399e6715ebf49dea9df47897c8acdcd3bd3e13c"),
        Lang("fra", 1130365, "ced037562e8c80c13122dece28dd477d399af80911a28791a66a63ac1e3445ca"),
        Lang("grc", 2246328, "57b735557eeb67503803cf9f99786dd0b62417931352601952a0b1a23b6c4759"),
        Lang("heb", 961404, "11f9e43ab227f786352a50f75c94c2e9906f1baba86d93276da19da7ce0904db"),
        Lang("hrv", 4103348, "9e515d9832ce259dbab550b1cc6b998f8b929faf2edacaaca981b05adb130571"),
        Lang("hun", 5296273, "35067e7cfe102dcdc953f9a758fdfaa6296b17a1ee6d874ee780fa306430b9fb"),
        Lang("ita", 2701314, "b8f89e1e785118dac4d51ae042c029a64edb5c3ee42ef73027a6d412748d8827"),
        Lang("jpn", 2471260, "1f5de9236d2e85f5fdf4b3c500f2d4926f8d9449f28f5394472d9e8d83b91b4d"),
        Lang("kor", 1677415, "6b85e11d9bbf07863b97b3523b1b112844c43e713df8b66418a081fd1060b3b2"),
        Lang("mkd", 1600188, "58622bf154830fa62103359938564aeb8112b929759e22a48224f3ecfaac34c6"),
        Lang("nld", 6050296, "ced0e5e046a84c908a6aa7accbef9a232c4a5d9a8276691b81c6ee64d02963f6"),
        Lang("nor", 3610079, "0451eb4f8049ae78196806bf878a389a2f40f1386fe038568cf4441226ba6ef2"),
        Lang("pol", 4765518, "c4476cdbc0e33d898d32345122b7be1cbf85ace15f920f06c7714756e1ef79b2"),
        Lang("por", 1982756, "c4932b937207a9514b7514d518b931a99938c02a28a5a5a553f8599ed58b7deb"),
        Lang("ron", 2376323, "9adfde6b51ba4b97efd10ea37c3070fd3fc2bad7815e81f5c3c198cd96216cc9"),
        Lang("rus", 3861738, "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225"),
        Lang("spa", 2294433, "6f2e04d02774a18f01bed44b1111f2cd7f3ba7ac9dc4373cd3f898a40ea6b464"),
        Lang("sqi", 1874705, "1d89621d9afe8ddf35b403ecf8951edea52c3a960d241f287b1a7b2c5ba8daac"),
        Lang("srp", 2149931, "aa41ae3d9cc705e60d398ab38a5c3cc8b772c0d420c7d4f0859beb13d0e321b6"),
        Lang("swe", 4167034, "f7304988d41f833efebcc2d529df54b1903ecebbc3da1faabd19a0fddd4fe586"),
        Lang("tur", 4550554, "7393381111e1152420fc4092cb44eef4237580d21b92bf30d7d221aad192c6b7"),
        Lang("ukr", 3825102, "d59e53e2bded32f4445f124b4b00240fcac7e8044c003ab822ccb94f0b3db59b"),
    )
    private lateinit var root: File
    private val state = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> get() = state

    fun init(c: Context) { root = File(c.filesDir, "ocr"); refresh() }
    fun setForTest(codes: Set<String>) { state.value = codes }

    val dataDir get() = root
    private fun file(code: String) = File(root, "tessdata/$code.traineddata")
    private fun refresh() { state.value = all.filter { file(it.code).exists() }.map { it.code }.toSet() }

    /** Greek first: it also knows many Latin letters, and the first language counts most. */
    fun active(): String = state.value.sortedBy { listOf("ell", "eng").indexOf(it).let { i -> if (i < 0) 9 else i } }.joinToString("+")

    suspend fun download(l: Lang, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val out = file(l.code); out.parentFile!!.mkdirs()
        val tmp = File(out.path + ".part")
        val conn = URL("$BASE${l.code}.traineddata").openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val sum = MessageDigest.getInstance("SHA-256")
            var done = 0L; var shown = 0L
            conn.inputStream.use { i ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); sum.update(buf, 0, n); done += n
                        if (done - shown > l.size / 60) { shown = done; withContext(Dispatchers.Main) { progress((done / l.size.toFloat()).coerceAtMost(1f)) } }
                    }
                }
            }
            if (sum.digest().joinToString("") { "%02x".format(it) } != l.sha256) throw IOException("damaged file")
            if (!tmp.renameTo(out)) throw IOException("cannot save")
        } finally { conn.disconnect(); tmp.delete() }
        refresh()
    }

    fun delete(code: String) { file(code).delete(); refresh() }
}

object Ocr {
    data class Result(val text: String, val words: List<Word>)

    /** Reads the text of a finished page. One at a time: the engine uses several cores and a lot of memory. */
    @Synchronized fun read(page: Bitmap, dataDir: File = Langs.dataDir, langs: String = Langs.active()): Result {
        // Half of a two-page photo has small letters; the reader needs them about 25 points tall.
        val grow = (1900f / maxOf(page.width, page.height)).coerceIn(1f, 2f)
        val b = if (grow > 1.15f) Bitmap.createScaledBitmap(page, (page.width * grow).toInt(), (page.height * grow).toInt(), true) else page
        if (langs.isEmpty()) throw IOException("no language")
        val api = TessBaseAPI()
        try {
            if (!api.init(dataDir.absolutePath, langs)) throw IOException("cannot start")
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setVariable("user_defined_dpi", "250")
            val argb = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
            api.setImage(argb)
            api.utF8Text ?: return Result("", emptyList())
            val it = api.resultIterator ?: return Result("", emptyList())
            val raw = ArrayList<String>(); val boxes = ArrayList<android.graphics.Rect>(); val breaks = ArrayList<Int>()
            val word = PageIteratorLevel.RIL_WORD
            it.begin()
            do {
                val t = it.getUTF8Text(word)?.trim().orEmpty()
                if (!Texts.isWord(t, it.confidence(word))) continue
                breaks += if (it.isAtBeginningOf(PageIteratorLevel.RIL_PARA)) 2 else if (it.isAtBeginningOf(PageIteratorLevel.RIL_TEXTLINE)) 1 else 0
                raw += t; boxes += it.getBoundingRect(word)
            } while (it.next(word))
            it.delete()
            val fixed = if ("ell" in langs) GreekFix.words(raw) else raw
            val text = StringBuilder()
            fixed.forEachIndexed { i, w ->
                if (i > 0) text.append(when (breaks[i]) { 2 -> "\n\n"; 1 -> "\n"; else -> " " })
                text.append(w)
            }
            val w = b.width.toFloat(); val h = b.height.toFloat()
            return Result(text.toString(), fixed.mapIndexed { i, s -> val r = boxes[i]; Word(s, r.left / w, r.top / h, r.right / w, r.bottom / h) })
        } finally { api.recycle() }
    }
}
