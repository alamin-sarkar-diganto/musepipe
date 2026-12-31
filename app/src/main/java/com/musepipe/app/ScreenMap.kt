package com.musepipe.app

/**
 * Full screen mapping (v0.5.5): every visible element with exact pixel
 * bounds from the accessibility tree. Tap point comes from the equation
 * cx=(left+right)/2, cy=(top+bottom)/2 — never a guessed coordinate.
 */
data class MapElement(
    val label: String,
    val desc: String,
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val className: String,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val cx: Int get() = (left + right) / 2
    val cy: Int get() = (top + bottom) / 2
    fun relX(screenW: Int): Int = if (screenW > 0) cx * 1000 / screenW else 0
    fun relY(screenH: Int): Int = if (screenH > 0) cy * 1000 / screenH else 0
    fun visibleOn(screenW: Int, screenH: Int): Boolean =
        width > 0 && height > 0 && right > 0 && bottom > 0 && left < screenW && top < screenH
}

object ScreenMap {
    /** Exact-match first, then contains; visible clickable preferred. */
    fun candidates(elements: List<MapElement>, label: String, screenW: Int, screenH: Int): List<MapElement> {
        val q = label.trim()
        if (q.isEmpty()) return emptyList()
        val visible = elements.filter { it.visibleOn(screenW, screenH) }
        fun score(e: MapElement): Int {
            val exact = e.label.equals(q, true) || e.desc.equals(q, true)
            val contains = e.label.contains(q, true) || e.desc.contains(q, true)
            if (!exact && !contains) return -1
            var s = if (exact) 100 else 50
            if (e.clickable) s += 10
            if (e.longClickable) s += 5
            return s
        }
        return visible.map { it to score(it) }.filter { it.second >= 0 }
            .sortedByDescending { it.second }.map { it.first }
    }

    fun pick(elements: List<MapElement>, label: String, screenW: Int, screenH: Int): MapElement? =
        candidates(elements, label, screenW, screenH).firstOrNull()
}
