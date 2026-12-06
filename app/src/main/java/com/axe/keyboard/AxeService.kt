package com.axe.keyboard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

const val A_NONE = 0
const val A_CHAR = 1
const val A_SHIFT = 2
const val A_DEL = 3
const val A_SPACE = 4
const val A_SEND = 5
const val A_NUM = 6
const val A_ABC = 7
const val A_GLOBE = 8
const val A_GEAR = 9

val C_BG = 0xFF0E0F1A.toInt()
val C_KEY = 0xFF1F2236.toInt()
val C_KEY2 = 0xFF313658.toInt()
val C_PRESS = 0xFF5A5F8A.toInt()
val C_ACCENT = 0xFF7C4DFF.toInt()
val C_GREY = 0xFFB0B3C7.toInt()

class Key(
    var label: String,
    val action: Int,
    val arg: String = "",
    val w: Float = 1f,
    var color: Int = C_KEY,
    var tcolor: Int = Color.WHITE,
    var size: Float = 20f,
    val hs: Float = 1f
) {
    val r = RectF()
}

// Poora keyboard ek hi view me draw hota hai (isliye smooth)
class KbView(ctx: Context, private val svc: AxeService) : View(ctx) {

    private var rows: List<List<Key>> = emptyList()
    private val d = ctx.resources.displayMetrics.density
    private val baseRowH = 50f * d
    private val pad = 4f * d
    private val gap = 4f * d
    private val rad = 9f * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)

    // keyboard ki height (panel ke Keyboard size se badalti hai)
    var scale = 1f
        set(v) {
            field = v
            layoutKeys()
            requestLayout()
            invalidate()
        }

    // Tasveer ke upar parda. 0xB0 ko chhota karo (jaise 0x70) to tasveer zyada saaf dikhegi
    private val shade = Paint().apply { color = 0xB00E0F1A.toInt() }
    private val srcR = Rect()
    private val dstR = Rect()

    var bg: Bitmap? = null
        set(v) {
            field = v
            updateBgRects()
            invalidate()
        }

    private val down = HashMap<Int, Key>()
    private val hnd = Handler(Looper.getMainLooper())
    private var repeating = false

    private val repeater = object : Runnable {
        override fun run() {
            if (!repeating) return
            svc.onDelete()
            hnd.postDelayed(this, 45)
        }
    }

    init {
        tp.textAlign = Paint.Align.CENTER
        tp.typeface = Typeface.DEFAULT_BOLD
    }

    fun setRows(r: List<List<Key>>) {
        val changed = r.size != rows.size
        rows = r
        layoutKeys()
        if (changed) requestLayout()
        invalidate()
    }

    private fun layoutKeys() {
        val wv = width.toFloat()
        if (wv <= 0f) return
        val rowH = baseRowH * scale
        var y = pad
        for (row in rows) {
            val rh = rowH * row[0].hs
            var total = 0f
            for (k in row) total += k.w
            val unit = (wv - 2f * pad) / total
            var x = pad
            for (k in row) {
                k.r.set(x + gap / 2f, y + gap / 2f, x + unit * k.w - gap / 2f, y + rh - gap / 2f)
                x += unit * k.w
            }
            y += rh
        }
    }

    private fun updateBgRects() {
        val b = bg ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        dstR.set(0, 0, w, h)
        val bw = b.width
        val bh = b.height
        val vr = w.toFloat() / h
        val br = bw.toFloat() / bh
        if (br > vr) {
            val nw = (bh * vr).toInt()
            val x = (bw - nw) / 2
            srcR.set(x, 0, x + nw, bh)
        } else {
            val nh = (bw / vr).toInt()
            val y = (bh - nh) / 2
            srcR.set(0, y, bw, y + nh)
        }
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = View.MeasureSpec.getSize(wSpec)
        val rowH = baseRowH * scale
        var h = pad * 2f
        for (row in rows) h += rowH * row[0].hs
        setMeasuredDimension(w, h.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutKeys()
        updateBgRects()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(C_BG)
        val b = bg
        if (b != null) {
            canvas.drawBitmap(b, srcR, dstR, null)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        }
        val ts = 0.8f + 0.2f * scale
        for (row in rows) {
            for (k in row) {
                if (k.action == A_NONE) continue
                paint.color = if (down.containsValue(k)) C_PRESS else k.color
                paint.alpha = 215
                canvas.drawRoundRect(k.r, rad, rad, paint)
                tp.color = k.tcolor
                tp.textSize = k.size * d * ts
                val ty = k.r.centerY() - (tp.descent() + tp.ascent()) / 2f
                canvas.drawText(k.label, k.r.centerX(), ty, tp)
            }
        }
    }

    private fun hit(x: Float, y: Float): Key? {
        val e = gap / 2f
        for (row in rows) {
            for (k in row) {
                if (k.action == A_NONE) continue
                if (x >= k.r.left - e && x <= k.r.right + e && y >= k.r.top - e && y <= k.r.bottom + e) return k
            }
        }
        return null
    }

    private fun stopRepeat() {
        repeating = false
        hnd.removeCallbacks(repeater)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val k = hit(e.getX(i), e.getY(i))
                if (k != null) {
                    down[e.getPointerId(i)] = k
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    svc.onKey(k)
                    if (k.action == A_DEL) {
                        repeating = true
                        hnd.postDelayed(repeater, 350)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val k = down.remove(e.getPointerId(e.actionIndex))
                if (k != null && k.action == A_DEL) stopRepeat()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                down.clear()
                stopRepeat()
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }
}

class AxeService : InputMethodService() {

    @Volatile
    private var words: List<String> = emptyList()

    private var shift = false
    private var caps = false
    private var lastShiftAt = 0L
    private var numMode = false
    private val buf = StringBuilder()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var bgBmp: Bitmap? = null

    // drop chal raha ho to naye letters line me lagte hain
    private var sending = false
    private var sendToken = 0
    private val pending = ArrayList<String>()

    private lateinit var kb: KbView

    override fun onCreate() {
        super.onCreate()
        AxeState.load(this)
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

    override fun onDestroy() {
        AxeState.onChange = null
        AxeState.kbTopFn = null
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    // apni tasveer (res/drawable/myicon.png) ko keyboard ke peeche lagane ke liye
    private fun loadBg(): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            o.inScaled = false
            BitmapFactory.decodeResource(resources, R.drawable.myicon, o)
            var s = 1
            while (o.outWidth / s > 1200 || o.outHeight / s > 1200) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            o2.inScaled = false
            BitmapFactory.decodeResource(resources, R.drawable.myicon, o2)
        } catch (e: Throwable) {
            null
        }
    }

    // ---------- send ----------
    private fun kbTop(): Int {
        if (!::kb.isInitialized) return 0
        val a = IntArray(2)
        kb.getLocationOnScreen(a)
        return a[1]
    }

    private fun sendMessage() {
        if (sending) return
        startSend(buf.toString())
    }

    private fun startSend(expected: String) {
        buf.setLength(0)
        val pkg = currentInputEditorInfo?.packageName ?: ""
        val isYalla = pkg.contains("yalla", true) || pkg.contains("ludo", true)
        // Set send position karne ke baad har app me tap se send hoga
        val tap = isYalla || AxeState.sendSet

        if (tap) {
            val a = AxeAccess.instance ?: return
            sending = true
            val my = ++sendToken
            a.sendConfirmed(kbTop(), expected) {
                uiHandler.post { finishSend(my) }
            }
            // bachao: agar kisi wajah se jawab na aaye
            uiHandler.postDelayed({ finishSend(my) }, 2200)
        } else {
            uiHandler.postDelayed({
                if (!sendDefaultEditorAction(true)) {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
            }, 5)
        }
    }

    private fun finishSend(token: Int) {
        if (token != sendToken || !sending) return
        sending = false
        flushPending()
    }

    private fun flushPending() {
        while (!sending && pending.isNotEmpty()) {
            processChar(pending.removeAt(0))
        }
    }

    private fun isCompleteWord(w: String): Boolean {
        val list = words
        val i = list.binarySearch(w)
        if (i < 0) return false
        // agar isse lamba word bhi hai (the -> there) to wait karo
        return !(i + 1 < list.size && list[i + 1].startsWith(w))
    }

    // ---------- typing ----------
    private fun onChar(c: String) {
        if (sending) {
            pending.add(c)
            return
        }
        processChar(c)
    }

    private fun processChar(c: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(c, 1)
        if (c == " ") {
            buf.setLength(0)
            return
        }
        buf.append(c.lowercase())
        val s = buf.toString()

        if (numMode) {
            if (!s.all { it.isDigit() }) { buf.setLength(0); return }
            if (AxeState.autoNums && s.length == AxeState.numLen) startSend(s)
        } else {
            if (!s.all { it.isLetter() }) { buf.setLength(0); return }
            if (AxeState.autoAlpha) {
                if (s.length == AxeState.alphaLen) startSend(s)
            } else if (AxeState.autoWords && isCompleteWord(s)) {
                startSend(s)
            }
        }
    }

    fun onDelete() {
        if (pending.isNotEmpty()) {
            pending.removeAt(pending.size - 1)
            return
        }
        if (sending) return
        currentInputConnection?.deleteSurroundingText(1, 0)
        if (buf.isNotEmpty()) buf.setLength(buf.length - 1)
    }

    private fun onSpace() {
        if (sending) {
            pending.add(" ")
            return
        }
        processChar(" ")
    }

    fun onKey(k: Key) {
        when (k.action) {
            A_CHAR -> {
                val ch = if (shift || caps) k.arg.uppercase() else k.arg
                if (shift && !caps) {
                    shift = false
                    buildRows()
                }
                onChar(ch)
            }
            A_DEL -> onDelete()
            A_SPACE -> onSpace()
            A_SEND -> sendMessage()
            A_SHIFT -> {
                val now = SystemClock.uptimeMillis()
                if (caps) {
                    caps = false
                    shift = false
                } else if (shift && now - lastShiftAt < 400) {
                    caps = true
                } else {
                    shift = !shift
                }
                lastShiftAt = now
                buildRows()
            }
            A_NUM -> { numMode = true; buf.setLength(0); buildRows() }
            A_ABC -> { numMode = false; buf.setLength(0); buildRows() }
            A_GLOBE -> showPicker()
            A_GEAR -> {
                val a = AxeAccess.instance
                if (a == null) {
                    // Accessibility service ON nahi hai: settings kholo
                    startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else {
                    a.togglePanel()
                }
            }
        }
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    // ---------- layout ----------
    private fun letters(s: String): List<Key> {
        val up = shift || caps
        val l = ArrayList<Key>()
        for (c in s) {
            val t = c.toString()
            l.add(Key(if (up) t.uppercase() else t, A_CHAR, t))
        }
        return l
    }

    private fun buildRows() {
        if (!::kb.isInitialized) return
        val rows = ArrayList<List<Key>>()

        if (numMode) {
            rows.add(listOf(
                Key("1", A_CHAR, "1", size = 24f), Key("2", A_CHAR, "2", size = 24f),
                Key("3", A_CHAR, "3", size = 24f), Key("⌫", A_DEL, color = C_KEY2)
            ))
            rows.add(listOf(
                Key("4", A_CHAR, "4", size = 24f), Key("5", A_CHAR, "5", size = 24f),
                Key("6", A_CHAR, "6", size = 24f), Key("➤", A_SEND, color = C_ACCENT)
            ))
            rows.add(listOf(
                Key("7", A_CHAR, "7", size = 24f), Key("8", A_CHAR, "8", size = 24f),
                Key("9", A_CHAR, "9", size = 24f), Key(".", A_CHAR, ".", size = 24f)
            ))
            rows.add(listOf(
                Key("abc", A_ABC, color = C_KEY2),
                Key("🌐", A_GLOBE, color = C_KEY2),
                Key("0", A_CHAR, "0", w = 1.4f, size = 24f),
                Key("⚙", A_GEAR, color = C_KEY2),
                Key("AXE", A_SPACE, w = 1.2f, tcolor = C_GREY)
            ))
        } else {
            rows.add(letters("qwertyuiop"))

            val r2 = ArrayList<Key>()
            r2.add(Key("", A_NONE, w = 0.5f))
            r2.addAll(letters("asdfghjkl"))
            r2.add(Key("", A_NONE, w = 0.5f))
            rows.add(r2)

            val r3 = ArrayList<Key>()
            val sl = if (caps) "CAPS" else if (shift) "⬆" else "⇧"
            r3.add(Key(sl, A_SHIFT, w = 1.5f, color = if (shift || caps) C_ACCENT else C_KEY2, size = if (caps) 13f else 20f))
            r3.addAll(letters("zxcvbnm"))
            r3.add(Key("⌫", A_DEL, w = 1.5f, color = C_KEY2))
            rows.add(r3)

            rows.add(listOf(
                Key("123", A_NUM, w = 1.3f, color = C_KEY2, size = 16f),
                Key("🌐", A_GLOBE, color = C_KEY2),
                Key("⚙", A_GEAR, color = C_KEY2),
                Key(",", A_CHAR, ","),
                Key("AXE", A_SPACE, w = 3f, tcolor = C_GREY, size = 16f),
                Key(".", A_CHAR, "."),
                Key("➤", A_SEND, w = 1.3f, color = C_ACCENT)
            ))
        }
        kb.setRows(rows)
    }

    override fun onCreateInputView(): View {
        kb = KbView(this, this)
        kb.scale = AxeState.kbScale
        if (bgBmp == null) bgBmp = loadBg()
        kb.bg = bgBmp
        buildRows()

        AxeState.kbTopFn = { kbTop() }
        AxeState.onChange = {
            uiHandler.post {
                if (::kb.isInitialized) {
                    buf.setLength(0)
                    kb.scale = AxeState.kbScale
                }
            }
        }
        return kb
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        buf.setLength(0)
        pending.clear()
        sending = false
        sendToken++
        if (::kb.isInitialized) kb.scale = AxeState.kbScale
        buildRows()
    }
}
