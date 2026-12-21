package com.feng.ioskeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Editor tema keyboard: pratinjau keyboard asli di atas, pengaturan di bawah (Latar, Tombol, Aksesori, Tepi).
 * Aksesori (emoji atau stiker foto) bisa diseret langsung di pratinjau.
 */
@Suppress("DEPRECATION")
class ThemeEditorActivity : Activity() {
    private lateinit var pal: Palette
    private lateinit var theme: KbTheme
    private lateinit var kv: KeyboardView
    private lateinit var overlay: Overlay
    private lateinit var panel: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var titleView: TextView
    private var tab = 0
    private var selAcc = -1
    private var isNew = true
    private var original = ""
    private val created = ArrayList<String>()

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private val noop = object : KeyboardView.Listener {
        override fun onText(s: String) {}
        override fun onDelete() {}
        override fun onSpace() {}
        override fun onReturn() {}
        override fun onShiftChange(state: Int) {}
        override fun onSuggestion(slot: Int) {}
        override fun onGlobe(long: Boolean) {}
        override fun onMic() {}
        override fun onCursorMove(dir: Int) {}
        override fun onSticker(f: File) {}
        override fun onCreateSticker() {}
        override fun onOpenSettings() {}
        override fun onLanguage(i: Int) {}
        override fun onClipText(s: String) {}
        override fun onClipImage(f: File) {}
        override fun onCombine(a: String, b: String) {}
        override fun onScan() {}
        override fun onSwipe(words: List<String>, shift: Int) {}
    }

