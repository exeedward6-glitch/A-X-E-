package com.axe.keyboard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AxeAccess : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AxeAccess? = null
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null

    override fun onServiceConnected() {
        instance = this
        val t = HandlerThread("axe-send")
        t.start()
        thread = t
        worker = Handler(t.looper)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        thread?.quitSafely()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        thread?.quitSafely()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    // Text box me type kiya hua text aane ka intezar karo, phir send icon dabao
    fun sendWhenReady(kbTop: Int, expected: String) {
        worker?.post { waitAndTap(kbTop, expected) }
    }

    private fun waitAndTap(kbTop: Int, expected: String) {
        val start = SystemClock.uptimeMillis()
        var lastText = ""
        var seen = false

        while (SystemClock.uptimeMillis() - start < 500) {
            val t = readInput()
            if (t != null) {
                seen = true
                lastText = t
                val ok = t.isNotEmpty() &&
                    (expected.isEmpty() || t.trim().equals(expected.trim(), true))
                if (ok) {
                    SystemClock.sleep(25) // icon badalne ka chhota intezar
                    tap(kbTop)
                    return
                }
            } else if (SystemClock.uptimeMillis() - start > 150) {
                // text box padha nahi ja sakta, fixed delay ke baad tap
                tap(kbTop)
                return
            }
            SystemClock.sleep(8)
        }
        // timeout: text box me kuch hai tabhi tap, warna gallery khul sakti hai
        if (seen && lastText.isNotEmpty()) tap(kbTop)
    }

    private fun readInput(): String? {
        return try {
            val f = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
            if (Build.VERSION.SDK_INT >= 26 && f.isShowingHintText) return ""
            f.text?.toString()
        } catch (e: Exception) {
            null
        }
    }

    // Yalla Ludo ka send button: text box ki line me, right side (93% width)
    private fun tap(kbTop: Int) {
        val w = resources.displayMetrics.widthPixels
        val y: Float = if (kbTop > 0) kbTop - 85f * w / 1080f else findInputY()
        if (y <= 0f) return

        val x = w * 0.93f
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 20))
            .build()
        dispatchGesture(g, null, null)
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
