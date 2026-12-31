package com.musepipe.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.app.KeyguardManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * CLI connector host (v0.5.0). The phone is the host of record: pairing
 * room+key live only on this phone and in the user's CLI config. The public
 * EMQX broker is untrusted transport and only sees AES-256-GCM ciphertext.
 * No Muse login WebView is needed on this path. Commands run through the
 * existing accessibility engine; sensitive apps stay blocked and risky
 * actions are refused (they need in-app confirmation, never auto-run).
 */
object CliHost {
    enum class Status { OFF, CONNECTING, ONLINE, ERROR }

    private val _status = MutableStateFlow(Status.OFF)
    val status: StateFlow<Status> = _status
    private val _lastEvent = MutableStateFlow("")
    val lastEvent: StateFlow<String> = _lastEvent

    private var appContext: Context? = null
    private var client: PipeMqtt? = null
    @Volatile private var generation = 0
    @Volatile private var lastScreen: String? = null

    private fun prefs(c: Context) = c.getSharedPreferences("musepipe", Context.MODE_PRIVATE)

    fun init(context: Context) {
        appContext = context.applicationContext
        if (enabled(context)) start()
    }

    fun enabled(c: Context): Boolean = prefs(c).getBoolean("cli_enabled", false)
    fun paused(c: Context): Boolean = prefs(c).getBoolean("cli_paused", false)

    /** Pairing code shown in-app only: mp1.<room>.<key>. Never logged. */
    fun pairingCode(c: Context): String {
        ensurePairing(c)
        val p = prefs(c)
        return "mp1.${p.getString("cli_room", "")}.${p.getString("cli_key", "")}"
    }

