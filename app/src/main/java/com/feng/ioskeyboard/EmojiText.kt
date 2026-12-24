package com.feng.ioskeyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.MetricAffectingSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.io.File
import java.util.WeakHashMap

/** Font emoji iOS (Apple Color Emoji) untuk seluruh aplikasi, bukan hanya panel emoji di keyboard. */
object EmojiFont {
    private const val FONT = "AppleColorEmoji.ttf"
    @Volatile private var tf: Typeface? = null
    @Volatile private var copying = false

    /** Font emoji iOS; null bila berkasnya belum siap (disalin di latar belakang, dipakai di layar berikutnya). */
    fun face(c: Context): Typeface? {
        tf?.let { return it }
        val app = c.applicationContext
        val f = File(app.filesDir, FONT)
        if (f.exists() && f.length() > 1_000_000) {
            return try { Typeface.createFromFile(f).also { tf = it } } catch (_: Throwable) { null }
        }
        if (!copying) {
            copying = true
            Thread {
                try {
                    val tmp = File(app.filesDir, "$FONT.tmp")
                    app.assets.open(FONT).use { i -> tmp.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                    tmp.renameTo(f)
                } catch (_: Throwable) {}
                copying = false
            }.start()
        }
        return null
    }
}

/** Span yang memaksa potongan teks emoji memakai font emoji iOS. */
class EmojiFaceSpan(private val tf: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(tp: TextPaint) { tp.typeface = tf }
    override fun updateMeasureState(tp: TextPaint) { tp.typeface = tf }
}

object EmojiText {
    private val hooked = WeakHashMap<TextView, Boolean>()

    private fun isJoiner(cp: Int) = cp == 0x200D || cp == 0xFE0F || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F

    private fun isBase(cp: Int, next: Int): Boolean {
        if (cp in 0x1F000..0x1FAFF) return true
        if (cp in 0x2600..0x27BF) return true
        if (cp == 0x231A || cp == 0x231B || cp == 0x2328 || cp == 0x23CF || cp in 0x23E9..0x23F3 || cp in 0x23F8..0x23FA) return true
        if (cp == 0x2B50 || cp == 0x2B55 || cp == 0x2B1B || cp == 0x2B1C || cp in 0x2B05..0x2B07) return true
        // simbol yang aslinya teks: baru dianggap emoji bila diikuti penanda emoji (FE0F)
        val textDefault = cp == 0xA9 || cp == 0xAE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139 ||
            cp in 0x2194..0x2199 || cp == 0x21A9 || cp == 0x21AA || cp == 0x24C2 || cp == 0x25AA || cp == 0x25AB ||
            cp == 0x25B6 || cp == 0x25C0 || cp in 0x25FB..0x25FE || cp == 0x2934 || cp == 0x2935 ||
            cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
        return textDefault && next == 0xFE0F
    }

    /** Cek cepat: adakah karakter yang mungkin emoji. */
    fun mayHaveEmoji(s: CharSequence): Boolean {
        for (ch in s) if (ch.isSurrogate() || ch.code in 0x2000..0x3300 || ch == '\u00A9' || ch == '\u00AE' || ch == '\u20E3') return true
        return false
    }

    /** Rentang [mulai, akhir) potongan emoji (termasuk urutan ZWJ, warna kulit, bendera, keycap). */
    fun ranges(s: CharSequence): List<IntArray> {
        val out = ArrayList<IntArray>()
        if (!mayHaveEmoji(s)) return out
        val n = s.length
        var i = 0
        while (i < n) {
            val cp = Character.codePointAt(s, i)
            val cl = Character.charCount(cp)
            var j = i + cl
            val next = if (j < n) Character.codePointAt(s, j) else 0
            val keycap = (cp in 0x30..0x39 || cp == 0x23 || cp == 0x2A) &&
                (next == 0x20E3 || (next == 0xFE0F && j + 1 < n && Character.codePointAt(s, j + 1) == 0x20E3))
            if (!keycap && !isBase(cp, next)) { i += cl; continue }
            while (j < n) {
                val c2 = Character.codePointAt(s, j)
                if (isJoiner(c2)) {
                    j += Character.charCount(c2)
                    if (c2 == 0x200D && j < n) j += Character.charCount(Character.codePointAt(s, j))
                } else if (cp in 0x1F1E6..0x1F1FF && c2 in 0x1F1E6..0x1F1FF && j == i + cl) {
                    j += Character.charCount(c2)   // bendera = dua huruf wilayah
                } else break
            }
            val last = out.lastOrNull()
            if (last != null && last[1] == i) last[1] = j else out.add(intArrayOf(i, j))
            i = j
        }
        return out
    }

