package com.musepipe.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginSessionTest {
    @Test fun threadUrlParsed() {
        assertEquals("abc-123", LoginSession.threadId("https://muse.ai/thread/abc-123"))
        assertEquals("abc-123", LoginSession.threadId("https://muse.ai/thread/abc-123?x=1"))
        assertFalse(LoginSession.isThreadUrl("https://muse.ai/"))
        assertFalse(LoginSession.isThreadUrl("https://evil.example/thread/abc"))
    }

    @Test fun startUrlPrefersSavedChat() {
        assertEquals(
            "https://muse.ai/thread/abc-123",
            LoginSession.startUrl("https://muse.ai/thread/abc-123")
        )
        assertEquals("https://muse.ai/", LoginSession.startUrl(null))
        assertEquals("https://muse.ai/", LoginSession.startUrl("https://evil.example/thread/abc"))
    }

    @Test fun classifyStates() {
        assertEquals(SessionState.LoggedIn, LoginSession.classify(true, true, true))
        assertEquals(SessionState.LoginNeeded, LoginSession.classify(false, true, true))
        assertEquals(SessionState.Loading, LoginSession.classify(false, false, false))
        assertEquals(SessionState.Unknown, LoginSession.classify(false, false, true))
    }

    @Test fun viewportScripts() {
        assertTrue(LoginSession.viewportScript(false).contains("device-width"))
        assertTrue(LoginSession.viewportScript(true).contains("1280"))
    }
}
