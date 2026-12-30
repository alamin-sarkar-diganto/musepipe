package com.musepipe.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardTest {
    @Test fun blockedPackages() {
        assertTrue(SafetyGuard.isBlockedPackage("com.bkash.customerapp"))
        assertTrue(SafetyGuard.isBlockedPackage("com.example.mobilebanking"))
        assertFalse(SafetyGuard.isBlockedPackage("com.android.settings"))
    }

    @Test fun riskyTapsNeedConfirm() {
        assertTrue(SafetyGuard.needsConfirm(PipeAction.Tap("Pay now")))
        assertTrue(SafetyGuard.needsConfirm(PipeAction.Tap("Delete account")))
        assertFalse(SafetyGuard.needsConfirm(PipeAction.Tap("Display")))
        assertFalse(SafetyGuard.needsConfirm(PipeAction.Back))
    }

    @Test fun openingBlockedAppNeedsConfirm() {
        assertTrue(SafetyGuard.needsConfirm(PipeAction.Open("com.example.wallet")))
        assertFalse(SafetyGuard.needsConfirm(PipeAction.Open("com.android.settings")))
    }
}
