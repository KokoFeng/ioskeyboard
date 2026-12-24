package com.feng.ioskeyboard

import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Layar akun ala lembar "Apple Account Password": buat akun (nama pengguna + satu pertanyaan keamanan,
 * lalu password), masuk, dan lupa password (jawab pertanyaan keamanan, lalu buat password baru).
 */
@Suppress("DEPRECATION")
class AccountActivity : Activity() {
    private enum class Mode { CREATE1, CREATE2, LOGIN, FORGOT, RESET }

    private var mode = Mode.LOGIN
    private lateinit var pal: Palette
    private var blocked = false
    private var cUser = ""
    private var cQ = ""
    private var cA = ""
    private var pendingAvatar: android.graphics.Bitmap? = null
    private var restoreBytes: ByteArray? = null

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    /** Ikon mata: terbuka = teks terlihat, bergaris = teks disembunyikan. */
    private class EyeView(c: android.content.Context, private val color: Int) : View(c) {
        var showing = false
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val path = android.graphics.Path()
        override fun onDraw(c: Canvas) {
            val d = resources.displayMetrics.density
            p.color = color; p.strokeWidth = 2f * d; p.style = Paint.Style.STROKE
            val cx = width / 2f; val cy = height / 2f; val hw = 11f * d; val hh = 7.5f * d
            path.reset(); path.moveTo(cx - hw, cy)
            path.quadTo(cx, cy - hh * 1.9f, cx + hw, cy); path.quadTo(cx, cy + hh * 1.9f, cx - hw, cy)
            c.drawPath(path, p)
            p.style = Paint.Style.FILL; c.drawCircle(cx, cy, 3f * d, p); p.style = Paint.Style.STROKE
            if (!showing) c.drawLine(cx - 9f * d, cy + 9f * d, cx + 9f * d, cy - 9f * d, p)
        }
    }