    private fun apply(c: Context, e: Editable) {
        val face = EmojiFont.face(c) ?: return
        for (old in e.getSpans(0, e.length, EmojiFaceSpan::class.java)) e.removeSpan(old)
        for (r in ranges(e)) e.setSpan(EmojiFaceSpan(face), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Membuat semua emoji pada TextView/EditText ini tampil dengan font emoji iOS, juga saat teksnya berubah atau diketik. */
    fun attach(tv: TextView) {
        if (hooked.containsKey(tv)) return
        hooked[tv] = true
        tv.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) { if (e != null) apply(tv.context, e) }
        })
        val t = tv.text
        if (t != null && t.isNotEmpty() && mayHaveEmoji(t)) {
            val ed = tv.editableText
            if (ed != null) apply(tv.context, ed) else tv.text = t   // setText memicu watcher dan membuat teks bisa diberi span
        }
    }

    /** Memasang [attach] pada semua TextView/EditText di dalam [root]. */
    fun hook(root: View) {
        if (root is TextView) attach(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) hook(root.getChildAt(i))
    }

    // ---------- teks di kanvas (stiker, nama di spasi) ----------
    private fun segments(text: String): List<Pair<String, Boolean>> {
        val rs = ranges(text)
        if (rs.isEmpty()) return listOf(text to false)
        val out = ArrayList<Pair<String, Boolean>>()
        var p = 0
        for (r in rs) {
            if (r[0] > p) out.add(text.substring(p, r[0]) to false)
            out.add(text.substring(r[0], r[1]) to true)
            p = r[1]
        }
        if (p < text.length) out.add(text.substring(p) to false)
        return out
    }

    /** Lebar teks dengan emoji memakai font emoji iOS. */
    fun measure(text: String, paint: Paint, emoji: Typeface?): Float {
        if (emoji == null || !mayHaveEmoji(text)) return paint.measureText(text)
        val base = paint.typeface
        var w = 0f
        for ((s, isE) in segments(text)) { paint.typeface = if (isE) emoji else base; w += paint.measureText(s) }
        paint.typeface = base
        return w
    }

    /** Menggambar teks; bagian emoji memakai font emoji iOS. Rata kiri/tengah/kanan mengikuti paint.textAlign. */
    fun drawText(c: Canvas, text: String, x: Float, y: Float, paint: Paint, emoji: Typeface?) {
        if (emoji == null || !mayHaveEmoji(text)) { c.drawText(text, x, y, paint); return }
        val segs = segments(text)
        if (segs.none { it.second }) { c.drawText(text, x, y, paint); return }
        val base = paint.typeface; val align = paint.textAlign
        paint.textAlign = Paint.Align.LEFT
        val ws = FloatArray(segs.size)
        var total = 0f
        segs.forEachIndexed { i, s -> paint.typeface = if (s.second) emoji else base; ws[i] = paint.measureText(s.first); total += ws[i] }
        var cx = when (align) { Paint.Align.CENTER -> x - total / 2f; Paint.Align.RIGHT -> x - total; else -> x }
        segs.forEachIndexed { i, s -> paint.typeface = if (s.second) emoji else base; c.drawText(s.first, cx, y, paint); cx += ws[i] }
        paint.typeface = base; paint.textAlign = align
    }
}
