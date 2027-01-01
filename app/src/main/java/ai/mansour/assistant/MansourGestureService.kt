package ai.mansour.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

class MansourGestureService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onGesture(gestureId: Int): Boolean {
        if (gestureId != GESTURE_DOUBLE_TAP) return super.onGesture(gestureId)
        val prefs = getSharedPreferences("mansour", MODE_PRIVATE)
        val running = prefs.getBoolean("listening", false)
        if (running) {
            stopService(Intent(this, WakeWordService::class.java))
            prefs.edit().putBoolean("listening", false).apply()
        } else {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val open = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("REQUEST_MIC_PERMISSION", true)
                }
                startActivity(open)
                return true
            }
            val start = Intent(this, WakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(start) else startService(start)
            prefs.edit().putBoolean("listening", true).apply()
        }
        return true
    }

    override fun onInterrupt() = Unit
}
