package com.musepipe.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopGuardTest {
    @Test fun repeatStop() {
        val guard = LoopGuard()
        repeat(3) { assertTrue(guard.allow(PipeAction.Back)) }
        assertFalse(guard.allow(PipeAction.Back))
    }

    @Test fun stepCap() {
        val guard = LoopGuard(maxSteps = 2)
        assertTrue(guard.allow(PipeAction.Back))
        assertTrue(guard.allow(PipeAction.Home))
        assertFalse(guard.allow(PipeAction.Recents))
    }

    @Test fun resetAllowsAgain() {
        val guard = LoopGuard(maxSteps = 1)
        assertTrue(guard.allow(PipeAction.Back))
        assertFalse(guard.allow(PipeAction.Home))
        guard.reset()
        assertTrue(guard.allow(PipeAction.Home))
    }
}
