package com.musepipe.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenMapTest {
    private fun el(label: String, l: Int, t: Int, r: Int, b: Int, click: Boolean = false) =
        MapElement(label, "", l, t, r, b, click, false, false, "android.widget.Button")

    @Test fun centerEquation() {
        val e = el("🤍", 82, 981, 162, 1061, true)
        assertEquals(80, e.width); assertEquals(80, e.height)
        assertEquals(122, e.cx); assertEquals(1021, e.cy)
        assertEquals(169, e.relX(720)); assertEquals(638, e.relY(1600))
    }

    @Test fun exactBeatsContainsAndClickablePreferred() {
        val els = listOf(
            el("Bye 🫂 extra", 0, 0, 100, 50),
            el("Bye 🫂", 0, 100, 100, 150),
            el("Bye 🫂", 0, 200, 100, 250, true),
        )
        val picked = ScreenMap.pick(els, "Bye 🫂", 720, 1600)
        assertEquals(225, picked?.cy)
        assertEquals(3, ScreenMap.candidates(els, "Bye 🫂", 720, 1600).size)
    }

    @Test fun offscreenExcluded() {
        val els = listOf(el("Home", 0, -200, 100, -100, true), el("Home", 0, 1400, 100, 1500))
        assertEquals(1450, ScreenMap.pick(els, "Home", 720, 1600)?.cy)
        assertNull(ScreenMap.pick(els, "Nope", 720, 1600))
    }
}