    private fun ensurePairing(c: Context) {
        val p = prefs(c)
        if (p.getString("cli_room", "").isNullOrEmpty() || p.getString("cli_key", "").isNullOrEmpty()) {
            p.edit()
                .putString("cli_room", PipeCrypto.newRoom())
                .putString("cli_key", PipeCrypto.b64url(PipeCrypto.newKey()))
                .apply()
        }
    }

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("cli_enabled", on).apply()
        if (on) { ensurePairing(c); start(); PipeKeepAlive.ensure() } else stop()
    }

    fun setPaused(c: Context, pause: Boolean) {
        prefs(c).edit().putBoolean("cli_paused", pause).apply()
        _lastEvent.value = if (pause) "CLI control paused (kill switch)" else "CLI control resumed"
    }

    /** Revoke: new room+key, old pairing code dies immediately. */
    fun regenerate(c: Context) {
        val p = prefs(c)
        p.edit()
            .putString("cli_room", PipeCrypto.newRoom())
            .putString("cli_key", PipeCrypto.b64url(PipeCrypto.newKey()))
            .apply()
        _lastEvent.value = "Pairing regenerated; old code revoked"
        if (enabled(c)) start()
    }

    fun start() {
        val c = appContext ?: return
        if (!enabled(c)) return
        ensurePairing(c)
        val gen = ++generation
        runCatching { client?.close() }
        _status.value = Status.CONNECTING
        Thread({ connectLoop(c, gen) }, "musepipe-cli-host").apply { isDaemon = true }.start()
    }

    fun stop() {
        generation++
        runCatching { client?.close() }
        client = null
        _status.value = Status.OFF
    }

    private fun connectLoop(c: Context, gen: Int) {
        var backoffMs = 2_000L
        while (gen == generation && enabled(c)) {
            val room = prefs(c).getString("cli_room", "") ?: return
            val key = PipeCrypto.unb64url(prefs(c).getString("cli_key", "") ?: "") ?: return
            val mqtt = PipeMqtt(BROKER_HOST, BROKER_PORT, "musepipe-phone-${PipeCrypto.hex(4)}",
                onMessage = { _, payload -> handle(c, room, key, payload) },
                onClosed = { if (gen == generation && enabled(c)) _status.value = Status.ERROR })
            client = mqtt
            try {
                mqtt.connect("musepipe/v1/$room/cmd")
                if (gen != generation) { mqtt.close(); return }
                _status.value = Status.ONLINE
                backoffMs = 2_000L
                _lastEvent.value = "CLI host online"
                while (gen == generation && enabled(c) && mqtt.connected) Thread.sleep(2_000)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                if (gen == generation && enabled(c)) _status.value = Status.ERROR
            }
            runCatching { mqtt.close() }
            if (gen == generation && enabled(c)) {
                Thread.sleep(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(60_000L)
            }
        }
    }

    private fun handle(c: Context, room: String, key: ByteArray, payload: String) {
        val plain = PipeCrypto.open(key, payload) ?: return // wrong key: silent drop
        val req = runCatching { JSONObject(plain) }.getOrNull() ?: return
        val id = req.optString("id")
        val res = JSONObject().put("id", id)
        try {
            when (req.optString("cmd")) {
                "ping", "status" -> {
                    val svc = PipeAccessibilityService.instance
                    res.put("ok", true).put("result", "pong")
                        .put("screenOn", screenOn(c)).put("locked", locked(c)).put("secureLock", secureLock(c))
                        .put("accessibility", svc != null)
                        .put("paused", paused(c))
                        .put("package", svc?.currentPackage() ?: "")
                        .put("version", runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "unknown")
                }
                "wake" -> {
                    val stage = wake(c)
                    res.put("ok", screenOn(c)).put("result", stage)
                        .put("screenOn", screenOn(c)).put("locked", locked(c)).put("secureLock", secureLock(c))
                }
                "sleep" -> {
                    val svc = PipeAccessibilityService.instance
                    val ok = svc != null && android.os.Build.VERSION.SDK_INT >= 28 &&
                        svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                    res.put("ok", ok).put("result", if (ok) "locked" else "sleep failed: accessibility/API28+ needed")
                }
                "apps" -> {
                    val svc = PipeAccessibilityService.instance
                    if (svc == null) res.put("ok", false).put("result", "Accessibility is off on the phone")
                    else {
                        val arr = JSONArray()
                        svc.launchableApps().forEach { arr.put(JSONObject().put("label", it.first).put("package", it.second)) }
                        res.put("ok", true).put("result", "apps ${arr.length()}").put("apps", arr)
                    }
                }
                "map" -> {
                    val svc = requireService(c, res) ?: return publish(room, key, res)
                    val (w, h) = svc.screenSize()
                    val arr = JSONArray()
                    svc.screenMap().forEach { e ->
                        arr.put(JSONObject()
                            .put("label", e.label).put("desc", e.desc)
                            .put("left", e.left).put("top", e.top).put("right", e.right).put("bottom", e.bottom)
                            .put("width", e.width).put("height", e.height)
                            .put("cx", e.cx).put("cy", e.cy)
                            .put("relX", e.relX(w)).put("relY", e.relY(h))
                            .put("clickable", e.clickable).put("longClickable", e.longClickable)
                            .put("editable", e.editable).put("class", e.className))
                    }
                    res.put("ok", true).put("result", "map ${arr.length()} elements")
                        .put("package", svc.currentPackage())
                        .put("screenWidth", w).put("screenHeight", h)
                        .put("elements", arr)
                }
                "read" -> {
                    val svc = requireService(c, res) ?: return publish(room, key, res)
                    res.put("ok", true).put("result", "screen")
                        .put("package", svc.currentPackage())
                        .put("screen", screenReply(req, svc))
                }
                "action" -> {
                    val svc = requireService(c, res) ?: return publish(room, key, res)
                    val action = ActionProtocol.parse(req.optJSONObject("action")?.toString() ?: "")
                    if (action == null) res.put("ok", false).put("result", "bad action")
                    else if (SafetyGuard.needsConfirm(action))
                        res.put("ok", false).put("result", "Refused: risky action needs in-app confirmation")
                    else {
                        val actStart = System.currentTimeMillis()
                        val out = svc.execute(action)
                        res.put("ok", !isFailed(out)).put("result", out)
                            .put("exec_ms", System.currentTimeMillis() - actStart)
                        if (action is PipeAction.Wait) Thread.sleep(action.ms)
                        res.put("package", svc.currentPackage())
                            .put("screen", screenReply(req, svc))
                    }
                }
                "plan" -> {
                    // One roundtrip for the whole batch. Smart pacing: before a
                    // text-target step, tight-poll (80ms) for the element and
                    // proceed the moment it appears — no fixed sleeps.
                    val svc = requireService(c, res) ?: return publish(room, key, res)
                    val actions = ActionProtocol.parsePlan(req.optJSONArray("actions")?.toString() ?: "")
                    val results = JSONArray(); val steps = JSONArray()
                    var ok = actions.isNotEmpty()
                    val planStart = System.currentTimeMillis()
                    for ((i, action) in actions.withIndex()) {
                        val stepStart = System.currentTimeMillis()
                        if (SafetyGuard.needsConfirm(action)) {
                            val msg = "Refused: risky action needs in-app confirmation"
                            results.put(msg)
                            steps.put(JSONObject().put("i", i).put("ok", false).put("result", msg)
                                .put("ms", System.currentTimeMillis() - stepStart))
                            ok = false; break
                        }
                        val target = when (action) {
                            is PipeAction.Tap -> action.text
                            is PipeAction.TapExact -> action.text
                            is PipeAction.TapDesc -> action.text
                            is PipeAction.LongPress -> action.text
                            is PipeAction.React -> action.text
                            else -> null
                        }
                        if (target != null) svc.waitForLabel(target, 4_000)
                        val out = svc.execute(action)
                        if (action is PipeAction.Wait) Thread.sleep(action.ms)
                        val failed = isFailed(out)
                        results.put(out)
                        steps.put(JSONObject().put("i", i).put("ok", !failed).put("result", out)
                            .put("ms", System.currentTimeMillis() - stepStart))
                        if (failed) { ok = false; if (!req.optBoolean("continue", false)) break }
                    }
                    res.put("ok", ok).put("result", "plan ${steps.length()}/${actions.size} steps")
                        .put("results", results).put("steps", steps)
                        .put("exec_ms", System.currentTimeMillis() - planStart)
                        .put("package", svc.currentPackage())
                        .put("screen", screenReply(req, svc))
                }
                else -> res.put("ok", false).put("result", "unknown cmd")
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
            res.put("ok", false).put("result", "Error: ${e.message}")
        }
        _lastEvent.value = "CLI ${req.optString("cmd")} -> ${res.optString("result").take(60)}"
        publish(room, key, res)
    }

    fun screenOn(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java)?.isInteractive == true
    fun locked(c: Context): Boolean =
        c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    fun secureLock(c: Context): Boolean =
        c.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Wake screen; returns honest stage. Secure PIN/fingerprint cannot be bypassed. */
    fun wake(c: Context): String {
        if (screenOn(c) && !locked(c)) return "awake"
        runCatching {
            c.startActivity(Intent(c, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val end = System.currentTimeMillis() + 4_000
        while (System.currentTimeMillis() < end && !screenOn(c)) Thread.sleep(200)
        Thread.sleep(600)
        return when {
            !screenOn(c) -> "screen still off: wake blocked (battery/background restriction?)"
            locked(c) && secureLock(c) -> "screen on but secure lock (PIN/fingerprint) blocks automation"
            locked(c) -> "screen on, keyguard dismiss requested"
            else -> "awake"
        }
    }

    private fun requireService(c: Context, res: JSONObject): PipeAccessibilityService? {
        if (!screenOn(c) || locked(c)) {
            val stage = wake(c)
            res.put("wakeStage", stage).put("screenOn", screenOn(c)).put("locked", locked(c))
            if (!screenOn(c) || (locked(c) && secureLock(c))) {
                res.put("ok", false).put("result", "Blocked stage: $stage")
                return null
            }
        }
        if (paused(c)) {
            res.put("ok", false).put("result", "Paused: kill switch is on in MusePipe")
            return null
        }
        val svc = PipeAccessibilityService.instance
        if (svc == null) res.put("ok", false).put("result", "Accessibility is off on the phone")
        return svc
    }

    /** Screen field per req "screen" mode: full|short|diff|none (plan default diff). */
    private fun screenReply(req: JSONObject, svc: PipeAccessibilityService): String {
        val mode = req.optString("screen").ifEmpty { if (req.optString("cmd") == "plan") "diff" else "full" }
        val now = svc.readScreen()
        val out = ScreenReply.apply(mode, now, lastScreen)
        lastScreen = now
        return out
    }

    private fun isFailed(out: String): Boolean =
        out.startsWith("Error") || out.startsWith("Not found") || out.startsWith("Blocked") ||
        out.startsWith("Type failed") || out.startsWith("No ") || out.startsWith("Gesture failed") ||
        out.startsWith("App not found") || out.startsWith("Timeout") || out.startsWith("Clear failed") ||
        out.startsWith("Enter failed") || out.startsWith("React failed")

    private fun publish(room: String, key: ByteArray, res: JSONObject) {
        client?.publish("musepipe/v1/$room/res", PipeCrypto.seal(key, res.toString()))
    }

    private const val BROKER_HOST = "broker.emqx.io"
    private const val BROKER_PORT = 8883
}

object PipeKeepAlive {
    private var appContext: Context? = null
    internal val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    fun init(context: Context) { appContext = context.applicationContext }

    fun ensure() {
        val c = appContext ?: return
        if (!CliHost.enabled(c)) return
        runCatching {
            val intent = Intent(c, PipeHostService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent) else c.startService(intent)
        }
    }

    fun batteryExempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: false
}

/** Foreground keep-alive while the CLI host is enabled. OEM/force-stop can still stop it. */
class PipeHostService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CliHost.init(this)
        PipeKeepAlive.init(this)
        PipeKeepAlive._running.value = true
        startForegroundWithNotification()
        acquireWakeLock()
        watchLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithNotification()
        acquireWakeLock()
        return START_STICKY
    }

    override fun onDestroy() {
        watching = false
        PipeKeepAlive._running.value = false
        runCatching { wakeLock?.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun startForegroundWithNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, "CLI hosting", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Keeps MusePipe CLI host reachable" },
            )
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val tap = open?.let {
            PendingIntent.getActivity(this, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
            else Notification.Builder(this)
        val notification = builder
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(getString(R.string.cli_notif_title))
            .setContentText(getString(R.string.cli_notif_text))
            .setContentIntent(tap)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "musepipe:cli").apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L)
        }
    }

    private fun watchLoop() {
        if (watching) return
        watching = true
        Thread({
            while (watching) {
                Thread.sleep(20_000)
                if (!CliHost.enabled(this)) {
                    CliHost.stop()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    break
                }
                acquireWakeLock()
            }
        }, "musepipe-host-watch").apply { isDaemon = true }.start()
    }

    companion object {
        private const val CHANNEL = "cli_hosting"
        private const val NOTIFICATION_ID = 4201
    }
}