    /** Membungkus kolom isian dengan ikon mata di kanan untuk melihat atau menyembunyikan isinya. */
    private fun eye(et: EditText, masked: Boolean): View {
        var hidden = masked
        val ev = EyeView(this, pal.sub).apply { showing = !masked }
        et.setPadding(dp(18f), dp(17f), 0, dp(17f))
        fun refresh() {
            val sel = et.selectionEnd
            et.inputType = InputType.TYPE_CLASS_TEXT or
                (if (hidden) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
            et.typeface = Fonts.main(this)
            et.setSelection(sel.coerceIn(0, et.text.length))
            ev.showing = !hidden
        }
        ev.setOnClickListener { hidden = !hidden; refresh() }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(ev, LinearLayout.LayoutParams(dp(52f), dp(52f)))
        return row
    }

    /** Ikon bulat biru dengan huruf i. */
    private class InfoIcon(c: android.content.Context, private val color: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(20f).toInt(), context.dp(20f).toInt())
        override fun onDraw(c: Canvas) {
            val r = width / 2f
            p.color = color; c.drawCircle(r, r, r, p)
            p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = height * 0.68f
            c.drawText("i", r, r + p.textSize * 0.35f, p)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        if (Guard.blockIfTampered(this)) { blocked = true; return }
        pal = palette()
        mode = if (Account.exists(this)) Mode.LOGIN else Mode.CREATE1
        render()
    }

    private fun backdrop() = if (pal.dark) 0xFF111113.toInt() else 0xFF8E8E93.toInt()

    private fun render() {
        window.statusBarColor = backdrop()
        window.navigationBarColor = pal.card
        applySystemBars(pal)
        window.statusBarColor = backdrop(); window.navigationBarColor = pal.card
        val root = FrameLayout(this).apply { setBackgroundColor(backdrop()) }
        val r = dp(38f).toFloat()
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(pal.card); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            setPadding(dp(28f), dp(34f), dp(28f), dp(24f))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false
            addView(sheet, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { topMargin = dp(64f) })
        root.setOnApplyWindowInsetsListener { v, i ->
            v.setPadding(0, i.systemWindowInsetTop, 0, 0)
            sheet.setPadding(dp(28f), dp(34f), dp(28f), dp(24f) + i.systemWindowInsetBottom); i
        }
        when (mode) {
            Mode.CREATE1 -> createStep1(sheet)
            Mode.CREATE2 -> createStep2(sheet)
            Mode.LOGIN -> login(sheet)
            Mode.FORGOT -> forgot(sheet)
            Mode.RESET -> reset(sheet)
        }
        if (Lang.rtl) root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        EmojiText.hook(root)
        setContentView(root)
    }

    // ---------- komponen ----------
    private fun titleView(t: String, sub: String?, subBold: Boolean = false): List<View> {
        val l = ArrayList<View>()
        l.add(TextView(this).apply { text = t; textSize = 25f; setTextColor(pal.text); typeface = Fonts.heavy(context) })
        if (sub != null) l.add(TextView(this).apply {
            text = sub; textSize = 17f; setTextColor(pal.sub); typeface = Fonts.main(context); setLineSpacing(0f, 1.08f)
            setPadding(0, dp(6f), 0, 0)
        })
        return l
    }

    /** Foto profil bulat di tengah lembar (ketuk untuk memilih bila pickable). */
    private fun addAvatar(sheet: LinearLayout, sizeDp: Float, bmp: android.graphics.Bitmap?, pickable: Boolean) {
        val iv = Avatar.view(this, sizeDp)
        Avatar.show(iv, bmp)
        if (pickable) iv.setOnClickListener { Avatar.pick(this, 21) }
        sheet.addView(iv, LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        if (pickable) sheet.addView(TextView(this).apply {
            text = Lang.tr(if (bmp == null) "Tambah foto" else "Ubah foto"); textSize = 15f; setTextColor(pal.accent)
            gravity = Gravity.CENTER; setPadding(0, dp(8f), 0, dp(14f))
            setOnClickListener { Avatar.pick(this@AccountActivity, 21) }
        }, LinearLayout.LayoutParams(-1, -2))
        else sheet.addView(View(this), LinearLayout.LayoutParams(-1, dp(14f)))
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 62 && res == RESULT_OK) {
            val u = data?.data ?: return
            val b = try { contentResolver.openInputStream(u)?.use { it.readBytes() } } catch (_: Exception) { null }
            if (b == null || b.size > 150_000_000) { android.widget.Toast.makeText(this, Lang.tr("Berkas cadangan tidak bisa dibaca."), android.widget.Toast.LENGTH_LONG).show(); return }
            restoreBytes = b
            askRestorePassword()
            return
        }
        if (req == 21 && res == RESULT_OK) {
            val u = data?.data ?: return
            val b = Avatar.decodeSquare(this, u)
            if (b != null) { pendingAvatar = b; render() }
        }
    }

    /** Tautan "Pulihkan dari cadangan": memulihkan tema, snippet, pengaturan, dan akun dari berkas cadangan. */
    private fun restoreLink(): View = TextView(this).apply {
        text = Lang.tr("Pulihkan dari cadangan"); textSize = 17f; setTextColor(pal.accent)
        setPadding(dp(4f), dp(18f), dp(4f), dp(4f))
        setOnClickListener {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 62) } catch (_: Exception) {}
        }
    }

    private fun askRestorePassword() {
        val f = IosDialog.field(this, Lang.tr("Password"))
        f.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val err = IosDialog.errorText(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(f); addView(err) }
        var dlg: android.app.Dialog? = null
        dlg = IosDialog.alert(this, Lang.tr("Pulihkan cadangan"),
            Lang.tr("Masukkan password akun yang dipakai saat membuat cadangan. Tema, snippet, pengaturan, foto profil, dan akun di HP ini akan diganti dengan isi cadangan."),
            listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL) { restoreBytes = null },
                IosDialog.Action(Lang.tr("Pulihkan"), IosDialog.BOLD, false) {
                    val b = restoreBytes
                    if (b != null && Backup.restore(this, b, f.text.toString())) { dlg?.dismiss(); restoreBytes = null; goMain() }
                    else { err.text = Lang.tr("Password salah atau berkas cadangan rusak."); err.visibility = View.VISIBLE }
                }), box)
    }

    private fun addHeader(sheet: LinearLayout, t: String, sub: String?) {
        titleView(t, sub).forEach { sheet.addView(it, LinearLayout.LayoutParams(-1, -2)) }
    }

    private fun group(vararg rows: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(if (pal.dark) 0xFF2C2C2E.toInt() else 0xFFF2F2F7.toInt()); cornerRadius = dp(22f).toFloat() }
        clipToOutline = true
        rows.forEachIndexed { i, v ->
            if (i > 0) addView(View(context).apply { setBackgroundColor(pal.sep) }, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(18f); rightMargin = dp(18f) })
            addView(v, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun input(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText = EditText(this).apply {
        this.hint = hint; setText(value); inputType = type; setSingleLine(true)
        setHintTextColor(pal.sub); setTextColor(pal.text); textSize = 17f; typeface = Fonts.main(context)
        background = null; setPadding(dp(18f), dp(17f), dp(18f), dp(17f))
    }

    private fun pw(hint: String) = input(hint, "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

    private fun errView(): TextView = TextView(this).apply {
        textSize = 14f; setTextColor(pal.red); visibility = View.GONE; setPadding(dp(6f), dp(10f), dp(6f), 0)
    }

    private fun showErr(e: TextView, g: View, msg: String) {
        e.text = msg; e.visibility = View.VISIBLE
        ObjectAnimator.ofFloat(g, "translationX", 0f, -dp(14f).toFloat(), dp(14f).toFloat(), -dp(10f).toFloat(), dp(10f).toFloat(), -dp(5f).toFloat(), dp(5f).toFloat(), 0f)
            .setDuration(380).start()
    }

    private fun pill(t: String, primary: Boolean, action: () -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 17f; gravity = Gravity.CENTER; typeface = Fonts.medium(context)
        setTextColor(if (primary) Color.WHITE else pal.text)
        background = GradientDrawable().apply {
            setColor(if (primary) pal.accent else (if (pal.dark) 0xFF2C2C2E.toInt() else 0xFFF2F2F7.toInt()))
            cornerRadius = dp(30f).toFloat()
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.alpha = 0.65f
                MotionEvent.ACTION_UP -> { v.alpha = 1f; action() }
                MotionEvent.ACTION_CANCEL -> v.alpha = 1f
            }
            true
        }
    }

    private fun addButtons(sheet: LinearLayout, main: String, mainAction: () -> Unit, cancel: String, cancelAction: () -> Unit) {
        sheet.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f)) // dorong tombol ke bawah
        sheet.addView(pill(main, true, mainAction), LinearLayout.LayoutParams(-1, dp(58f)).apply { topMargin = dp(26f) })
        sheet.addView(pill(cancel, false, cancelAction), LinearLayout.LayoutParams(-1, dp(58f)).apply { topMargin = dp(12f) })
    }

    private fun goMain() {
        Account.unlocked = true
        startActivity(Intent(this, SetupActivity::class.java))
        finish()
    }

    private fun lockMsg() = Lang.tr("Terlalu banyak percobaan. Coba lagi dalam %d detik.").format(Account.lockLeft())

    // ---------- buat akun ----------
    private val presetQ = arrayOf(
        "Siapa nama hewan peliharaan pertamamu?", "Di kota mana kamu dilahirkan?", "Siapa nama sahabat masa kecilmu?",
        "Apa nama sekolah dasarmu?", "Apa makanan favoritmu?")

    private fun createStep1(sheet: LinearLayout) {
        addAvatar(sheet, 84f, pendingAvatar, true)
        addHeader(sheet, Lang.tr("Buat Akun KeyOS"),
            Lang.tr("Pilih nama pengguna dan satu pertanyaan keamanan. Pertanyaan ini akan ditanyakan jika kamu lupa password."))
        val user = input(Lang.tr("Nama pengguna"), cUser)
        val qRow = TextView(this).apply {
            text = if (cQ.isEmpty()) Lang.tr("Pilih pertanyaan keamanan") else cQ
            textSize = 17f; setTextColor(if (cQ.isEmpty()) pal.sub else pal.text); typeface = Fonts.main(context)
            setPadding(dp(18f), dp(17f), dp(18f), dp(17f))
        }
        qRow.setOnClickListener {
            cUser = user.text.toString()
            val acts = ArrayList<IosDialog.Action>()
            for (q in presetQ) { val t = Lang.tr(q); acts.add(IosDialog.Action(t) { cQ = t; render() }) }
            acts.add(IosDialog.Action(Lang.tr("Tulis pertanyaan sendiri…")) { askCustomQuestion() })
            acts.add(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL))
            IosDialog.sheet(this, Lang.tr("Pertanyaan keamanan"), null, acts)
        }
        val ans = input(Lang.tr("Jawaban"), cA)
        val g = group(eye(user, false), qRow, ans)
        sheet.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26f) })
        val err = errView(); sheet.addView(err)
        sheet.addView(restoreLink(), LinearLayout.LayoutParams(-2, -2))
        addButtons(sheet, Lang.tr("Lanjut"), {
            val u = user.text.toString().trim(); val a = ans.text.toString().trim()
            cUser = u; cA = a
            when {
                u.length < 3 -> showErr(err, g, Lang.tr("Nama pengguna minimal 3 karakter."))
                cQ.isBlank() -> showErr(err, g, Lang.tr("Pilih atau tulis satu pertanyaan keamanan."))
                a.isEmpty() -> showErr(err, g, Lang.tr("Jawab pertanyaan keamanan dulu."))
                else -> { mode = Mode.CREATE2; render() }
            }
        }, Lang.tr("Batal")) { finishAffinity() }
    }

    private fun askCustomQuestion() {
        val et = IosDialog.field(this, Lang.tr("Pertanyaanmu"), cQ)
        IosDialog.alert(this, Lang.tr("Pertanyaan sendiri"), null, listOf(
            IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
            IosDialog.Action("OK", IosDialog.BOLD) { cQ = et.text.toString().trim(); render() }), et)
    }

    private fun createStep2(sheet: LinearLayout) {
        addHeader(sheet, Lang.tr("Buat Password"), Lang.tr("Password minimal 6 karakter."))
        val p1 = pw(Lang.tr("Password")); val p2 = pw(Lang.tr("Ulangi password"))
        val g = group(eye(p1, true), eye(p2, true))
        sheet.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26f) })
        val err = errView(); sheet.addView(err)
        addButtons(sheet, Lang.tr("Buat Akun"), {
            val a = p1.text.toString(); val b = p2.text.toString()
            when {
                a.length < 6 -> showErr(err, g, Lang.tr("Password minimal 6 karakter."))
                a != b -> showErr(err, g, Lang.tr("Kedua password tidak sama."))
                else -> { Account.create(this, cUser, cQ, cA, a); pendingAvatar?.let { Avatar.saveBitmap(this, it) }; goMain() }
            }
        }, Lang.tr("Kembali")) { mode = Mode.CREATE1; render() }
    }

    // ---------- masuk ----------
    private fun login(sheet: LinearLayout) {
        if (Avatar.exists(this)) addAvatar(sheet, 76f, Avatar.load(this), false)
        addHeader(sheet, Lang.tr("Password Akun KeyOS"), Lang.tr("Masukkan password akun KeyOS untuk melanjutkan."))
        val user = input(Lang.tr("Nama pengguna"), Account.username(this))
        val pass = pw(Lang.tr("Password"))
        val g = group(eye(user, false), eye(pass, true))
        sheet.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26f) })
        val err = errView(); sheet.addView(err)
        val forgot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(18f), dp(4f), dp(4f))
            addView(InfoIcon(context, pal.accent))
            addView(TextView(context).apply { text = Lang.tr("Lupa Password"); textSize = 17f; setTextColor(pal.accent); setPadding(dp(10f), 0, 0, 0) })
            setOnClickListener { mode = Mode.FORGOT; render() }
        }
        sheet.addView(forgot, LinearLayout.LayoutParams(-2, -2))
        sheet.addView(restoreLink(), LinearLayout.LayoutParams(-2, -2))
        addButtons(sheet, Lang.tr("Masuk"), {
            if (Account.lockLeft() > 0) showErr(err, g, lockMsg())
            else if (Account.checkPassword(this, user.text.toString(), pass.text.toString())) goMain()
            else showErr(err, g, if (Account.lockLeft() > 0) lockMsg() else Lang.tr("Nama pengguna atau password salah."))
        }, Lang.tr("Batal")) { finishAffinity() }
    }

    // ---------- lupa password ----------
    private fun forgot(sheet: LinearLayout) {
        addHeader(sheet, Lang.tr("Lupa Password"), Lang.tr("Jawab pertanyaan keamanan yang kamu buat saat membuat akun."))
        sheet.addView(TextView(this).apply {
            text = Account.question(context); textSize = 19f; setTextColor(pal.text); typeface = Fonts.medium(context)
            setPadding(dp(2f), dp(22f), dp(2f), 0)
        })
        val ans = input(Lang.tr("Jawaban"))
        val g = group(ans)
        sheet.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })
        val err = errView(); sheet.addView(err)
        addButtons(sheet, Lang.tr("Lanjut"), {
            if (Account.lockLeft() > 0) showErr(err, g, lockMsg())
            else if (Account.checkAnswer(this, ans.text.toString())) { mode = Mode.RESET; render() }
            else showErr(err, g, if (Account.lockLeft() > 0) lockMsg() else Lang.tr("Jawaban salah."))
        }, Lang.tr("Kembali")) { mode = Mode.LOGIN; render() }
    }

    private fun reset(sheet: LinearLayout) {
        addHeader(sheet, Lang.tr("Password Baru"), Lang.tr("Buat password baru, minimal 6 karakter."))
        val p1 = pw(Lang.tr("Password baru")); val p2 = pw(Lang.tr("Ulangi password"))
        val g = group(eye(p1, true), eye(p2, true))
        sheet.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26f) })
        val err = errView(); sheet.addView(err)
        addButtons(sheet, Lang.tr("Simpan"), {
            val a = p1.text.toString(); val b = p2.text.toString()
            when {
                a.length < 6 -> showErr(err, g, Lang.tr("Password minimal 6 karakter."))
                a != b -> showErr(err, g, Lang.tr("Kedua password tidak sama."))
                else -> { Account.setPassword(this, a); goMain() }
            }
        }, Lang.tr("Batal")) { mode = Mode.LOGIN; render() }
    }

    override fun onBackPressed() {
        when (mode) {
            Mode.CREATE2 -> { mode = Mode.CREATE1; render() }
            Mode.FORGOT, Mode.RESET -> { mode = Mode.LOGIN; render() }
            else -> finishAffinity()
        }
    }
}
