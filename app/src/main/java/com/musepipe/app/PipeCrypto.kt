package com.musepipe.app

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * CLI connector crypto (v0.4.0). The phone is the host; the MQTT
 * broker is untrusted transport and only ever sees AES-256-GCM ciphertext
 * under an unguessable room topic. Room id + key are generated on the phone
 * and travel only inside the pairing code shown in the app, which the user
 * never puts in chat or logs. Pure JVM (own base64url) so it unit-tests
 * off-device and works below API 26.
 */
object PipeCrypto {
    private val random = SecureRandom()
    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun newRoom(): String = hex(16) // 128-bit topic secret
    fun newKey(): ByteArray = ByteArray(32).also { random.nextBytes(it) } // AES-256

    fun hex(bytes: Int): String {
        val b = ByteArray(bytes).also { random.nextBytes(it) }
        return b.joinToString("") { "%02x".format(it) }
    }

    /** Seal UTF-8 text -> base64url(iv || ciphertext||tag). Fresh IV per message. */
    fun seal(key: ByteArray, plain: String): String {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return b64url(iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** Open a sealed payload. Null on wrong key / tampering / garbage — never throws. */
    fun open(key: ByteArray, sealed: String): String? = runCatching {
        val raw = unb64url(sealed) ?: return null
        if (raw.size <= 12 + 16) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, raw.copyOfRange(0, 12)),
        )
        String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
    }.getOrNull()

    fun b64url(data: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            out.append(B64[b0 shr 2])
            out.append(B64[((b0 and 3) shl 4) or (b1 shr 4)])
            if (i + 1 < data.size) out.append(B64[((b1 and 15) shl 2) or (b2 shr 6)])
            if (i + 2 < data.size) out.append(B64[b2 and 63])
            i += 3
        }
        return out.toString()
    }

    fun unb64url(text: String): ByteArray? {
        val clean = text.trim().trimEnd('=')
        if (clean.isEmpty() || clean.any { it !in B64 }) return null
        val out = mutableListOf<Byte>()
        var acc = 0
        var bits = 0
        for (c in clean) {
            acc = (acc shl 6) or B64.indexOf(c)
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add((acc shr bits).toByte())
            }
        }
        return out.toByteArray()
    }
}
