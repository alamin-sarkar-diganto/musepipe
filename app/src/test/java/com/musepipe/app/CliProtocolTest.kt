package com.musepipe.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CliProtocolTest {
    @Test fun sealOpenRoundTrip() {
        val key = PipeCrypto.newKey()
        val sealed = PipeCrypto.seal(key, """{"cmd":"ping"}""")
        assertEquals("""{"cmd":"ping"}""", PipeCrypto.open(key, sealed))
        assertFalse(sealed.contains("ping"))
    }

    @Test fun wrongKeyFails() {
        val sealed = PipeCrypto.seal(PipeCrypto.newKey(), "secret command")
        assertNull(PipeCrypto.open(PipeCrypto.newKey(), sealed))
    }

    @Test fun pairingPartsRoundTrip() {
        val room = PipeCrypto.newRoom()
        val key = PipeCrypto.newKey()
        assertEquals(32, room.length)
        assertTrue(PipeCrypto.unb64url(PipeCrypto.b64url(key))!!.contentEquals(key))
    }

    @Test fun riskyAndSensitiveRefused() {
        assertTrue(SafetyGuard.needsConfirm(PipeAction.Tap("Pay now")))
        assertTrue(SafetyGuard.isBlockedPackage("com.bKash.customerapp"))
        assertTrue(SafetyGuard.isBlockedPackage("com.example.nagad"))
        assertFalse(SafetyGuard.needsConfirm(PipeAction.Tap("Settings")))
    }
}
