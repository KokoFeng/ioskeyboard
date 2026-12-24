package com.feng.ioskeyboard

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Setup awal bergaya iOS: sambutan, aktifkan, pilih, mikrofon, huruf awal, tampilan, coba, selesai. */
@Suppress("DEPRECATION")
class OnboardingActivity : Activity() {
    private val last = 7
    private var step = 0
    private lateinit var pal: Palette
    private lateinit var scroll: ScrollView
    private lateinit var main: TextView
    private lateinit var skip: TextView
    private lateinit var dots: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val hellos = arrayOf("Halo", "Hello", "Hola", "مرحبا", "Привет")
    private var helloIdx = 0
    private var hello: TextView? = null

    private val cycle = object : Runnable {
        override fun run() {
            val h = hello ?: return
            h.animate().alpha(0f).translationY(-dp(10f)).setDuration(260).withEndAction {
                helloIdx = (helloIdx + 1) % hellos.size
                h.text = hellos[helloIdx]; h.translationY = dp(10f)
                h.animate().alpha(1f).translationY(0f).setDuration(320).start()
            }.start()
            handler.postDelayed(this, 1900)
        }
    }

    private fun pf() = getSharedPreferences("kb", Context.MODE_PRIVATE)
    private fun imm() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private fun enabled() = imm().enabledInputMethodList.any { it.packageName == packageName }
    private fun selected() = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true
    private fun micOk() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        if (Guard.blockIfTampered(this)) return
        pal = palette()
        step = b?.getInt("step") ?: 0
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (!pal.dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)

