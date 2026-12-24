package com.polemarxos.scanleaf.core

/** With Greek and English read together, Tesseract mixes letters that look the same ("H παρούσα" with a Latin H). */
object GreekFix {
    private const val LATIN = "ABEZHIKMNOPTYXoviptuk"
    private const val GREEK = "ΑΒΕΖΗΙΚΜΝΟΡΤΥΧονιρτυκ"

    private enum class Kind { GREEK, LATIN, EITHER, NONE }

    fun words(words: List<String>): List<String> {
        // Signs that only look like Greek letters: micro, ohm, increment.
        val base = words.map { it.replace('\u00B5', 'μ').replace('\u2126', 'Ω').replace('\u2206', 'Δ') }
        val kinds = base.map { w ->
            when {
                w.any { latin(it) && it !in LATIN } -> Kind.LATIN
                w.any { greek(it) } -> Kind.GREEK
                w.any { latin(it) } -> Kind.EITHER
                else -> Kind.NONE
            }
        }
        fun sure(i: Int) = kinds[i] == Kind.GREEK || kinds[i] == Kind.LATIN
        return base.mapIndexed { i, w ->
            when (kinds[i]) {
                Kind.GREEK -> swap(w)
                Kind.EITHER -> {
                    // Made only of lookalikes: it is Greek when the nearest clear words on both sides are.
                    val sides = listOfNotNull((i - 1 downTo 0).firstOrNull { sure(it) }, (i + 1 until base.size).firstOrNull { sure(it) })
                    if (sides.isNotEmpty() && sides.all { kinds[it] == Kind.GREEK }) swap(w) else w
                }
                else -> w
            }
        }
    }

    private fun greek(c: Char) = c in '\u0370'..'\u03FF' || c in '\u1F00'..'\u1FFF'
    private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
    private fun swap(w: String) = String(CharArray(w.length) { val k = LATIN.indexOf(w[it]); if (k >= 0) GREEK[k] else w[it] })
}
