package com.musepipe.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReplyTest {
    @Test fun noneIsEmpty() = assertEquals("", ScreenReply.apply("none", "a\nb", null))
    @Test fun shortTruncates() =
        assertEquals("a\nb", ScreenReply.apply("short", "a\nb\nc", null, shortLines = 2))
    @Test fun fullUnchanged() = assertEquals("a\nb", ScreenReply.apply("full", "a\nb", "x"))
    @Test fun diffShowsOnlyChange() {
        val d = ScreenReply.diff("Chats\nNabia", "Chats\nKamla")
        assertTrue(d.contains("+ Kamla")); assertTrue(d.contains("- Nabia"))
        assertTrue(!d.contains("Chats"))
    }
    @Test fun diffNoChange() = assertEquals("(no change)", ScreenReply.diff("a", "a"))
}
