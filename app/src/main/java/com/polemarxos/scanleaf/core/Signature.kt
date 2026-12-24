package com.polemarxos.scanleaf.core

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A drawn signature: lines inside a box of 1 × 1, [aspect] = width / height of the box. */
data class Signature(val id: String, val lines: List<List<Pt>>, val aspect: Float)

/** A signature on a page. Centre and width in fractions of the page, [angle] in degrees. */
data class Placed(val sign: Signature, val x: Float, val y: Float, val width: Float, val angle: Float, val color: Int) {
    /** [pageAspect] = page width / height. */
    fun ink(pageAspect: Float): Ink {
        val h = width / sign.aspect
        val c = cos(Math.toRadians(angle.toDouble())).toFloat(); val s = sin(Math.toRadians(angle.toDouble())).toFloat()
        return Ink(sign.lines.map { l ->
            l.map { p ->
                val dx = (p.x - 0.5f) * width; val dy = (p.y - 0.5f) * h
                Pt(x + dx * c - dy * s, y + (dx * s + dy * c) * pageAspect)
            }
        }, width * PEN / max(1f, sign.aspect * 0.5f), color)
    }

    companion object {
        const val PEN = 0.016f
        const val BLUE = 0xFF1B3FA8.toInt()
        const val BLACK = 0xFF111111.toInt()

        /** Cuts the empty space around what was drawn. Null when nothing was drawn. */
        fun fromDrawing(id: String, lines: List<List<Pt>>): Signature? {
            val all = lines.flatten()
            if (all.isEmpty()) return null
            val x0 = all.minOf { it.x }; val x1 = all.maxOf { it.x }; val y0 = all.minOf { it.y }; val y1 = all.maxOf { it.y }
            if (max(x1 - x0, y1 - y0) < 8f) return null
            val w = max(x1 - x0, (y1 - y0) * 0.2f); val h = max(y1 - y0, (x1 - x0) * 0.12f)
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            return Signature(id, lines.filter { it.isNotEmpty() }.map { l -> l.map { Pt((it.x - cx) / w + 0.5f, (it.y - cy) / h + 0.5f) } }, w / h)
        }
    }
}
