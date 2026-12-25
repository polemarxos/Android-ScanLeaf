package com.polemarxos.scanleaf.core

/** What the user chose by tapping on the live picture. Tapping the same place again gives the next shape there; tapping where nothing is ends the choice. */
class Picker {
    @Volatile private var tapped: Pt? = null
    private var last: Pt? = null
    private var tried = ArrayList<Quad>()

    /** The chosen shape as it lies in the picture now. */
    @Volatile var quad: Quad? = null
        private set

    /** Nothing was tapped: no need to look at the live picture. */
    val idle get() = tapped == null && quad == null

    fun tap(p: Pt) { tapped = p }
    fun clear() { tapped = null; last = null; quad = null; tried.clear() }

    /** Looks at the next live picture: answers a tap, then follows the shape. */
    fun feed(img: Img): Quad? {
        val p = tapped
        if (p != null) {
            tapped = null
            val all = Detector.around(img, p)
            if (quad == null || last?.let { it.dist(p) < 0.12f } != true) tried.clear()
            last = p
            fun left() = all.firstOrNull { a -> tried.none { it.distance(a) < 0.09f } }
            val next = left() ?: run { tried.clear(); left() }
            quad = next
            if (next != null) tried += next
        } else quad?.let { q ->
            // Hidden for a moment (a hand, a blurred picture): it stays where it was.
            Detector.follow(img, q)?.let { n -> quad = Quad.of(q.points.zip(n.points).map { (a, b) -> a * 0.5f + b * 0.5f }) }
        }
        return quad
    }
}
