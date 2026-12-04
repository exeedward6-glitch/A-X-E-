package com.axe.keyboard

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch

class AxeService : InputMethodService() {

    private val prefs by lazy { getSharedPreferences("axe", MODE_PRIVATE) }
    private val words: List<String> by lazy {
        assets.open("words.txt").bufferedReader().readLines()
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    private var autoNums = false
    private var autoAlpha = false
    private var autoWords = false
    private var shift = false
    private var numMode = false
    private val buf = StringBuilder()
    private val uiHandler = Handler(Looper.getMainLooper())

    private lateinit var keyArea: LinearLayout
    private lateinit var menu: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- send / type ----------
    private fun sendMessage() {
        buf.setLength(0)
        uiHandler.postDelayed({
            val a = AxeAccess.instance
            if (a != null && a.tapSend()) return@postDelayed
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }, 60)
    }

    private fun isCompleteWord(w: String): Boolean {
        val i = words.binarySearch(w)
        if (i < 0) return false
        return !(i + 1 < words.size && words[i + 1].startsWith(w))
    }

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

    // ---------- UI helpers ----------
    private fun key(label: String, weight: Float = 1f, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        textSize = 18f
        background = GradientDrawable().apply {
            setColor(0xFF4A4A4A.toInt()); cornerRadius = dp(6).toFloat()
        }
        stateListAnimator = null
        minWidth = 0; minHeight = 0; minimumWidth = 0; minimumHeight = 0
        setPadding(0, 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(0, dp(48), weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        setOnClickListener { onClick() }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEach { addView(it) }
    }

    private fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
        Switch(this).apply {
            text = label
            textSize = 17f
            setTextColor(Color.WHITE)
            isChecked = checked
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }

    private fun buildMenu() {
        menu.removeAllViews()
        menu.addView(toggle("Auto Nums (5 digit)", autoNums) {
            autoNums = it; prefs.edit().putBoolean("n", it).apply()
        })
        menu.addView(toggle("Auto Alpha (single letter)", autoAlpha) {
            autoAlpha = it; prefs.edit().putBoolean("a", it).apply()
            if (it) { autoWords = false; prefs.edit().putBoolean("w", false).apply(); buildMenu() }
        })
        menu.addView(toggle("Auto Words (dictionary)", autoWords) {
            autoWords = it; prefs.edit().putBoolean("w", it).apply()
            if (it) { autoAlpha = false; prefs.edit().putBoolean("a", false).apply(); buildMenu() }
        })
    }

    private fun render() {
        keyArea.removeAllViews()
        if (numMode) {
            keyArea.addView(row(key("1") { onChar("1") }, key("2") { onChar("2") }, key("3") { onChar("3") }, key("⌫") { onDelete() }))
            keyArea.addView(row(key("4") { onChar("4") }, key("5") { onChar("5") }, key("6") { onChar("6") }, key("⏎") { sendMessage() }))
            keyArea.addView(row(key("7") { onChar("7") }, key("8") { onChar("8") }, key("9") { onChar("9") }, key(".") { onChar(".") }))
            keyArea.addView(row(key("abc") { numMode = false; buf.setLength(0); render() }, key("0") { onChar("0") }, key("🌐") { showPicker() }, key("space") { onSpace() }))
        } else {
            for (r in listOf("qwertyuiop", "asdfghjkl")) {
                val rw = row()
                r.forEach { c ->
                    val s = if (shift) c.uppercase() else c.toString()
                    rw.addView(key(s) { onChar(s) })
                }
                keyArea.addView(rw)
            }
            val r3 = row(key(if (shift) "⬆" else "⇧", 1.5f) { shift = !shift; render() })
            "zxcvbnm".forEach { c ->
                val s = if (shift) c.uppercase() else c.toString()
                r3.addView(key(s) { onChar(s) })
            }
            r3.addView(key("⌫", 1.5f) { onDelete() })
            keyArea.addView(r3)
            keyArea.addView(row(
                key("123", 1.3f) { numMode = true; buf.setLength(0); render() },
                key("🌐") { showPicker() },
                key(",") { onChar(",") },
                key("space", 4f) { onSpace() },
                key(".") { onChar(".") },
                key("⏎", 1.3f) { sendMessage() }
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1B1B1B.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFF2B2B2B.toInt())
        }
        buildMenu()

        val menuBtn = key("⚙ MENU", 1f) {
            menu.visibility = if (menu.visibility == View.GONE) View.VISIBLE else View.GONE
        }

        lateinit var learnBtn: Button
        learnBtn = key("LEARN", 1.6f) {
            if (AxeAccess.instance == null) {
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } else {
                AxeAccess.learning = true
                learnBtn.text = "SEND icon dabao"
                uiHandler.postDelayed(object : Runnable {
                    override fun run() {
                        if (AxeAccess.learning) uiHandler.postDelayed(this, 500)
                        else learnBtn.text = "LEARN ✓"
                    }
                }, 500)
            }
        }
        val top = row(learnBtn, menuBtn)

        keyArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        root.addView(top)
        root.addView(menu)
        root.addView(keyArea)
        render()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        buf.setLength(0)
    }
}