    /** Latar warna-warni di belakang pratinjau agar tembus pandang terlihat. */
    private class PrevBack(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // tidak ikut menentukan tinggi saat induk wrap_content (hanya mengisi setelah tinggi pasti)
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0)
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            p.shader = LinearGradient(0f, 0f, w, h, 0xFFFF7EB3.toInt(), 0xFF3AA0FF.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, p)
            val xs = floatArrayOf(0.15f, 0.85f, 0.5f); val ys = floatArrayOf(0.2f, 0.5f, 0.95f); val rs = floatArrayOf(0.5f, 0.55f, 0.5f)
            val cs = intArrayOf(0xCCFFD166.toInt(), 0xCC7CF5C8.toInt(), 0xCC9B6BFF.toInt())
            for (i in 0 until 3) {
                p.shader = RadialGradient(xs[i] * w, ys[i] * h, rs[i] * w, cs[i], cs[i] and 0x00FFFFFF, Shader.TileMode.CLAMP)
                cv.drawCircle(xs[i] * w, ys[i] * h, rs[i] * w, p)
            }
            p.shader = null
        }
    }

    /** Lapisan di atas pratinjau: menandai aksesori terpilih dan menangani seret. */
    private inner class Overlay(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f).toFloat() }
        private var drag = -1
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0)

        private fun cx(a: Acc) = a.x * kv.width
        private fun cy(a: Acc) = kv.top + a.y * kv.height
        private fun rad(a: Acc) = maxOf(a.size * kv.width * 0.62f, dp(22f).toFloat())

        override fun onDraw(c: Canvas) {
            if (tab != 2 || selAcc !in theme.accs.indices) return
            val a = theme.accs[selAcc]
            p.color = pal.accent; p.pathEffect = DashPathEffect(floatArrayOf(dp(7f).toFloat(), dp(5f).toFloat()), 0f)
            c.drawCircle(cx(a), cy(a), rad(a), p)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (tab != 2) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    drag = -1
                    for (i in theme.accs.indices.reversed()) {
                        val a = theme.accs[i]
                        if (Math.hypot((e.x - cx(a)).toDouble(), (e.y - cy(a)).toDouble()) <= rad(a) * 1.15) { drag = i; break }
                    }
                    if (drag >= 0 && drag != selAcc) { selAcc = drag; buildPanel() }
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> if (drag in theme.accs.indices) {
                    val a = theme.accs[drag]
                    a.x = (e.x / kv.width).coerceIn(0.02f, 0.98f)
                    a.y = ((e.y - kv.top) / kv.height).coerceIn(0.0f, 1.0f)
                    changed(false)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag = -1
            }
            return true
        }
    }

    // ---------- siklus hidup ----------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        pal = palette()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = pal.bg; window.navigationBarColor = pal.bg
        if (android.os.Build.VERSION.SDK_INT >= 26 && !pal.dark) {
            val d = window.decorView; d.systemUiVisibility = d.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        } else if (!pal.dark) {
            val d = window.decorView; d.systemUiVisibility = d.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
        val existing = intent.getStringExtra("id")?.let { ThemeStore.get(this, it) }
        isNew = existing == null
        theme = existing?.copy() ?: ThemeStore.fresh(this)
        original = theme.toJson().toString()

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pal.bg); fitsSystemWindows = true }

        // bilah atas: Batal | nama tema | Simpan
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16f), 0, dp(16f), 0) }
        top.addView(TextView(this).apply { text = Lang.tr("Batal"); textSize = 17f; setTextColor(pal.accent); setOnClickListener { onBackPressed() } })
        titleView = TextView(this).apply {
            text = theme.name; textSize = 17f; setTextColor(pal.text); typeface = Fonts.heavy(context); gravity = Gravity.CENTER; maxLines = 1
            setOnClickListener { rename() }
        }
        top.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply { text = Lang.tr("Simpan"); textSize = 17f; setTextColor(pal.accent); typeface = Fonts.heavy(context); setOnClickListener { save() } })
        root.addView(top, LinearLayout.LayoutParams(-1, dp(50f)))

        // pratinjau
        val frame = FrameLayout(this)
        frame.addView(PrevBack(this), FrameLayout.LayoutParams(-1, -1))
        kv = KeyboardView(this, noop)
        kv.setPreviewTheme(theme)
        kv.setSuggestions("halo", "«hai»", "hello", false)
        frame.addView(kv, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { topMargin = dp(70f) })
        overlay = Overlay(this)
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, -2))

        // tab
        root.addView(IosSegment(this, pal, arrayOf(Lang.tr("Latar"), Lang.tr("Tombol"), Lang.tr("Aksesori"), Lang.tr("Tepi")), 0) { i ->
            tab = i; scroll.scrollTo(0, 0); buildPanel(); overlay.invalidate()
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16f), dp(12f), dp(16f), dp(4f)) })

        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(6f), dp(16f), dp(40f)) }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(panel) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        buildPanel()
    }

    override fun onBackPressed() {
        if (theme.toJson().toString().let { stripRev(it) } == stripRev(original)) { discard(); finish(); return }
        IosDialog.alert(this, Lang.tr("Buang perubahan?"), Lang.tr("Perubahan pada tema ini belum disimpan."), listOf(
            IosDialog.Action(Lang.tr("Lanjut edit"), IosDialog.CANCEL),
            IosDialog.Action(Lang.tr("Buang"), IosDialog.DESTRUCTIVE) { discard(); finish() }))
    }

    private fun stripRev(s: String) = s.replace(Regex("\"rev\":\\d+"), "")

    private fun discard() { created.forEach { ThemeStore.deleteFile(this, it) } }

    private fun save() {
        val old = if (isNew) emptySet() else (ThemeStore.get(this, theme.id)?.usedFiles() ?: emptySet())
        ThemeStore.put(this, theme)
        ThemeStore.setActive(this, theme.id)
        val keep = theme.usedFiles()
        (old + created).filter { it !in keep }.forEach { ThemeStore.deleteFile(this, it) }
        setResult(RESULT_OK)
        finish()
    }

    private fun rename() {
        val f = IosDialog.field(this, Lang.tr("Nama tema"), theme.name)
        IosDialog.alert(this, Lang.tr("Nama tema"), null, listOf(
            IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
            IosDialog.Action("OK", IosDialog.BOLD) { val n = f.text.toString().trim(); if (n.isNotEmpty()) { theme.name = n; titleView.text = n } }), f)
    }

    /** Setelah ada perubahan: perbarui pratinjau. */
    private fun changed(rebuild: Boolean = true) {
        theme.rev++
        kv.setPreviewTheme(theme)
        overlay.invalidate()
        if (rebuild) buildPanel()
    }

    // ---------- pembangun komponen ----------
    private fun card(vararg rows: View): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(pal.card); cornerRadius = dp(20f).toFloat() }
            clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(pal.sep) }, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(16f) })
            c.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        return c
    }

    private fun section(t: String) = panel.addView(TextView(this).apply {
        text = t.uppercase(); textSize = 13f; setTextColor(pal.sub); setPadding(dp(16f), 0, 0, 0)
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f); bottomMargin = dp(7f) })

    private fun footer(t: String) = panel.addView(TextView(this).apply {
        text = t; textSize = 13f; setTextColor(pal.sub); setPadding(dp(16f), 0, dp(16f), 0)
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })

    private fun label(t: String) = TextView(this).apply { text = t; textSize = 17f; setTextColor(pal.text); typeface = Fonts.main(context) }

    private fun rowBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
    }

    private fun rowSlider(t: String, min: Int, max: Int, v: Int, unit: String, cb: (Int) -> Unit): View {
        val box = rowBox()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val vt = TextView(this).apply { text = "$v$unit"; textSize = 17f; setTextColor(pal.sub) }
        top.addView(label(t), LinearLayout.LayoutParams(0, -2, 1f)); top.addView(vt)
        box.addView(top)
        box.addView(IosSlider(this, pal, min, max, v) { nv -> vt.text = "$nv$unit"; cb(nv) }, LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun rowSwitch(t: String, on: Boolean, cb: (Boolean) -> Unit): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16f), dp(10f), dp(16f), dp(10f)); minimumHeight = dp(52f) }
        r.addView(label(t), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(IosSwitch(this, pal, on, cb))
        return r
    }

    private fun rowSegment(t: String, labels: Array<String>, sel: Int, cb: (Int) -> Unit): View {
        val box = rowBox()
        box.addView(label(t), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        box.addView(IosSegment(this, pal, labels, sel, cb), LinearLayout.LayoutParams(-1, -2))
        return box
    }

    private fun rowAction(t: String, color: Int, cb: () -> Unit): View = TextView(this).apply {
        text = t; textSize = 17f; setTextColor(color); typeface = Fonts.main(context); minimumHeight = dp(52f); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16f), 0, dp(16f), 0); setOnClickListener { cb() }
    }

    private class Swatch(c: Context, private val color: Int, private val sel: Boolean, private val ring: Int, private val plus: Boolean) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((38 * resources.displayMetrics.density).toInt(), (38 * resources.displayMetrics.density).toInt())
        override fun onDraw(cv: Canvas) {
            val d = resources.displayMetrics.density
            val r = width / 2f
            if (plus) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.color = ring
                cv.drawCircle(r, r, r - 5 * d, p)
                cv.drawLine(r - 6 * d, r, r + 6 * d, r, p); cv.drawLine(r, r - 6 * d, r, r + 6 * d, p)
                return
            }
            p.style = Paint.Style.FILL; p.color = color
            cv.drawCircle(r, r, r - 5 * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1f * d; p.color = 0x33808080; cv.drawCircle(r, r, r - 5 * d, p)
            if (sel) { p.strokeWidth = 2.5f * d; p.color = ring; cv.drawCircle(r, r, r - 1.5f * d, p) }
        }
    }

    private val swatches = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF1C1C1E.toInt(), 0xFF8E8E93.toInt(), 0xFFFF3B30.toInt(), 0xFFFF9500.toInt(),
        0xFFFFCC00.toInt(), 0xFF34C759.toInt(), 0xFF00C7BE.toInt(), 0xFF32ADE6.toInt(), 0xFF007AFF.toInt(), 0xFF5856D6.toInt(),
        0xFFAF52DE.toInt(), 0xFFFF2D55.toInt(), 0xFFFF6FB5.toInt(), 0xFFFFB6C1.toInt(), 0xFFB5EAD7.toInt(), 0xFFA2845E.toInt())

    private fun rowColor(t: String, get: () -> Int, set: (Int) -> Unit): View {
        val box = rowBox()
        box.addView(label(t), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) })
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cur = get() or 0xFF000000.toInt()
        var found = false
        for (c in swatches) {
            val on = (c or 0xFF000000.toInt()) == cur; if (on) found = true
            line.addView(Swatch(this, c, on, pal.accent, false).apply { setOnClickListener { set(c); changed() } })
        }
        if (!found) line.addView(Swatch(this, cur, true, pal.accent, false).apply { setOnClickListener { askHex(cur, set) } }, 0)
        line.addView(Swatch(this, 0, false, pal.accent, true).apply { setOnClickListener { askHex(cur, set) } })
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) })
        return box
    }

    private fun askHex(cur: Int, set: (Int) -> Unit) {
        val f = IosDialog.field(this, "#RRGGBB", String.format("#%06X", cur and 0xFFFFFF))
        val err = IosDialog.errorText(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(f); addView(err) }
        var dlg: android.app.Dialog? = null
        dlg = IosDialog.alert(this, Lang.tr("Warna lain"), Lang.tr("Tulis kode warna heksadesimal."), listOf(
            IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
            IosDialog.Action("OK", IosDialog.BOLD, false) {
                val raw = f.text.toString().trim().let { if (it.startsWith("#")) it else "#$it" }
                val c = try { Color.parseColor(raw) } catch (_: Exception) { null }
                if (c == null) { err.text = Lang.tr("Kode warna tidak valid."); err.visibility = View.VISIBLE }
                else { set(c or 0xFF000000.toInt()); dlg?.dismiss(); changed() }
            }), box)
    }

    // ---------- isi tiap tab ----------
    private fun buildPanel() {
        val keepY = if (::scroll.isInitialized) scroll.scrollY else 0
        panel.removeAllViews()
        when (tab) { 0 -> tabBackground(); 1 -> tabKeys(); 2 -> tabAccessories(); else -> tabEdge() }
        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun tabBackground() {
        section(Lang.tr("Dasar"))
        panel.addView(card(rowSegment(Lang.tr("Tema dasar"), arrayOf(Lang.tr("Gelap"), Lang.tr("Terang")), if (theme.dark) 0 else 1) { i ->
            val oldDef = if (theme.dark) Color.WHITE else Color.BLACK
            theme.dark = i == 0
            if (theme.textColor == oldDef) theme.textColor = if (theme.dark) Color.WHITE else Color.BLACK
            changed()
        }))
        section(Lang.tr("Latar"))
        val rows = ArrayList<View>()
        rows.add(rowSegment(Lang.tr("Mode"), arrayOf(Lang.tr("Kaca bawaan"), Lang.tr("Warna"), Lang.tr("Foto")), theme.bgMode) { theme.bgMode = it; changed() })
        if (theme.bgMode == 1) {
            rows.add(rowColor(Lang.tr("Warna 1"), { theme.c1 }) { theme.c1 = it })
            rows.add(rowColor(Lang.tr("Warna 2"), { theme.c2 }) { theme.c2 = it })
            rows.add(rowSlider(Lang.tr("Sudut gradasi"), 0, 360, theme.angle, "°") { theme.angle = it; changed(false) })
            rows.add(rowSlider(Lang.tr("Keburaman latar"), 20, 100, theme.bgAlpha, "%") { theme.bgAlpha = it; changed(false) })
        } else if (theme.bgMode == 2) {
            rows.add(rowAction(if (theme.photo.isBlank()) Lang.tr("Pilih foto…") else Lang.tr("Ganti foto…"), pal.accent) { pick(41) })
            if (theme.photo.isNotBlank()) rows.add(rowAction(Lang.tr("Hapus foto"), pal.red) {
                if (theme.photo in created) { ThemeStore.deleteFile(this, theme.photo); created.remove(theme.photo) }
                theme.photo = ""; changed()
            })
            rows.add(rowSlider(Lang.tr("Gelapkan foto"), 0, 80, theme.dim, "%") { theme.dim = it; changed(false) })
            rows.add(rowSlider(Lang.tr("Buramkan foto"), 0, 100, theme.blur, "%") { theme.blur = it; changed(false); })
            rows.add(rowSlider(Lang.tr("Keburaman latar"), 20, 100, theme.bgAlpha, "%") { theme.bgAlpha = it; changed(false) })
        }
        panel.addView(card(*rows.toTypedArray()))
        if (theme.bgMode == 0) footer(Lang.tr("Memakai latar kaca bawaan keyboard. Warna tombol, aksesori, dan tepi tetap berlaku."))
        if (theme.bgMode == 2) footer(Lang.tr("Foto dipotong dari tengah mengikuti ukuran keyboard."))
        section(Lang.tr("Gaya cepat"))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12f), dp(12f), dp(12f), dp(12f)) }
        ThemePresets.NAMES.forEachIndexed { i, n ->
            chips.addView(TextView(this).apply {
                text = Lang.tr(n); textSize = 15f; setTextColor(pal.accent); typeface = Fonts.medium(context)
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                background = GradientDrawable().apply { setColor(if (pal.dark) 0xFF2C2C2E.toInt() else 0xFFEFEFF4.toInt()); cornerRadius = dp(20f).toFloat() }
                setOnClickListener { ThemePresets.apply(i, theme); if (theme.photo in created) { ThemeStore.deleteFile(this@ThemeEditorActivity, theme.photo); created.remove(theme.photo) }; theme.photo = ""; changed() }
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8f) })
        }
        panel.addView(card(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }))
    }

    private fun tabKeys() {
        section(Lang.tr("Bentuk tombol"))
        val shapeSel = when { theme.keyRadius <= 6 -> 0; theme.keyRadius <= 45 -> 1; else -> 2 }
        val shape = ArrayList<View>()
        shape.add(rowSegment(Lang.tr("Bentuk"), arrayOf(Lang.tr("Kotak"), Lang.tr("Membulat"), Lang.tr("Bulat penuh")), shapeSel) { i ->
            theme.keyRadius = when (i) { 0 -> 0; 1 -> 28; else -> 85 }; changed()
        })
        shape.add(rowSlider(Lang.tr("Kebulatan sudut"), 0, 100, theme.keyRadius, "") { theme.keyRadius = it; changed(false) })
        shape.add(rowSlider(Lang.tr("Jarak antar tombol"), 0, 30, theme.keyInset, "") { theme.keyInset = it; changed(false) })
        shape.add(rowSlider(Lang.tr("Garis tepi tombol"), 0, 4, theme.keyStroke, "") { theme.keyStroke = it; changed(false) })
        shape.add(rowColor(Lang.tr("Warna garis tombol"), { theme.keyStrokeColor }) { theme.keyStrokeColor = it })
        shape.add(rowSwitch(Lang.tr("Bayangan tombol"), theme.shadow) { theme.shadow = it; changed(false) })
        panel.addView(card(*shape.toTypedArray()))
        section(Lang.tr("Tombol"))
        panel.addView(card(
            rowColor(Lang.tr("Warna tombol"), { theme.keyColor }) { theme.keyColor = it },
            rowSlider(Lang.tr("Opasitas tombol"), 0, 100, theme.keyAlpha, "%") { theme.keyAlpha = it; changed(false) },
            rowColor(Lang.tr("Tombol fungsi"), { theme.funcColor }) { theme.funcColor = it }
        ))
        section(Lang.tr("Warna"))
        panel.addView(card(
            rowColor(Lang.tr("Warna teks"), { theme.textColor }) { theme.textColor = it },
            rowColor(Lang.tr("Warna aksen"), { theme.accent }) { theme.accent = it }
        ))
        footer(Lang.tr("Aksen dipakai untuk tombol enter dan shift aktif."))
    }

    private val emojis = listOf("🎀", "🌸", "🌷", "🌹", "🌺", "🌻", "⭐", "🌟", "✨", "💫", "🔥", "💖", "💗", "💝", "💎", "👑",
        "🦋", "🐱", "🐶", "🐰", "🐻", "🦊", "🐼", "🐧", "🦄", "🌈", "☁️", "🌙", "☀️", "❄️", "🍓", "🍒", "🍑", "🍰", "🧁", "🍩",
        "🍭", "🎧", "🎮", "🎵", "💌", "🔮", "🪐", "🍀", "🌿", "🌴", "🐚", "🦢", "🎈", "🎁", "🧸", "🛸", "👾", "👻", "🎃", "😈")

    private fun tabAccessories() {
        section(Lang.tr("Aksesori"))
        val rows = ArrayList<View>()
        theme.accs.forEachIndexed { i, a ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(52f)
                setPadding(dp(16f), dp(6f), dp(16f), dp(6f))
                if (i == selAcc) setBackgroundColor(if (pal.dark) 0x33FFFFFF else 0x14000000)
            }
            r.addView(TextView(this).apply { text = if (a.type == 0) a.value else "🖼"; textSize = 24f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40f), -2))
            r.addView(label(if (a.type == 0) Lang.tr("Emoji") else Lang.tr("Stiker foto")), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8f) })
            if (i == selAcc) r.addView(TextView(this).apply { text = "✓"; textSize = 18f; setTextColor(pal.accent) })
            r.setOnClickListener { selAcc = i; buildPanel(); overlay.invalidate() }
            rows.add(r)
        }
        rows.add(rowAction("+ " + Lang.tr("Tambah emoji"), pal.accent) { pickEmoji() })
        rows.add(rowAction("+ " + Lang.tr("Tambah stiker foto"), pal.accent) { pick(42) })
        panel.addView(card(*rows.toTypedArray()))
        footer(Lang.tr("Seret aksesori langsung di pratinjau untuk memindahkannya."))
        if (selAcc in theme.accs.indices) {
            val a = theme.accs[selAcc]
            section(Lang.tr("Atur aksesori"))
            panel.addView(card(
                rowSlider(Lang.tr("Ukuran"), 3, 45, (a.size * 100).toInt(), "%") { a.size = it / 100f; changed(false) },
                rowSlider(Lang.tr("Putar"), -180, 180, a.rot.toInt(), "°") { a.rot = it.toFloat(); changed(false) },
                rowSlider(Lang.tr("Opasitas"), 10, 100, (a.alpha * 100).toInt(), "%") { a.alpha = it / 100f; changed(false) },
                rowSwitch(Lang.tr("Di depan tombol"), a.front) { a.front = it; changed(false) },
                rowAction(Lang.tr("Hapus aksesori"), pal.red) {
                    if (a.type == 1 && a.value in created) { ThemeStore.deleteFile(this, a.value); created.remove(a.value) }
                    theme.accs.removeAt(selAcc); selAcc = -1; changed()
                }
            ))
        }
    }

    private fun addAcc(a: Acc) {
        theme.accs.add(a); selAcc = theme.accs.size - 1; changed()
    }

    private fun pickEmoji() {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var dlg: android.app.Dialog? = null
        emojis.chunked(6).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { e ->
                row.addView(TextView(this).apply {
                    text = e; textSize = 27f; gravity = Gravity.CENTER; setPadding(0, dp(7f), 0, dp(7f))
                    setOnClickListener {
                        val n = theme.accs.size
                        dlg?.dismiss()
                        addAcc(Acc(0, e, (0.14f + 0.17f * (n % 5)).coerceAtMost(0.9f), if (n % 2 == 0) 0.1f else 0.9f, 0.13f))
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            grid.addView(row)
        }
        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(grid) }
        dlg = IosDialog.alert(this, Lang.tr("Pilih emoji"), null, listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL)),
            FrameLayout(this).apply { addView(sc, FrameLayout.LayoutParams(-1, dp(260f))) })
    }

    private fun tabEdge() {
        section(Lang.tr("Tepi keyboard"))
        panel.addView(card(
            rowColor(Lang.tr("Warna tepi"), { theme.borderColor }) { theme.borderColor = it },
            rowSlider(Lang.tr("Tebal tepi"), 0, 8, theme.borderW, "") { theme.borderW = it; changed(false) }
        ))
        footer(Lang.tr("Garis menyala di sekeliling keyboard. Isi 0 untuk mematikan. Berlaku bila latar memakai warna atau foto."))
    }

    // ---------- gambar ----------
    private fun pick(code: Int) {
        try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), code) } catch (_: Exception) {}
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) return
        val u = data?.data ?: return
        if (req == 41) {
            val n = ThemeStore.importImage(this, u, 0)
            if (n == null) { Toast.makeText(this, Lang.tr("Foto tidak bisa dibaca"), Toast.LENGTH_SHORT).show(); return }
            if (theme.photo in created) ThemeStore.deleteFile(this, theme.photo)
            created.add(n); theme.photo = n; theme.bgMode = 2; changed()
        } else if (req == 42) {
            val n = ThemeStore.importImage(this, u, 1)
            if (n == null) { Toast.makeText(this, Lang.tr("Foto tidak bisa dibaca"), Toast.LENGTH_SHORT).show(); return }
            created.add(n)
            val k = theme.accs.size
            addAcc(Acc(1, n, (0.16f + 0.17f * (k % 5)).coerceAtMost(0.9f), if (k % 2 == 0) 0.1f else 0.9f, 0.2f))
        }
    }
}
