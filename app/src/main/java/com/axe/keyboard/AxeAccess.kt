package com.axe.keyboard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AxeAccess : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AxeAccess? = null
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    // Yalla Ludo ka send button: text box ki line me, right side (93% width)
    fun tapSend(kbTop: Int): Boolean {
        val w = resources.displayMetrics.widthPixels
        val y: Float = if (kbTop > 0) kbTop - 85f * w / 1080f else findInputY()
        if (y <= 0f) return false

        val x = w * 0.93f
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 20))
            .build()
        return dispatchGesture(g, null, null)
    }

    private fun findInputY(): Float {
        try {
            val f = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (f != null) {
                val r = Rect()
                f.getBoundsInScreen(r)
                if (r.height() > 0 && r.centerY() > 0) return r.centerY().toFloat()
            }
        } catch (e: Exception) {
        }
        return -1f
    }
}
