package com.axe.keyboard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// Dono services (keyboard aur panel) yahi state share karti hain
object AxeState {
    @Volatile var autoNums = false
    @Volatile var autoAlpha = false
    @Volatile var autoWords = false
    @Volatile var numLen = 5
    @Volatile var alphaLen = 1
    @Volatile var kbScale = 1f
    @Volatile var sendSet = false
    @Volatile var sendDx = 0.93f
    @Volatile var sendUp = 0
    @Volatile var kbTopFn: (() -> Int)? = null
    @Volatile var onChange: (() -> Unit)? = null

    @Volatile private var app: Context? = null
    private var loaded = false

    fun load(ctx: Context) {
        app = ctx.applicationContext
        if (loaded) return
        loaded = true
        val p = ctx.applicationContext.getSharedPreferences("axe", Context.MODE_PRIVATE)
        autoNums = p.getBoolean("n", false)
        autoAlpha = p.getBoolean("a", false)
        autoWords = p.getBoolean("w", false)
        numLen = p.getInt("nl", 5).coerceIn(1, 9)
        alphaLen = p.getInt("al", 1).coerceIn(1, 9)
        kbScale = p.getFloat("ks", 1f).coerceIn(0.7f, 1.4f)
        sendSet = p.getBoolean("sset", false)
        sendDx = p.getFloat("sdx", 0.93f)
        sendUp = p.getInt("sup", 0)
    }

    fun save() {
        val c = app ?: return
        c.getSharedPreferences("axe", Context.MODE_PRIVATE).edit()
            .putBoolean("n", autoNums)
            .putBoolean("a", autoAlpha)
            .putBoolean("w", autoWords)
            .putInt("nl", numLen)
            .putInt("al", alphaLen)
            .putFloat("ks", kbScale)
            .putBoolean("sset", sendSet)
            .putFloat("sdx", sendDx)
            .putInt("sup", sendUp)
            .apply()
    }

    fun changed() {
        onChange?.invoke()
    }
}

// Panel ka on/off switch
class Tog(ctx: Context) : View(ctx) {
    var on = false
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = if (on) 0xFF21D07A.toInt() else 0xFF2A3140.toInt()
        c.drawRoundRect(0f, 0f, w, h, h / 2f, h / 2f, p)
        p.color = Color.WHITE
        val r = h / 2f - 3f * resources.displayMetrics.density
        val cx = if (on) w - h / 2f else h / 2f
        c.drawCircle(cx, h / 2f, r, p)
    }
}

