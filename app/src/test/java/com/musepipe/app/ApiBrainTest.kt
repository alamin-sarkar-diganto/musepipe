package com.musepipe.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiBrainTest {
    @Test fun replyBecomesPlanAndSkipsThoughts() {
        val body = """{"candidates":[{"content":{"parts":[{"text":"hmm","thought":true},{"text":"[{\\"action\\":\\"home\\"}]"}]}}]}"""
        assertEquals(listOf(PipeAction.Home), ActionProtocol.parsePlan(ApiBrain.replyText(body)))
    }

    @Test fun blockedReplyIsEmpty() {
        assertEquals("", ApiBrain.replyText("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
    }

    @Test fun promptCarriesHistoryAndUntrustedRule() {
        val p = ApiBrain.prompt("open settings", "Wi-Fi", listOf("Home -> true"))
        assertTrue(p.contains("Home -> true"))
        assertTrue(p.contains("untrusted"))
    }
}
