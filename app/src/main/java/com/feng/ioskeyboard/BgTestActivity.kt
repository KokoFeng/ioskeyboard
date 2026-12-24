package com.feng.ioskeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Tempat uji latar keyboard. Latar estetis (gradasi aurora/senja/samudra/permen atau foto sendiri) berada di belakang,
 * isi layar bisa digulir. Keyboard menumpang di atasnya (jendela tidak diubah ukurannya), jadi terlihat jelas
 * apakah latar keyboard tembus pandang dan terburamkan dengan rata sampai ke bar bawah.
 */
@Suppress("DEPRECATION")
class BgTestActivity : Activity() {
    private class Blob(val xf: Float, val yDp: Float, val rDp: Float, val color: Int)
    private class WallSet(val top: Int, val bottom: Int, val blobs: List<Blob>)

    private class WallView(ctx: Context) : View(ctx) {
        var preset = 0
            set(v) { field = v; invalidate() }
        var photo: Bitmap? = null
            set(v) { field = v; invalidate() }
        var offset = 0f
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val src = Rect(); private val dst = Rect()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val ph = photo
            if (ph != null) {
                val s = maxOf(w / ph.width, h / ph.height)
                val sw = w / s; val sh = h / s
                src.set(((ph.width - sw) / 2).toInt(), ((ph.height - sh) / 2).toInt(), ((ph.width + sw) / 2).toInt(), ((ph.height + sh) / 2).toInt())
                dst.set(0, 0, width, height)
                p.shader = null
                c.drawBitmap(ph, src, dst, p)
                return
            }
            val set = SETS[preset.coerceIn(0, SETS.size - 1)]
            p.shader = LinearGradient(0f, 0f, w * 0.35f, h, set.top, set.bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
            val d = resources.displayMetrics.density
            for (b in set.blobs) {
                val cx = b.xf * w; val cy = b.yDp * d - offset * 0.35f; val r = b.rDp * d
                if (cy + r < 0 || cy - r > h) continue
                p.shader = RadialGradient(cx, cy, r, b.color, b.color and 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, r, p)
            }
            p.shader = null
        }
    }

