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

    // Ek drop poora karo: text aane ka intezar, send tap, box khali hone ka intezar
    fun sendConfirmed(kbTop: Int, expected: String, done: (Boolean) -> Unit) {
        val w = worker
        if (w == null) {
            done(false)
            return
        }
        w.post {
            val ok = try {
                runSend(kbTop, expected)
            } catch (e: Exception) {
                false
            }
            done(ok)
        }
    }

    private fun same(t: String, expected: String): Boolean {
        return t.isNotEmpty() && (expected.isEmpty() || t.trim().equals(expected.trim(), true))
    }

    private fun runSend(kbTop: Int, expected: String): Boolean {
        val start = SystemClock.uptimeMillis()
        var ready = false
        var unreadable = false
        var lastText = ""

        // 1) text box me text nazar aaye (tabhi send icon hota hai, gallery nahi)
        while (SystemClock.uptimeMillis() - start < 600) {
            val t = readInput()
            if (t == null) {
                if (SystemClock.uptimeMillis() - start > 120) {
                    unreadable = true
                    break
                }
            } else {
                lastText = t
                if (same(t, expected)) {
                    ready = true
                    break
                }
            }
            SystemClock.sleep(6)
        }

        if (unreadable) {
            // text box padha nahi ja sakta: thoda ruk kar tap
            SystemClock.sleep(60)
            tap(kbTop)
            SystemClock.sleep(120)
            return true
        }

        if (!ready) {
            // box me kuch aur hai to wahi bhej do, khali ho to kabhi tap nahi (gallery khul jati)
            if (lastText.isNotEmpty()) ready = true else return false
        }

        SystemClock.sleep(20) // icon badalne ka chhota intezar
        tap(kbTop)

        // 2) box khali hone tak ruko (message chala gaya)
        val t0 = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - t0 < 700) {
            val t = readInput()
            if (t != null && t.isEmpty()) return true
            if (t == null && SystemClock.uptimeMillis() - t0 > 200) return true
            SystemClock.sleep(6)
        }

        // abhi bhi text hai: sirf ek dobara koshish
        val t = readInput()
        if (t != null && same(t, expected)) {
            tap(kbTop)
            SystemClock.sleep(150)
        }
        return true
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