class AxeAccess : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AxeAccess? = null
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null

    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("axe", MODE_PRIVATE) }
    private var wm: WindowManager? = null
    private var panel: View? = null
    private var panelLp: WindowManager.LayoutParams? = null
    private var bubble: View? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var setView: View? = null
    private var expanded = 0 // 0 koi nahi, 1 nums, 2 alpha

    override fun onServiceConnected() {
        instance = this
        AxeState.load(this)
        val t = HandlerThread("axe-send")
        t.start()
        thread = t
        worker = Handler(t.looper)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ui.post { showPanel() }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        instance = null
        thread?.quitSafely()
        removeView(panel); panel = null
        removeView(bubble); bubble = null
        removeView(setView); setView = null
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    // ================= send =================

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
            SystemClock.sleep(60)
            tap(kbTop)
            SystemClock.sleep(120)
            return true
        }

        if (!ready) {
            if (lastText.isNotEmpty()) ready = true else return false
        }

        SystemClock.sleep(20)
        tap(kbTop)

        // 2) box khali hone tak ruko (message chala gaya)
        val t0 = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - t0 < 700) {
            val t = readInput()
            if (t != null && t.isEmpty()) return true
            if (t == null && SystemClock.uptimeMillis() - t0 > 200) return true
            SystemClock.sleep(6)
        }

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

    // send button par tap (Set send position se chuni hui jagah, warna andaza)
    private fun tap(kbTop: Int) {
        val w = resources.displayMetrics.widthPixels
        var x = w * 0.93f
        var y = -1f
        if (kbTop > 0) {
            y = if (AxeState.sendSet) (kbTop - AxeState.sendUp).toFloat()
            else kbTop - 85f * w / 1080f
        }
        if (AxeState.sendSet) x = w * AxeState.sendDx
        if (y <= 0f) y = findInputY()
        if (y <= 0f) return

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

    // ================= floating panel =================

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        return g
    }

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun lpm(top: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        p.topMargin = dp(top)
        return p
    }

    private fun newLp(w: Int, h: Int, x: Int, y: Int): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = x
        p.y = y
        return p
    }

    private fun removeView(v: View?) {
        if (v == null) return
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
        }
    }

    fun togglePanel() {
        if (panel != null || bubble != null) {
            removeView(panel); panel = null; panelLp = null
            removeView(bubble); bubble = null; bubbleLp = null
        } else {
            showPanel()
        }
    }

    fun showPanel() {
        if (panel != null) return
        removeView(bubble); bubble = null; bubbleLp = null
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = rounded(0xFF0F131B.toInt(), 26)
        root.setPadding(dp(16), dp(14), dp(16), dp(14))
        val p = newLp(
            dp(290), ViewGroup.LayoutParams.WRAP_CONTENT,
            prefs.getInt("px", dp(20)), prefs.getInt("py", dp(80))
        )
        panel = root
        panelLp = p
        fillPanel()
        try {
            wm?.addView(root, p)
        } catch (e: Exception) {
            panel = null
            panelLp = null
        }
    }

    private fun showBubble() {
        if (bubble != null) return
        val b = tv("AXE", 13f, 0xFF08130E.toInt(), true)
        b.gravity = Gravity.CENTER
        b.background = rounded(0xFF21D07A.toInt(), 22)
        val p = newLp(dp(52), dp(44), prefs.getInt("px", dp(20)), prefs.getInt("py", dp(80)))
        bubble = b
        bubbleLp = p
        makeDraggable(b, b, p) {
            removeView(bubble); bubble = null; bubbleLp = null
            showPanel()
        }
        try {
            wm?.addView(b, p)
        } catch (e: Exception) {
            bubble = null
            bubbleLp = null
        }
    }

    private fun hidePanel() {
        removeView(panel); panel = null; panelLp = null
        showBubble()
    }

    private fun closePanel() {
        removeView(panel); panel = null; panelLp = null
        removeView(bubble); bubble = null; bubbleLp = null
    }

    private fun makeDraggable(
        handle: View,
        target: View,
        p: WindowManager.LayoutParams,
        onTap: (() -> Unit)?
    ) {
        var sx = 0f
        var sy = 0f
        var ox = 0
        var oy = 0
        var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    ox = p.x
                    oy = p.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx
                    val dy = e.rawY - sy
                    if (Math.abs(dx) > 8f || Math.abs(dy) > 8f) moved = true
                    if (moved) {
                        val dm = resources.displayMetrics
                        p.x = (ox + dx).toInt().coerceIn(0, maxOf(0, dm.widthPixels - target.width))
                        p.y = (oy + dy).toInt().coerceIn(0, maxOf(0, dm.heightPixels - target.height))
                        try {
                            wm?.updateViewLayout(target, p)
                        } catch (ex: Exception) {
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.edit().putInt("px", p.x).putInt("py", p.y).apply()
                    } else {
                        onTap?.invoke()
                    }
                }
            }
            true
        }
    }

    private fun toggleRow(
        label: String,
        on: Boolean,
        setOn: (Boolean) -> Unit,
        chev: (() -> Unit)?
    ): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = rounded(0xFF171C26.toInt(), 16)
        row.setPadding(dp(14), dp(10), dp(10), dp(10))
        row.addView(
            tv(label, 16f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val tog = Tog(this)
        tog.on = on
        tog.setOnClickListener {
            setOn(!on)
            AxeState.save()
            AxeState.changed()
            fillPanel()
        }
        row.addView(tog, LinearLayout.LayoutParams(dp(46), dp(26)))
        if (chev != null) {
            val c = tv("›", 20f, Color.WHITE, true)
            c.gravity = Gravity.CENTER
            c.background = rounded(0xFF222836.toInt(), 12)
            c.setOnClickListener { chev() }
            val lp = LinearLayout.LayoutParams(dp(36), dp(32))
            lp.leftMargin = dp(8)
            row.addView(c, lp)
        }
        return row
    }

    private fun chips(cur: Int, nums: Boolean): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (i in 1..9) {
            val sel = i == cur
            val t = tv(
                i.toString(), 15f,
                if (sel) 0xFF08130E.toInt() else Color.WHITE, true
            )
            t.gravity = Gravity.CENTER
            t.background = rounded(if (sel) 0xFF21D07A.toInt() else 0xFF222836.toInt(), 10)
            t.setOnClickListener {
                if (nums) {
                    AxeState.numLen = i
                } else {
                    AxeState.alphaLen = i
                }
                AxeState.save()
                AxeState.changed()
                fillPanel()
            }
            val lp = LinearLayout.LayoutParams(0, dp(34), 1f)
            lp.setMargins(dp(2), 0, dp(2), 0)
            row.addView(t, lp)
        }
        return row
    }

    private fun chip(label: String, onClick: () -> Unit): TextView {
        val c = tv(label, 18f, Color.WHITE, true)
        c.gravity = Gravity.CENTER
        c.background = rounded(0xFF222836.toInt(), 12)
        c.setOnClickListener { onClick() }
        return c
    }

    private fun changeScale(d: Float) {
        val v = Math.round((AxeState.kbScale + d) * 100f) / 100f
        AxeState.kbScale = v.coerceIn(0.7f, 1.4f)
        AxeState.save()
        AxeState.changed()
        fillPanel()
    }

    private fun fillPanel() {
        val root = panel as? LinearLayout ?: return
        val p = panelLp ?: return
        root.removeAllViews()

        val title = tv("FASTER TYPING", 14f, 0xFF21D07A.toInt(), true)
        title.letterSpacing = 0.15f
        title.setPadding(0, dp(4), 0, dp(8))
        root.addView(title, lpm(0))
        makeDraggable(title, root, p, null)

        root.addView(
            toggleRow("Auto Nums", AxeState.autoNums, { on -> AxeState.autoNums = on }) {
                expanded = if (expanded == 1) 0 else 1
                fillPanel()
            }, lpm(6)
        )
        if (expanded == 1) root.addView(chips(AxeState.numLen, true), lpm(4))

        root.addView(
            toggleRow("Auto Alpha", AxeState.autoAlpha, { on ->
                AxeState.autoAlpha = on
                if (on) {
                    AxeState.autoWords = false
                }
            }) {
                expanded = if (expanded == 2) 0 else 2
                fillPanel()
            }, lpm(6)
        )
        if (expanded == 2) root.addView(chips(AxeState.alphaLen, false), lpm(4))

        root.addView(
            toggleRow("Auto Words", AxeState.autoWords, { on ->
                AxeState.autoWords = on
                if (on) {
                    AxeState.autoAlpha = false
                }
            }, null), lpm(6)
        )

        // keyboard size
        val sizeRow = LinearLayout(this)
        sizeRow.orientation = LinearLayout.HORIZONTAL
        sizeRow.gravity = Gravity.CENTER_VERTICAL
        sizeRow.background = rounded(0xFF171C26.toInt(), 16)
        sizeRow.setPadding(dp(14), dp(8), dp(10), dp(8))
        sizeRow.addView(
            tv("Keyboard size", 16f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        sizeRow.addView(chip("−") { changeScale(-0.05f) }, LinearLayout.LayoutParams(dp(36), dp(32)))
        val pct = tv("${Math.round(AxeState.kbScale * 100f)}%", 14f, 0xFF21D07A.toInt(), true)
        pct.gravity = Gravity.CENTER
        sizeRow.addView(pct, LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT))
        sizeRow.addView(chip("+") { changeScale(0.05f) }, LinearLayout.LayoutParams(dp(36), dp(32)))
        root.addView(sizeRow, lpm(6))

        // set send position
        val pos = tv("Set send position", 16f, 0xFF08130E.toInt(), true)
        pos.gravity = Gravity.CENTER
        pos.background = rounded(0xFF21D07A.toInt(), 22)
        pos.setPadding(0, dp(14), 0, dp(14))
        pos.setOnClickListener { startSetPosition() }
        root.addView(pos, lpm(10))

        val st = tv(
            if (AxeState.sendSet) "Send position: set ✓" else "Send position: auto",
            12f, 0xFF8A93A6.toInt()
        )
        st.gravity = Gravity.CENTER
        root.addView(st, lpm(4))

        // close / hide
        val bot = LinearLayout(this)
        bot.orientation = LinearLayout.HORIZONTAL
        val close = tv("Close", 16f, Color.WHITE, true)
        close.gravity = Gravity.CENTER
        close.background = rounded(0xFF171C26.toInt(), 16)
        close.setPadding(0, dp(12), 0, dp(12))
        close.setOnClickListener { closePanel() }
        val hide = tv("Hide", 16f, Color.WHITE, true)
        hide.gravity = Gravity.CENTER
        hide.background = rounded(0xFF171C26.toInt(), 16)
        hide.setPadding(0, dp(12), 0, dp(12))
        hide.setOnClickListener { hidePanel() }
        val l1 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l1.rightMargin = dp(4)
        val l2 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l2.leftMargin = dp(4)
        bot.addView(close, l1)
        bot.addView(hide, l2)
                root.addView(bot, lpm(8))
    }

    // ================= send position chunna =================

    private fun startSetPosition() {
        if (setView != null) return
        val fl = FrameLayout(this)
        fl.setBackgroundColor(0x44000000)

        val hint = tv(
            "Text box me ek letter likho, phir Yalla Ludo ke SEND icon par tap karo",
            15f, Color.WHITE, true
        )
        hint.gravity = Gravity.CENTER
        hint.background = rounded(0xE60F131B.toInt(), 16)
        hint.setPadding(dp(16), dp(12), dp(16), dp(12))
        val hl = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        )
        hl.setMargins(dp(16), dp(60), dp(16), 0)
        fl.addView(hint, hl)

        val cancel = tv("✕ Cancel", 15f, Color.WHITE, true)
        cancel.gravity = Gravity.CENTER
        cancel.background = rounded(0xE6E53935.toInt(), 14)
        cancel.setPadding(dp(18), dp(10), dp(18), dp(10))
        cancel.setOnClickListener { removeSetView() }
        val cl = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        cl.setMargins(0, dp(150), dp(16), 0)
        fl.addView(cancel, cl)

        fl.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                savePosition(e.rawX, e.rawY)
            }
            true
        }

        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        setView = fl
        try {
            wm?.addView(fl, lp)
        } catch (e: Exception) {
            setView = null
        }
    }

    private fun removeSetView() {
        removeView(setView)
        setView = null
    }

    private fun savePosition(rawX: Float, rawY: Float) {
        val w = resources.displayMetrics.widthPixels
        val kt = AxeState.kbTopFn?.invoke() ?: 0
        removeSetView()
        if (kt <= 0) {
            Toast.makeText(this, "Pehle AXE keyboard kholo, phir dobara try karo", Toast.LENGTH_LONG).show()
            return
        }
        AxeState.sendDx = (rawX / w).coerceIn(0f, 1f)
        AxeState.sendUp = (kt - rawY).toInt()
        AxeState.sendSet = true
        AxeState.save()
        Toast.makeText(this, "Send position set ✓", Toast.LENGTH_SHORT).show()
        fillPanel()
    }
}

