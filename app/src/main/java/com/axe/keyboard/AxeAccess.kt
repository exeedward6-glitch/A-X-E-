package com.axe.keyboard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AxeAccess : AccessibilityService() {

    companion object {
        var instance: AxeAccess? = null
        var learning = false
    }

    private val prefs by lazy { getSharedPreferences("axe", MODE_PRIVATE) }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !learning) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val n = event.source ?: return
        val r = Rect()
        n.getBoundsInScreen(r)
        prefs.edit()
            .putInt("x:$pkg", r.centerX())
            .putInt("y:$pkg", r.centerY())
            .putString("id:$pkg", n.viewIdResourceName ?: "")
            .apply()
        learning = false
    }

    fun tapSend(): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString() ?: return false
        val x = prefs.getInt("x:$pkg", -1)
        val y = prefs.getInt("y:$pkg", -1)
        if (x < 0 || y < 0) return false

        val id = prefs.getString("id:$pkg", "") ?: ""
        if (id.isNotEmpty()) {
            val node = root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull { it.isVisibleToUser }
            var n: AccessibilityNodeInfo? = node
            while (n != null && !n.isClickable) n = n.parent
            if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }

        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 40))
            .build()
        return dispatchGesture(g, null, null)
    }
}
