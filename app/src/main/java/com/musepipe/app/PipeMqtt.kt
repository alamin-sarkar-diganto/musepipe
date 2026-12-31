package com.musepipe.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal MQTT 3.1.1 client over TLS (v0.4.0 CLI connector transport).
 * No new dependency: CONNECT / SUBSCRIBE / PUBLISH QoS0 / PINGREQ only,
 * which is all the encrypted CLI relay needs. The broker is untrusted
 * transport — payloads are AES-GCM sealed before they reach this class.
 * All calls block; run on a background thread. [onMessage] fires on the
 * reader thread.
 */
class PipeMqtt(
    private val host: String,
    private val port: Int,
    private val clientId: String,
    private val onMessage: (topic: String, payload: String) -> Unit,
    private val onClosed: (reason: String) -> Unit,
) {
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var alive = false
    private val writeLock = Any()

    val connected: Boolean get() = alive

    /** Connect + subscribe. Throws on failure; reader thread starts on success. */
    fun connect(subscribeTopic: String, willTopic: String? = null, willPayload: String? = null) {
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket()
        s.connect(InetSocketAddress(host, port), 12_000)
        s.soTimeout = 45_000 // > keepalive 30s; a silent broker is a dead broker
        s.tcpNoDelay = true
        socket = s
        val input = BufferedInputStream(s.getInputStream())
        val output = BufferedOutputStream(s.getOutputStream())
        out = output

        // CONNECT: clean session, keepalive 30s, optional retained last-will.
        val flags = 0x02 or (if (willTopic != null) 0x04 or 0x20 else 0) // clean + will + will-retain
        val variable = utf("MQTT") + byteArrayOf(4, flags.toByte(), 0, 30)
        var payload = utf(clientId)
        if (willTopic != null && willPayload != null) payload += utf(willTopic) + utf(willPayload)
        writePacket(output, 0x10, variable + payload)

        val connack = readPacket(input) ?: throw IllegalStateException("broker closed")
        if (connack.first != 0x20 || connack.second.size < 2 || connack.second[1].toInt() != 0)
            throw IllegalStateException("broker refused connection")

        // SUBSCRIBE QoS0, packet id 1.
        writePacket(output, 0x82, byteArrayOf(0, 1) + utf(subscribeTopic) + byteArrayOf(0))
        val suback = readPacket(input) ?: throw IllegalStateException("broker closed")
        if (suback.first != 0x90) throw IllegalStateException("subscribe refused")

        alive = true
        Thread({ readLoop(input) }, "musepipe-mqtt-read").apply { isDaemon = true }.start()
        Thread({ pingLoop() }, "musepipe-mqtt-ping").apply { isDaemon = true }.start()
    }

    fun publish(topic: String, payload: String, retain: Boolean = false): Boolean {
        if (!alive) return false
        return runCatching {
            synchronized(writeLock) {
                val o = out ?: return false
                writePacket(o, if (retain) 0x31 else 0x30, utf(topic) + payload.toByteArray(Charsets.UTF_8))
            }
            true
        }.getOrDefault(false)
    }

    fun close() {
        val wasAlive = alive
        alive = false
        runCatching { synchronized(writeLock) { out?.let { writePacket(it, 0xE0, ByteArray(0)) } } }
        runCatching { socket?.close() }
        socket = null; out = null
        if (wasAlive) onClosed("closed")
    }

    private fun pingLoop() {
        while (alive) {
            Thread.sleep(25_000)
            if (!alive) return
            val ok = runCatching {
                synchronized(writeLock) { out?.let { writePacket(it, 0xC0, ByteArray(0)) } }
                true
            }.getOrDefault(false)
            if (!ok) { fail("ping failed"); return }
        }
    }

    private fun readLoop(input: InputStream) {
        try {
            while (alive) {
                val packet = readPacket(input) ?: break
                if (packet.first and 0xF0 == 0x30) { // PUBLISH QoS0
                    val body = packet.second
                    if (body.size < 2) continue
                    val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
                    if (body.size < 2 + topicLen) continue
                    val topic = String(body, 2, topicLen, Charsets.UTF_8)
                    val payload = String(body, 2 + topicLen, body.size - 2 - topicLen, Charsets.UTF_8)
                    runCatching { onMessage(topic, payload) }
                }
                // PINGRESP (0xD0) and anything else: liveness only.
            }
            fail("broker closed connection")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
            fail(e.message ?: "connection lost")
        }
    }

    private fun fail(reason: String) {
        if (!alive) return
        alive = false
        runCatching { socket?.close() }
        socket = null; out = null
        onClosed(reason)
    }

    private fun utf(text: String): ByteArray {
        val b = text.toByteArray(Charsets.UTF_8)
        return byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
    }

    private fun writePacket(output: OutputStream, header: Int, body: ByteArray) {
        output.write(header)
        var len = body.size
        do {
            var digit = len % 128
            len /= 128
            if (len > 0) digit = digit or 0x80
            output.write(digit)
        } while (len > 0)
        output.write(body)
        output.flush()
    }

    /** One MQTT packet: (header byte, body). Null on clean EOF. */
    private fun readPacket(input: InputStream): Pair<Int, ByteArray>? {
        val header = input.read()
        if (header < 0) return null
        var multiplier = 1
        var length = 0
        while (true) {
            val digit = input.read()
            if (digit < 0) return null
            length += (digit and 0x7F) * multiplier
            if (digit and 0x80 == 0) break
            multiplier *= 128
            if (multiplier > 128 * 128 * 128) throw IllegalStateException("bad packet length")
        }
        if (length > 1_000_000) throw IllegalStateException("packet too large")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) return null
            read += n
        }
        return header to body
    }
}
