package com.feng.ioskeyboard

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Popup bergaya iOS untuk seluruh aplikasi: alert di tengah (judul, pesan, tombol berjajar/bertumpuk)
 * dan action sheet dari bawah (daftar aksi + kartu Batal terpisah). Pengganti AlertDialog bawaan Android.
 */
object IosDialog {
    const val DEFAULT = 0     // biru
    const val BOLD = 1        // biru tebal (aksi utama)
    const val DESTRUCTIVE = 2 // merah
    const val CANCEL = 3      // biru tebal; di action sheet dipisah ke kartu sendiri

    /** @param closes false = popup tetap terbuka setelah ditekan (mis. validasi gagal); tutup sendiri lewat Dialog. */
    class Action(val title: String, val style: Int = DEFAULT, val closes: Boolean = true, val onTap: () -> Unit = {})

    private fun dp(a: Activity, v: Float) = (v * a.resources.displayMetrics.density).toInt()

    private fun newDialog(a: Activity, dim: Float): Dialog {
        val d = Dialog(a)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(dim)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        return d
    }

    private fun cardBg(a: Activity, pal: Palette, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (pal.dark) 0xF2262628.toInt() else 0xF2F8F8FA.toInt())
            cornerRadius = dp(a, radiusDp).toFloat()
        }

    private fun colorOf(pal: Palette, style: Int) = if (style == DESTRUCTIVE) pal.red else pal.accent

    private fun button(a: Activity, pal: Palette, act: Action, sizeSp: Float, heightDp: Float, d: Dialog): TextView = TextView(a).apply {
        text = act.title; textSize = sizeSp; gravity = Gravity.CENTER; maxLines = 2
        setTextColor(colorOf(pal, act.style))
        typeface = if (act.style == BOLD || act.style == CANCEL) Fonts.medium(a) else Fonts.main(a)
        minimumHeight = dp(a, heightDp)
        setPadding(dp(a, 12f), dp(a, 8f), dp(a, 12f), dp(a, 8f))
        val press = if (pal.dark) 0x33FFFFFF else 0x1F000000
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.setBackgroundColor(press)
                MotionEvent.ACTION_UP -> {
                    v.setBackgroundColor(Color.TRANSPARENT)
                    if (act.closes) d.dismiss()
                    act.onTap()
                }
                MotionEvent.ACTION_CANCEL -> v.setBackgroundColor(Color.TRANSPARENT)
            }
            true
        }
    }

    private fun hair(a: Activity, pal: Palette): View = View(a).apply { setBackgroundColor(if (pal.dark) 0x40FFFFFF else 0x33000000) }

    /** Alert di tengah layar. Dua aksi berjajar, tiga atau lebih bertumpuk. `content` = isian tambahan di bawah pesan. */
    fun alert(a: Activity, title: String, message: String?, actions: List<Action>, content: View? = null): Dialog {
        val pal = a.palette()
        val d = newDialog(a, 0.4f)
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(a, pal, 26f)
            clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 22f), dp(a, 24f), dp(a, 22f), dp(a, 20f))
        }
        head.addView(TextView(a).apply {
            text = title; textSize = 18f; gravity = Gravity.CENTER; setTextColor(pal.text); typeface = Fonts.heavy(a)
        }, LinearLayout.LayoutParams(-1, -2))
        if (!message.isNullOrEmpty()) head.addView(TextView(a).apply {
            text = message; textSize = 14f; gravity = Gravity.CENTER; setTextColor(pal.sub); setLineSpacing(0f, 1.06f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(a, 6f) })
        if (content != null) head.addView(content, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(a, 14f) })
        card.addView(head, LinearLayout.LayoutParams(-1, -2))
        if (actions.isNotEmpty()) {
            card.addView(hair(a, pal), LinearLayout.LayoutParams(-1, 1))
            if (actions.size == 2) {
                val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(button(a, pal, actions[0], 17f, 52f, d), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(hair(a, pal), LinearLayout.LayoutParams(1, -1))
                row.addView(button(a, pal, actions[1], 17f, 52f, d), LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(row, LinearLayout.LayoutParams(-1, -2))
            } else actions.forEachIndexed { i, ac ->
                if (i > 0) card.addView(hair(a, pal), LinearLayout.LayoutParams(-1, 1))
                card.addView(button(a, pal, ac, 17f, 52f, d), LinearLayout.LayoutParams(-1, -2))
            }
        }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        scroll.addView(card, FrameLayout.LayoutParams(-1, -2))
        EmojiText.hook(card)
        val wrap = FrameLayout(a)
        wrap.addView(scroll, FrameLayout.LayoutParams(dp(a, 310f), -2, Gravity.CENTER))
        d.setContentView(wrap)
        d.window?.setLayout(-1, -2)
        d.setCanceledOnTouchOutside(false)
        scroll.alpha = 0f; scroll.scaleX = 1.12f; scroll.scaleY = 1.12f
        d.show()
        scroll.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        return d
    }

    /** Action sheet dari bawah. Aksi bergaya CANCEL dipisah ke kartu sendiri di bawah daftar. */
    fun sheet(a: Activity, title: String?, message: String?, actions: List<Action>): Dialog {
        val pal = a.palette()
        val d = newDialog(a, 0.35f)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 10f), 0, dp(a, 10f), dp(a, 10f))
        }
        fun card() = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(a, pal, 22f)
            clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        val main = card()
        if (!title.isNullOrEmpty() || !message.isNullOrEmpty()) {
            val h = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(a, 18f), dp(a, 14f), dp(a, 18f), dp(a, 12f)) }
            if (!title.isNullOrEmpty()) h.addView(TextView(a).apply { text = title; textSize = 14f; gravity = Gravity.CENTER; setTextColor(pal.sub); typeface = Fonts.medium(a) })
            if (!message.isNullOrEmpty()) h.addView(TextView(a).apply { text = message; textSize = 13f; gravity = Gravity.CENTER; setTextColor(pal.sub) })
            main.addView(h, LinearLayout.LayoutParams(-1, -2))
        }
        val normal = actions.filter { it.style != CANCEL }
        val cancels = actions.filter { it.style == CANCEL }
        normal.forEachIndexed { i, ac ->
            if (i > 0 || main.childCount > 0) main.addView(hair(a, pal), LinearLayout.LayoutParams(-1, 1))
            main.addView(button(a, pal, ac, 20f, 58f, d), LinearLayout.LayoutParams(-1, -2))
        }
        if (main.childCount > 0) col.addView(main, LinearLayout.LayoutParams(-1, -2))
        if (cancels.isNotEmpty()) {
            val c2 = card()
            cancels.forEachIndexed { i, ac ->
                if (i > 0) c2.addView(hair(a, pal), LinearLayout.LayoutParams(-1, 1))
                c2.addView(button(a, pal, ac, 20f, 58f, d), LinearLayout.LayoutParams(-1, -2))
            }
            col.addView(c2, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(a, 8f) })
        }
        val scroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        scroll.addView(col, FrameLayout.LayoutParams(-1, -2))
        EmojiText.hook(col)
        d.setContentView(scroll)
        d.window?.apply { setGravity(Gravity.BOTTOM); setLayout(-1, -2) }
        d.setCanceledOnTouchOutside(true)
        scroll.alpha = 0f
        d.show()
        scroll.post {
            scroll.translationY = scroll.height.toFloat().coerceAtLeast(dp(a, 200f).toFloat()); scroll.alpha = 1f
            scroll.animate().translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
        return d
    }

    /** Kolom isian gaya iOS (kotak bulat berisi) untuk dipakai di dalam alert. */
    fun field(a: Activity, hint: String, text: String = "", lines: Int = 1, multiline: Boolean = false): android.widget.EditText {
        val pal = a.palette()
        return android.widget.EditText(a).apply {
            this.hint = hint; setText(text); setHintTextColor(pal.sub); setTextColor(pal.text); textSize = 16f
            if (multiline) {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = lines; gravity = Gravity.TOP or Gravity.START
            } else { setSingleLine(true) }
            background = GradientDrawable().apply { setColor(if (pal.dark) 0xFF3A3A3C.toInt() else 0xFFE9E9EC.toInt()); cornerRadius = dp(a, 12f).toFloat() }
            setPadding(dp(a, 14f), dp(a, 11f), dp(a, 14f), dp(a, 11f))
        }
    }

    /** Teks galat kecil berwarna merah (disembunyikan sampai dibutuhkan). */
    fun errorText(a: Activity): TextView = TextView(a).apply {
        textSize = 13f; setTextColor(a.palette().red); visibility = View.GONE; gravity = Gravity.CENTER
        setPadding(0, dp(a, 8f), 0, 0)
    }
}