    /** Ubin foto hias: gradasi + lingkaran lembut + judul. */
    private class Tile(ctx: Context, c1: Int, c2: Int, private val name: String) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { cornerRadius = ctx.dp(22f) }
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            p.color = 0x33FFFFFF; c.drawCircle(w * 0.78f, h * 0.28f, h * 0.34f, p)
            p.color = 0x22FFFFFF; c.drawCircle(w * 0.25f, h * 0.85f, h * 0.42f, p)
            p.color = Color.WHITE; p.textSize = context.sp(17f); p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            c.drawText(name, context.dp(14f), h - context.dp(14f), p)
        }
    }

    private lateinit var wall: WallView
    private val pal = Palette(true)

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun frosted(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(0x70000000); cornerRadius = dp(24f).toFloat(); setStroke(1, 0x33FFFFFF) }
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
    }

    private fun tv(t: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); typeface = if (bold) Fonts.heavy(context) else Fonts.main(context)
    }

    private fun lp(top: Float = 0f) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false

        val pf = getSharedPreferences("kb", Context.MODE_PRIVATE)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        wall = WallView(this).apply { preset = pf.getInt("bgtest_preset", 0) }
        root.addView(wall, FrameLayout.LayoutParams(-1, -1))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), 0, dp(16f), dp(480f)) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(col, ViewGroup_LP)
            setOnScrollChangeListener { _, _, y, _, _ -> wall.offset = y.toFloat() }
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, i -> col.setPadding(dp(16f), i.systemWindowInsetTop, dp(16f), dp(480f)); i }

        // tombol kembali (kapsul kaca)
        col.addView(TextView(this).apply {
            text = "‹  " + Lang.tr("Kembali"); textSize = 16f; setTextColor(Color.WHITE); typeface = Fonts.medium(context)
            background = GradientDrawable().apply { setColor(0x59000000); cornerRadius = dp(20f).toFloat(); setStroke(1, 0x33FFFFFF) }
            setPadding(dp(16f), dp(8f), dp(18f), dp(8f))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10f) })

        col.addView(tv(Lang.tr("Uji latar keyboard"), 34f, Color.WHITE, true), lp(16f))
        val blur = Build.VERSION.SDK_INT >= 31 && (getSystemService(Context.WINDOW_SERVICE) as WindowManager).isCrossWindowBlurEnabled
        col.addView(tv(Lang.tr(when {
            blur || BlurCaptureService.running -> "Mode latar: blur sungguhan"
            Build.VERSION.SDK_INT >= 29 -> "Mode latar: kaca berkabut (tanpa blur asli)"
            else -> "Mode latar: kaca tipis (Android 9 ke bawah)"
        }), 14f, 0xCCFFFFFF.toInt()), lp(2f))

        // kolom ketik
        val fields = frosted()
        fun field(hint: String, type: Int) = EditText(this).apply {
            this.hint = hint; inputType = type; setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt()); textSize = 17f
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(14f).toFloat() }
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        fields.addView(field(Lang.tr("Ketik di sini…"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES), lp())
        fields.addView(field(Lang.tr("Angka"), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL), lp(10f))
        col.addView(fields, lp(18f))

        // pengaturan
        val set = frosted()
        val op = pf.getInt("bg_opacity", 100)
        val opLabel = tv(Lang.tr("Opasitas latar") + ": $op%", 15f)
        set.addView(opLabel)
        set.addView(IosSlider(this, pal, 30, 100, op) { v ->
            pf.edit().putInt("bg_opacity", v).apply(); opLabel.text = Lang.tr("Opasitas latar") + ": $v%"
        }, lp(2f))
        val bl = pf.getInt("bg_blur", 40)
        val blLabel = tv(Lang.tr("Kekuatan blur") + ": $bl%", 15f)
        set.addView(blLabel, lp(10f))
        set.addView(IosSlider(this, pal, 0, 100, bl) { v ->
            pf.edit().putInt("bg_blur", v).apply(); blLabel.text = Lang.tr("Kekuatan blur") + ": $v%"
        }, lp(2f))
        set.addView(tv(Lang.tr("Latar uji"), 15f), lp(10f))
        val seg = IosSegment(this, pal, arrayOf("Aurora", "Senja", "Samudra", "Permen"), pf.getInt("bgtest_preset", 0).coerceIn(0, 3)) { i ->
            pf.edit().putInt("bgtest_preset", i).apply(); wall.photo = null; wall.preset = i
        }
        set.addView(seg, lp(8f))
        set.addView(TextView(this).apply {
            text = Lang.tr("Pilih foto sendiri"); textSize = 16f; setTextColor(0xFF64B5FF.toInt()); typeface = Fonts.medium(context)
            setPadding(0, dp(14f), 0, dp(2f))
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 5) }
        })
        set.addView(tv(Lang.tr("Geser layar ke atas-bawah, lalu ketuk kolom: keyboard akan memburamkan apa pun di belakangnya."), 12.5f, 0xB3FFFFFF.toInt()), lp(8f))
        set.addView(tv(Lang.tr("Ketuk kolom lagi (atau tutup-buka keyboard) untuk menerapkan opasitas."), 12.5f, 0xB3FFFFFF.toInt()), lp(4f))
        col.addView(set, lp(14f))

        // galeri hias
        col.addView(tv(Lang.tr("Galeri"), 22f, Color.WHITE, true), lp(26f))
        val tiles = arrayOf(
            Triple(0xFFFF6B9D.toInt(), 0xFFFFB86C.toInt(), "Pagi"), Triple(0xFF7F5AF0.toInt(), 0xFF2CB1FF.toInt(), "Laut"),
            Triple(0xFF34D399.toInt(), 0xFF22D3EE.toInt(), "Hutan"), Triple(0xFFFF8A5B.toInt(), 0xFFE5398F.toInt(), "Senja"),
            Triple(0xFF4F46E5.toInt(), 0xFFC084FC.toInt(), "Bintang"), Triple(0xFFFDE68A.toInt(), 0xFFFB7185.toInt(), "Kota"))
        for (r in 0 until 3) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0..1) {
                val t = tiles[r * 2 + k]
                row.addView(Tile(this, t.first, t.second, t.third), LinearLayout.LayoutParams(0, dp(if (r == 1) 170f else 130f), 1f).apply {
                    if (k == 0) rightMargin = dp(5f) else leftMargin = dp(5f)
                })
            }
            col.addView(row, lp(10f))
        }

        // percakapan hias
        col.addView(tv(Lang.tr("Pesan"), 22f, Color.WHITE, true), lp(28f))
        fun bubble(t: String, mine: Boolean) = TextView(this).apply {
            text = t; textSize = 16f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(if (mine) 0xFF0A84FF.toInt() else 0xCC3A3A3C.toInt()); cornerRadius = dp(20f).toFloat() }
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f)); maxWidth = dp(260f)
        }
        val chat = listOf("Halo! 👋" to false, "Keyboard barunya sudah jadi?" to false, "Sudah, coba ketik di kolom atas" to true,
            "Wah halus banget, blur-nya pas sampai bawah" to false, "Mantap, desainnya iOS banget 😍" to true, "Setuju!" to false)
        for ((t, mine) in chat) col.addView(bubble(t, mine), LinearLayout.LayoutParams(-2, -2).apply {
            topMargin = dp(8f); gravity = if (mine) Gravity.END else Gravity.START
        })

        col.addView(tv("Aa", 96f, 0x55FFFFFF, true), lp(30f))
        EmojiText.hook(root)
        setContentView(root)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 5 && res == RESULT_OK) try {
            val uri = data?.data ?: return
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var ss = 1; while (o.outWidth / ss > 2200 || o.outHeight / ss > 2200) ss *= 2
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss }) }
            if (bmp != null) wall.photo = bmp
        } catch (_: Exception) {}
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.ios_in_left, R.anim.ios_out_right)
    }

    companion object {
        private val ViewGroup_LP = android.view.ViewGroup.LayoutParams(-1, -2)

        private fun b(x: Float, y: Float, r: Float, c: Long) = Blob(x, y, r, c.toInt())

        private val SETS = listOf(
            // Aurora
            WallSet(0xFF0B1026.toInt(), 0xFF1B1147.toInt(), listOf(
                b(0.1f, 80f, 260f, 0xCC7C3AED), b(0.95f, 220f, 300f, 0xB322D3EE), b(0.3f, 520f, 280f, 0xB3F472B6),
                b(0.9f, 760f, 320f, 0xB36366F1), b(0.1f, 1050f, 300f, 0xB334D399), b(0.8f, 1350f, 300f, 0xCCC084FC),
                b(0.2f, 1650f, 320f, 0xB322D3EE), b(0.9f, 1950f, 300f, 0xB3F472B6), b(0.3f, 2250f, 320f, 0xCC7C3AED))),
            // Senja
            WallSet(0xFF2A0A3A.toInt(), 0xFFFF6B6B.toInt(), listOf(
                b(0.9f, 60f, 280f, 0xCCFF9A3C), b(0.05f, 320f, 280f, 0xCCFF5E9C), b(0.8f, 640f, 300f, 0xB3FFD166),
                b(0.15f, 940f, 300f, 0xB38E54E9), b(0.9f, 1240f, 300f, 0xCCFF5E9C), b(0.1f, 1540f, 320f, 0xB3FF9A3C),
                b(0.8f, 1840f, 320f, 0xB3FFD166), b(0.2f, 2140f, 320f, 0xCCFF5E9C))),
            // Samudra
            WallSet(0xFF031B34.toInt(), 0xFF0A6C8F.toInt(), listOf(
                b(0.15f, 80f, 280f, 0xCC00C2FF), b(0.95f, 380f, 300f, 0xB32DE2C0), b(0.2f, 700f, 300f, 0xB33B6BFF),
                b(0.85f, 1000f, 320f, 0xB39AF0FF), b(0.1f, 1300f, 320f, 0xCC00C2FF), b(0.9f, 1600f, 320f, 0xB32DE2C0),
                b(0.2f, 1900f, 320f, 0xB33B6BFF), b(0.8f, 2200f, 320f, 0xCC00C2FF))),
            // Permen
            WallSet(0xFFFFE3F1.toInt(), 0xFFDDEBFF.toInt(), listOf(
                b(0.1f, 80f, 260f, 0xCCFFB3D9), b(0.9f, 340f, 300f, 0xCCB9C8FF), b(0.2f, 650f, 300f, 0xCCFFE9A8),
                b(0.85f, 950f, 320f, 0xCCB5F5E0), b(0.1f, 1250f, 320f, 0xCCFFB3D9), b(0.9f, 1550f, 320f, 0xCCB9C8FF),
                b(0.2f, 1850f, 320f, 0xCCFFE9A8), b(0.8f, 2150f, 320f, 0xCCB5F5E0))))
    }
}