        val root = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        root.addView(Aurora(this, pal.dark), FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dots = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(14f).toInt(), 0, dp(6f).toInt()) }
        col.addView(dots, LinearLayout.LayoutParams(-1, -2))
        scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        col.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        main = TextView(this).apply {
            textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Fonts.medium(context)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A93FF.toInt(), 0xFF0070F0.toInt())).apply { cornerRadius = dp(28f) }
            setPadding(0, dp(16f).toInt(), 0, dp(16f).toInt())
        }
        press(main) { primary() }
        col.addView(main, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dp(28f).toInt(); rightMargin = dp(28f).toInt() })
        skip = TextView(this).apply {
            textSize = 15f; setTextColor(pal.accent); gravity = Gravity.CENTER
            setPadding(0, dp(12f).toInt(), 0, dp(14f).toInt())
            setOnClickListener { go(step + 1) }
        }
        col.addView(skip, LinearLayout.LayoutParams(-1, -2))
        if (Build.VERSION.SDK_INT >= 30) col.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(s.left, s.top, s.right, s.bottom); i
        } else col.fitsSystemWindows = true
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        render(true)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("step", step) }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has && ::main.isInitialized) {
            if (step == 1 || step == 2) render(false) else updateButtons()
        }
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }

    override fun onBackPressed() { if (step > 0) go(step - 1) else super.onBackPressed() }

    private fun press(v: View, action: () -> Unit) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).alpha(0.85f).setDuration(90).start()
                MotionEvent.ACTION_UP -> { view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start(); view.performClick() }
                MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
            }
            true
        }
        v.setOnClickListener { action() }
    }

    private fun primary() {
        when {
            step == 1 && !enabled() -> startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            step == 2 && !selected() -> imm().showInputMethodPicker()
            step == 3 && !micOk() -> requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            step == last -> {
                pf().edit().putBoolean("onboarded", true).apply()
                startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
            else -> go(step + 1)
        }
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) { render(false) }

    private fun go(to: Int) {
        step = to.coerceIn(0, last)
        currentFocus?.let { imm().hideSoftInputFromWindow(it.windowToken, 0) }
        render(true)
    }

    private fun updateButtons() {
        main.text = Lang.tr(when {
            step == 0 -> "Mulai"
            step == 1 && !enabled() -> "Buka Pengaturan"
            step == 2 && !selected() -> "Pilih KeyOS"
            step == 3 && !micOk() -> "Izinkan Mikrofon"
            step == last -> "Selesai"
            else -> "Lanjutkan"
        })
        val canSkip = (step == 1 && !enabled()) || (step == 2 && !selected()) || (step == 3 && !micOk())
        skip.text = if (canSkip) Lang.tr("Nanti saja") else ""
        skip.isEnabled = canSkip
    }

    private fun render(animate: Boolean) {
        handler.removeCallbacks(cycle); hello = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24f).toInt(), dp(16f).toInt(), dp(24f).toInt(), dp(20f).toInt())
        }
        when (step) {
            0 -> {
                val icon = ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }
                box.addView(icon, LinearLayout.LayoutParams(dp(104f).toInt(), dp(104f).toInt()))
                icon.scaleX = 0.6f; icon.scaleY = 0.6f; icon.alpha = 0f
                icon.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).setInterpolator(DecelerateInterpolator(2f)).start()
                hello = text(box, hellos[helloIdx], 52f, pal.text, 28f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
                text(box, Lang.tr("Selamat datang di KeyOS"), 17f, pal.sub, 10f)
                handler.postDelayed(cycle, 1900)
            }
            1 -> {
                header(box, if (enabled()) "✓" else "keyboard", "Aktifkan Keyboard", "Buka pengaturan, lalu nyalakan KeyOS.")
                status(box, enabled(), "KeyOS sudah aktif", "KeyOS belum aktif")
            }
            2 -> {
                header(box, if (selected()) "✓" else "globe", "Pilih KeyOS", "Jadikan KeyOS sebagai keyboard utama.")
                status(box, selected(), "KeyOS sudah dipilih", "KeyOS belum dipilih")
            }
            3 -> {
                header(box, if (micOk()) "✓" else "mic", "Dikte Suara", "Mikrofon hanya dipakai saat kamu mengetuk tombol mikrofon.")
                status(box, micOk(), "Mikrofon diizinkan", "Mikrofon belum diizinkan")
            }
            4 -> {
                header(box, "textformat", "Huruf Awal", "Pilih huruf yang muncul duluan.")
                choices(box, "cap_mode", 0, listOf(
                    "Otomatis" to "Mengikuti aplikasi", "Kapital dulu" to "Halo, apa kabar?", "Kecil dulu" to "halo, apa kabar?"))
            }
            5 -> {
                header(box, "half", "Tampilan", "Bisa diubah lagi di pengaturan.")
                section(box, "Tema")
                choices(box, "theme", 0, listOf("Gelap" to "", "Terang" to "", "Ikut sistem" to ""))
            }
            6 -> {
                header(box, "keyboard", "Coba Keyboard", "Ketuk kolom di bawah.")
                field(box, "Ketik di sini…", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
                field(box, "Angka", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            }
            else -> {
                header(box, "✓", "Siap Dipakai", "Siapa namamu? Boleh dikosongkan.")
                val et = field(box, "Nama kamu", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
                et.setText(pf().getString("user_name", ""))
                et.addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(e: android.text.Editable?) { pf().edit().putString("user_name", e?.toString()?.trim() ?: "").apply() }
                    override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                    override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                })
                section(box, "Tampilkan nama di")
                choices(box, "name_show", 0, listOf("Tidak ditampilkan" to "", "Tombol spasi" to "", "Header pengaturan" to "", "Keduanya" to ""))
            }
        }
        scroll.removeAllViews()
        scroll.addView(box, FrameLayout.LayoutParams(-1, -2))
        if (animate) {
            box.alpha = 0f; box.translationX = dp(60f); box.scaleX = 0.97f; box.scaleY = 0.97f
            box.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(DecelerateInterpolator(2f)).start()
        }
        dots.removeAllViews()
        for (i in 0..last) {
            dots.addView(View(this).apply {
                background = GradientDrawable().apply { setColor(if (i == step) pal.accent else pal.fill); cornerRadius = dp(4f) }
            }, LinearLayout.LayoutParams(dp(if (i == step) 20f else 7f).toInt(), dp(7f).toInt()).apply { leftMargin = dp(3f).toInt(); rightMargin = dp(3f).toInt() })
        }
        updateButtons()
    }

    private fun text(box: LinearLayout, t: String, size: Float, color: Int, top: Float): TextView {
        val v = TextView(this).apply { text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER; typeface = Fonts.main(context) }
        box.addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top).toInt() })
        return v
    }

    private fun glass() = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        if (pal.dark) intArrayOf(0x38FFFFFF, 0x18FFFFFF) else intArrayOf(0xF2FFFFFF.toInt(), 0xB3FFFFFF.toInt())).apply {
        cornerRadius = dp(22f)
        setStroke(max(1, dp(1f).toInt()), if (pal.dark) 0x33FFFFFF else 0xFFFFFFFF.toInt())
    }

    private fun header(box: LinearLayout, glyph: String, title: String, sub: String) {
        val badge: View = if (glyph.length > 1 && glyph[0].isLowerCase()) ImageView(this).apply {
            setImageBitmap(Sf.get(context, glyph)); setColorFilter(pal.accent); background = glass()
            val p = dp(22f).toInt(); setPadding(p, p, p, p)
        } else TextView(this).apply { text = glyph; textSize = 32f; setTextColor(pal.accent); gravity = Gravity.CENTER; background = glass() }
        box.addView(badge, LinearLayout.LayoutParams(dp(84f).toInt(), dp(84f).toInt()))
        text(box, Lang.tr(title), 28f, pal.text, 20f).typeface = Fonts.heavy(this)
        text(box, Lang.tr(sub), 16f, pal.sub, 8f)
    }

    private fun status(box: LinearLayout, ok: Boolean, yes: String, no: String) {
        val v = text(box, (if (ok) "✓  " else "○  ") + Lang.tr(if (ok) yes else no), 16f, if (ok) pal.green else pal.sub, 24f)
        v.background = glass(); v.setPadding(0, dp(16f).toInt(), 0, dp(16f).toInt())
    }

    private fun section(box: LinearLayout, t: String) { text(box, Lang.tr(t), 13f, pal.sub, 22f) }

    private fun choices(box: LinearLayout, key: String, def: Int, items: List<Pair<String, String>>) {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass() }
        val marks = ArrayList<TextView>()
        val cur = pf().getInt(key, def)
        items.forEachIndexed { i, (title, sub) ->
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(54f).toInt()
                setPadding(dp(18f).toInt(), dp(9f).toInt(), dp(18f).toInt(), dp(9f).toInt())
            }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply { text = Lang.tr(title); textSize = 17f; setTextColor(pal.text); typeface = Fonts.main(context) })
            if (sub.isNotEmpty()) col.addView(TextView(this).apply { text = Lang.tr(sub); textSize = 13f; setTextColor(pal.sub) })
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            val mark = TextView(this).apply { text = "✓"; textSize = 20f; setTextColor(pal.accent); alpha = if (i == cur) 1f else 0f }
            marks.add(mark); row.addView(mark)
            row.setOnClickListener {
                pf().edit().putInt(key, i).apply()
                marks.forEachIndexed { j, m -> m.animate().alpha(if (j == i) 1f else 0f).setDuration(180).start() }
            }
            card.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        box.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f).toInt() })
    }

    private fun field(box: LinearLayout, hint: String, type: Int): EditText {
        val et = EditText(this).apply {
            this.hint = Lang.tr(hint); inputType = type; textSize = 17f; setTextColor(pal.text); setHintTextColor(pal.sub)
            background = glass(); setPadding(dp(18f).toInt(), dp(16f).toInt(), dp(18f).toInt(), dp(16f).toInt())
        }
        box.addView(et, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f).toInt() })
        EmojiText.attach(et)
        return et
    }

    /** Latar cahaya warna lembut yang bergerak pelan. */
    private class Aurora(c: Context, private val dark: Boolean) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private var t = 0f
        private val colors = intArrayOf(0x0A84FF, 0xBF5AF2, 0x64D2FF)
        private var shaders: List<Shader> = emptyList()
        private val anim = ValueAnimator.ofFloat(0f, 6.2832f).apply {
            duration = 18000; repeatCount = ValueAnimator.INFINITE; interpolator = null
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
        override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val a = if (dark) 0x55 else 0x40
            shaders = colors.map { RadialGradient(0f, 0f, max(1f, w * 0.75f), (a shl 24) or it, it, Shader.TileMode.CLAMP) }
        }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            shaders.forEachIndexed { i, s ->
                val ph = t + i * 2.094f
                val x = w * (0.5f + 0.42f * cos(ph)); val y = h * (0.18f + 0.3f * i) + h * 0.07f * sin(ph)
                cv.save(); cv.translate(x, y); p.shader = s; cv.drawCircle(0f, 0f, w * 0.75f, p); cv.restore()
            }
        }
    }
}
