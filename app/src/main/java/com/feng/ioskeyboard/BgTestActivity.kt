package com.feng.ioskeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * Tempat uji latar keyboard: layar berisi gambar berwarna-warni. Keyboard menumpang di atas gambar
 * (jendela tidak diubah ukurannya), jadi terlihat apakah latar keyboard tembus pandang dan terburamkan.
 */
@Suppress("DEPRECATION")
class BgTestActivity : Activity() {
    private lateinit var img: ImageView

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        val pf = getSharedPreferences("kb", Context.MODE_PRIVATE)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(R.drawable.bg_test) }
        root.addView(img, FrameLayout.LayoutParams(-1, -1))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xB3000000.toInt()); cornerRadius = dp(20f).toFloat() }
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        fun tv(t: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = size; setTextColor(color) }
        card.addView(tv(Lang.tr("Uji latar keyboard"), 20f).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD })
        val blur = Build.VERSION.SDK_INT >= 31 && (getSystemService(Context.WINDOW_SERVICE) as WindowManager).isCrossWindowBlurEnabled
        card.addView(tv(Lang.tr(if (blur) "Blur di HP ini: aktif." else "Blur di HP ini: tidak tersedia, latar dibuat hampir pejal."), 13f, 0xFFB0B0B8.toInt()))
        fun field(hint: String, type: Int) = EditText(this).apply {
            this.hint = hint; inputType = type; setTextColor(Color.WHITE); setHintTextColor(0xFF9A9AA2.toInt()); textSize = 16f
            background = GradientDrawable().apply { setColor(0x40FFFFFF); cornerRadius = dp(12f).toFloat() }
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        card.addView(field(Lang.tr("Ketik di sini…"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
        card.addView(field(Lang.tr("Angka"), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })

        val op = pf.getInt("bg_opacity", 100)
        val opLabel = tv(Lang.tr("Opasitas latar") + ": $op%", 14f)
        card.addView(opLabel, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12f) })
        card.addView(SeekBar(this).apply {
            max = 70; progress = op - 30
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    pf.edit().putInt("bg_opacity", p + 30).apply()
                    opLabel.text = Lang.tr("Opasitas latar") + ": ${p + 30}%"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(-1, -2))
        card.addView(tv(Lang.tr("Ketuk kolom lagi (atau tutup-buka keyboard) untuk menerapkan opasitas."), 12f, 0xFFB0B0B8.toInt()))

        val pick = tv(Lang.tr("Pilih gambar sendiri"), 15f, 0xFF0A84FF.toInt()).apply {
            setPadding(0, dp(12f), 0, dp(4f))
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 5) }
        }
        card.addView(pick)
        root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(14f), dp(14f), dp(14f), 0) })
        root.setOnApplyWindowInsetsListener { _, i -> card.translationY = i.systemWindowInsetTop.toFloat(); i }
        setContentView(root)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 5 && res == RESULT_OK) try { img.setImageURI(data?.data) } catch (_: Exception) {}
    }
}
