package com.axe.keyboard

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout

class AxeService : InputMethodService() {

    private val BG = 0xFF0E0F1A.toInt()
    private val KEY = 0xFF1F2236.toInt()
    private val KEY2 = 0xFF313658.toInt()
    private val ACCENT = 0xFF7C4DFF.toInt()
    private val ON_C = 0xFF00E676.toInt()
    private val OFF_C = 0xFF2A2D45.toInt()
    private val GREY = 0xFFB0B3C7.toInt()

    private val prefs by lazy { getSharedPreferences("axe", MODE_PRIVATE) }
    @Volatile
    private var words: List<String> = emptyList()

    private var autoNums = false
    private var autoAlpha = false
    private var autoWords = false
    private var shift = false
    private var numMode = false
    private var sendMode = 0 // 0 AUTO, 1 TAP, 2 ENTER
    private val sendNames = listOf("AUTO", "TAP", "ENTER")
    private val buf = StringBuilder()
    private val uiHandler = Handler(Looper.getMainLooper())

    private lateinit var rootView: LinearLayout
    private lateinit var topRow: LinearLayout
    private lateinit var keyArea: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate() {
        super.onCreate()
        Thread {
            try {
                words = assets.open("words.txt").bufferedReader().readLines()
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .distinct().sorted()
            } catch (e: Exception) {
            }
        }.start()
    }

    // ---------- send ----------
    private fun kbTop(): Int {
        val a = IntArray(2)
        rootView.getLocationOnScreen(a)
        return a[1]
    }

