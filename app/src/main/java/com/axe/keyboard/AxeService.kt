package com.axe.keyboard

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

class AxeService : InputMethodService() {

    private val handler = Handler(Looper.getMainLooper())
    private val words by lazy {
        assets.open("words.txt").bufferedReader().readLines().filter { it.isNotBlank() }
    }

    private var mode = 0 // 0 = WORDS, 1 = ALPHA, 2 = NUM
    private var running = false
    private var index = 0
    private var delayMs = 300L

    private lateinit var status: TextView
    private lateinit var startBtn: Button

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            val text = when (mode) {
                0 -> words[index++ % words.size] + " "
                1 -> ('a' + Random.nextInt(26)).toString()
                else -> Random.nextInt(10000, 100000).toString() + " "
            }
            currentInputConnection?.commitText(text, 1)
            handler.postDelayed(this, delayMs)
        }
    }

    private fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        setOnClickListener { onClick() }
    }

    private fun refresh() {
        val m = listOf("WORDS", "ALPHA", "NUM")[mode]
        status.text = "Mode: $m | Speed: ${delayMs}ms"
        startBtn.text = if (running) "STOP" else "START"
    }

    private fun toggle() {
        running = !running
        handler.removeCallbacks(ticker)
        if (running) handler.post(ticker)
        refresh()
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }
        status = TextView(this).apply { textSize = 16f }
        root.addView(status)

        val row1 = LinearLayout(this)
        row1.addView(btn("WORDS") { mode = 0; refresh() })
        row1.addView(btn("ALPHA") { mode = 1; refresh() })
        row1.addView(btn("NUM") { mode = 2; refresh() })
        root.addView(row1)

        startBtn = btn("START") { toggle() }
        val row2 = LinearLayout(this)
        row2.addView(startBtn)
        row2.addView(btn("SPEED+") { delayMs = (delayMs - 100).coerceAtLeast(50); refresh() })
        row2.addView(btn("SPEED-") { delayMs += 100; refresh() })
        root.addView(row2)

        val row3 = LinearLayout(this)
        row3.addView(btn("DEL") { currentInputConnection?.deleteSurroundingText(1, 0) })
        row3.addView(btn("SPACE") { currentInputConnection?.commitText(" ", 1) })
        row3.addView(btn("SWITCH") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })
        root.addView(row3)

        refresh()
        return root
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        running = false
        handler.removeCallbacks(ticker)
        super.onFinishInputView(finishingInput)
    }
}
