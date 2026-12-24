package com.polemarxos.scanleaf.core

import java.text.Normalizer
import java.util.Locale

object Texts {
    private val MARKS = Regex("\\p{Mn}+")

    /**
     * Whether something the reader found is kept. Its confidence says little: right words can get 0 to 20.
     * So words always stay; only specks that were taken for a sign or a single letter go.
     */
    fun isWord(t: String, confidence: Float): Boolean = t.isNotEmpty() && (confidence >= 25f || t.count { it.isLetterOrDigit() } >= 2)

    /** Same letters with or without accents and capitals: "Αθήνα" is found by "αθηνα". */
    fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD), "").replace('ς', 'σ')

    fun matches(query: String, vararg where: String): Boolean {
        val all = where.joinToString("\n") { fold(it) }
        return fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }.all { it in all }
    }

    /** A line around the first word found, for the results list. */
    fun snippet(text: String, query: String): String? {
        val q = fold(query).split(Regex("\\s+")).firstOrNull { it.isNotEmpty() } ?: return null
        return text.lineSequence().firstOrNull { q in fold(it) }?.trim()?.let { l ->
            if (l.length <= 90) l else {
                val i = fold(l).indexOf(q).coerceIn(0, l.length)
                val from = (i - 30).coerceAtLeast(0)
                (if (from > 0) "…" else "") + l.substring(from, minOf(l.length, from + 88)) + "…"
            }
        }
    }

    /** A name that every phone and computer accepts as a file name. */
    fun fileName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-").trim().trim('.').take(100).ifBlank { "ScanLeaf" }

    /** "1-3, 5, 8-" → page groups (from 1). Null when something is wrong. */
    fun ranges(text: String, count: Int): List<IntRange>? {
        val parts = text.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return parts.map { p ->
            val m = Regex("(\\d{1,5})?\\s*([-–])?\\s*(\\d{1,5})?").matchEntire(p) ?: return null
            val a = m.groupValues[1].toIntOrNull(); val dash = m.groupValues[2].isNotEmpty(); val b = m.groupValues[3].toIntOrNull()
            val r = when {
                !dash -> { val x = (m.groupValues[1] + m.groupValues[3]).toIntOrNull() ?: return null; x..x }
                a == null && b == null -> return null
                else -> (a ?: 1)..(b ?: count)
            }
            if (r.first < 1 || r.last > count || r.first > r.last) return null
            r
        }
    }
}