    private fun sendMessage() {
        buf.setLength(0)
        val pkg = currentInputEditorInfo?.packageName ?: ""
        val isYalla = pkg.contains("yalla", true) || pkg.contains("ludo", true)
        val useTap = sendMode == 1 || (sendMode == 0 && isYalla)

        uiHandler.postDelayed({
            if (useTap) {
                AxeAccess.instance?.tapSend(kbTop())
            } else if (sendMode == 2) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            } else {
                if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }
        }, 20)
    }

    private fun isCompleteWord(w: String): Boolean {
        val list = words
        val i = list.binarySearch(w)
        if (i < 0) return false
        return !(i + 1 < list.size && list[i + 1].startsWith(w))
    }

    // ---------- typing ----------
    private fun onChar(c: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(c, 1)
        if (shift) { shift = false; render() }
        buf.append(c.lowercase())
        val s = buf.toString()

        if (numMode) {
            if (!s.all { it.isDigit() }) { buf.setLength(0); return }
            if (autoNums && s.length == 5) sendMessage()
        } else {
            if (!s.all { it.isLetter() }) { buf.setLength(0); return }
            if (autoAlpha) sendMessage()
            else if (autoWords && isCompleteWord(s)) sendMessage()
        }
    }

    private fun onDelete() {
        currentInputConnection?.deleteSurroundingText(1, 0)
        if (buf.isNotEmpty()) buf.setLength(buf.length - 1)
    }

    private fun onSpace() {
        currentInputConnection?.commitText(" ", 1)
        buf.setLength(0)
    }

    private fun save() {
        prefs.edit()
            .putBoolean("n", autoNums)
            .putBoolean("a", autoAlpha)
            .putBoolean("w", autoWords)
            .apply()
    }

    // ---------- UI ----------
    private fun bg(color: Int, r: Int = 10) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
    }

    private fun key(
        label: String,
        weight: Float = 1f,
        color: Int = KEY,
        textColor: Int = Color.WHITE,
        size: Float = 20f,
        onDown: () -> Unit
    ) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(textColor)
        textSize = size
        typeface = Typeface.DEFAULT_BOLD
        background = bg(color)
        stateListAnimator = null
        minWidth = 0; minHeight = 0; minimumWidth = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(0, dp(50), weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.alpha = 0.6f; onDown() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1f
            }
            true
        }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEach { addView(it) }
    }

    private fun pill(label: String, on: Boolean, onTap: () -> Unit) =
        key(
            "$label ${if (on) "ON" else "OFF"}", 1f,
            if (on) ON_C else OFF_C,
            if (on) Color.BLACK else GREY,
            13f
        ) { onTap() }

    private fun refreshTop() {
        topRow.removeAllViews()
        topRow.addView(pill("NUMS", autoNums) {
            autoNums = !autoNums; save(); refreshTop()
        })
        topRow.addView(pill("ALPHA", autoAlpha) {
            autoAlpha = !autoAlpha
            if (autoAlpha) autoWords = false
            save(); refreshTop()
        })
        topRow.addView(pill("WORDS", autoWords) {
            autoWords = !autoWords
            if (autoWords) autoAlpha = false
            save(); refreshTop()
        })
        if (AxeAccess.instance == null) {
            topRow.addView(key("⚠ ENABLE", 1.2f, 0xFFE53935.toInt(), Color.WHITE, 12f) {
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            })
        } else {
            topRow.addView(key("SEND:${sendNames[sendMode]}", 1.2f, KEY2, Color.WHITE, 12f) {
                sendMode = (sendMode + 1) % 3; refreshTop()
            })
        }
    }

    private fun render() {
        keyArea.removeAllViews()
        if (numMode) {
            keyArea.addView(row(key("1") { onChar("1") }, key("2") { onChar("2") }, key("3") { onChar("3") }, key("⌫", 1f, KEY2) { onDelete() }))
            keyArea.addView(row(key("4") { onChar("4") }, key("5") { onChar("5") }, key("6") { onChar("6") }, key("➤", 1f, ACCENT) { sendMessage() }))
            keyArea.addView(row(key("7") { onChar("7") }, key("8") { onChar("8") }, key("9") { onChar("9") }, key(".") { onChar(".") }))
            keyArea.addView(row(
                key("abc", 1f, KEY2) { numMode = false; buf.setLength(0); render() },
                key("0") { onChar("0") },
                key("🌐", 1f, KEY2) { showPicker() },
                key("space") { onSpace() }
            ))
        } else {
            val r1 = row()
            "qwertyuiop".forEach { c ->
                val s = if (shift) c.uppercase() else c.toString()
                r1.addView(key(s) { onChar(s) })
            }
            keyArea.addView(r1)

            val r2 = row().apply { setPadding(dp(14), 0, dp(14), 0) }
            "asdfghjkl".forEach { c ->
                val s = if (shift) c.uppercase() else c.toString()
                r2.addView(key(s) { onChar(s) })
            }
            keyArea.addView(r2)

            val r3 = row(key(if (shift) "⬆" else "⇧", 1.5f, if (shift) ACCENT else KEY2) { shift = !shift; render() })
            "zxcvbnm".forEach { c ->
                val s = if (shift) c.uppercase() else c.toString()
                r3.addView(key(s) { onChar(s) })
            }
            r3.addView(key("⌫", 1.5f, KEY2) { onDelete() })
            keyArea.addView(r3)

            keyArea.addView(row(
                key("123", 1.3f, KEY2, Color.WHITE, 16f) { numMode = true; buf.setLength(0); render() },
                key("🌐", 1f, KEY2) { showPicker() },
                key(",") { onChar(",") },
                key("AXE", 4f, KEY, GREY, 16f) { onSpace() },
                key(".") { onChar(".") },
                key("➤", 1.3f, ACCENT) { sendMessage() }
            ))
        }
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    override fun onCreateInputView(): View {
        autoNums = prefs.getBoolean("n", false)
        autoAlpha = prefs.getBoolean("a", false)
        autoWords = prefs.getBoolean("w", false)

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        keyArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        rootView.addView(topRow)
        rootView.addView(keyArea)
        refreshTop()
        render()
        return rootView
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        buf.setLength(0)
        if (::topRow.isInitialized) refreshTop()
    }
}
