package com.musepipe.app
import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager

/** Turns screen on over lock screen for automation. Secure PIN/fingerprint cannot be bypassed. */
class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val pm = getSystemService(PowerManager::class.java)
        runCatching {
            @Suppress("DEPRECATION")
            pm?.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "musepipe:wake")
                ?.acquire(15_000L)
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked && !km.isDeviceSecure && Build.VERSION.SDK_INT >= 26) {
            km.requestDismissKeyguard(this, null)
        }
        window.decorView.postDelayed({ finish() }, 1200)
    }
}
