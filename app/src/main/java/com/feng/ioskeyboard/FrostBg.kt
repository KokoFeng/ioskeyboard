package com.feng.ioskeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

private fun rimColor(light: Boolean) = if (light) 0x1A000000 else 0x40FFFFFF

private fun drawRim(c: Canvas, p: Paint, rf: RectF, rf2: RectF, r: Float, d: Float, light: Boolean, a: Int) {
    val sw = 1.2f * d
    rf2.set(rf.left + sw / 2, rf.top + sw / 2, rf.right - sw / 2, rf.bottom + r)
    p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = sw
    p.color = rimColor(light)
    p.alpha = Color.alpha(rimColor(light)) * a / 255
    c.drawRoundRect(rf2, r - sw / 2, r - sw / 2, p)
    p.style = Paint.Style.FILL
}

/**
 * Latar kaca gelap tembus pandang untuk HP tanpa blur jendela: warna dasar kaca + tepi atas tipis (tanpa hiasan lain).
 * BUKAN blur isi layar. "Kekuatan blur" hanya menebalkan kabut sehingga detail di belakang keyboard tersamar.
 */
class FrostBg(private val ctx: Context, private val rgb: Int, private val baseAlpha: Float,
              private val opacity: Int, private val frost: Int, private val light: Boolean) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rf = RectF()
    private val rf2 = RectF()
    private var a = 255

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val d = ctx.resources.displayMetrics.density
        val r = 40f * d
        val f = frost.coerceIn(0, 100) / 100f
        var eff = baseAlpha * opacity.coerceIn(0, 100) / 100f
        eff += (1f - eff) * 0.85f * f
        eff = eff.coerceIn(0f, 1f)
        rf.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset(); path.addRoundRect(rf, r, r, Path.Direction.CW)
        c.save(); c.clipPath(path)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = (rgb and 0x00FFFFFF) or (((eff * 255f).toInt() * a / 255).coerceIn(0, 255) shl 24)
        c.drawRect(rf, p)
        c.restore()
        drawRim(c, p, rf, rf2, r, d, light, a)
    }

    override fun setAlpha(alpha: Int) { a = alpha }
    override fun getAlpha(): Int = a
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Latar dengan blur sungguhan dari gambar layar kecil (lihat BlurCaptureService): gambar diburamkan kuat lalu
 * dilapisi warna kaca gelap, sama seperti keyboard di HP yang punya blur jendela.
 */
class BlurBg(private val ctx: Context, frame: Bitmap, private val rgb: Int, private val tintAlpha: Float,
             strength: Int, private val extraBottom: Int, private val screenH: Int, private val light: Boolean) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rf = RectF()
    private val rf2 = RectF()
    private val src = Rect()
    private var a = 255
    private val blurred: Bitmap = boxBlur(frame, 1 + strength.coerceIn(0, 100) * 5 / 100)

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val d = ctx.resources.displayMetrics.density
        val r = 40f * d
        rf.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset(); path.addRoundRect(rf, r, r, Path.Direction.CW)
        val windowH = (b.height() - extraBottom).coerceAtLeast(1)
        val topFrac = (1f - windowH.toFloat() / screenH.coerceAtLeast(1)).coerceIn(0f, 0.95f)
        src.set(0, (topFrac * blurred.height).toInt(), blurred.width, blurred.height)
        c.save(); c.clipPath(path)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = Color.WHITE; p.alpha = a
        c.drawBitmap(blurred, src, rf, p)
        p.color = (rgb and 0x00FFFFFF) or (((tintAlpha.coerceIn(0f, 1f) * 255f).toInt() * a / 255).coerceIn(0, 255) shl 24)
        c.drawRect(rf, p)
        c.restore()
        drawRim(c, p, rf, rf2, r, d, light, a)
    }

    override fun setAlpha(alpha: Int) { a = alpha }
    override fun getAlpha(): Int = a
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** Blur kotak 3 kali (hampir sama dengan gaussian) pada gambar kecil, jadi sangat murah. */
        fun boxBlur(srcBmp: Bitmap, r: Int): Bitmap {
            val w = srcBmp.width; val h = srcBmp.height
            var x = IntArray(w * h); srcBmp.getPixels(x, 0, w, 0, 0, w, h)
            var y = IntArray(w * h)
            repeat(3) { pass(x, y, w, h, r, true); pass(y, x, w, h, r, false) }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(x, 0, w, 0, 0, w, h)
            return out
        }

        private fun pass(s: IntArray, t: IntArray, w: Int, h: Int, r: Int, horiz: Boolean) {
            val lines = if (horiz) h else w
            val len = if (horiz) w else h
            val div = 2 * r + 1
            for (l in 0 until lines) {
                fun at(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (horiz) s[l * w + k] else s[k * w + l] }
                var sr = 0; var sg = 0; var sb = 0
                for (i in -r..r) { val p = at(i); sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255 }
                for (i in 0 until len) {
                    val v = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                    if (horiz) t[l * w + i] = v else t[i * w + l] = v
                    val add = at(i + r + 1); val rem = at(i - r)
                    sr += ((add shr 16) and 255) - ((rem shr 16) and 255)
                    sg += ((add shr 8) and 255) - ((rem shr 8) and 255)
                    sb += (add and 255) - (rem and 255)
                }
            }
        }
    }
}

/** Blur kotak 3 kali yang menjaga kanal alfa (untuk gambar berbagian transparan). Dipakai pada gambar kecil. */
fun boxBlurArgb(srcBmp: Bitmap, r: Int): Bitmap {
    val w = srcBmp.width; val h = srcBmp.height; val n = w * h
    val px = IntArray(n); srcBmp.getPixels(px, 0, w, 0, 0, w, h)
    val ch = Array(4) { IntArray(n) }
    for (i in 0 until n) {
        val p = px[i]; val a = p ushr 24
        ch[0][i] = a
        ch[1][i] = ((p shr 16) and 255) * a / 255
        ch[2][i] = ((p shr 8) and 255) * a / 255
        ch[3][i] = (p and 255) * a / 255
    }
    val tmp = IntArray(n)
    for (c in ch) repeat(3) { boxPass1(c, tmp, w, h, r, true); boxPass1(tmp, c, w, h, r, false) }
    for (i in 0 until n) {
        val a = ch[0][i]
        px[i] = if (a <= 0) 0 else {
            val rr = (ch[1][i] * 255 / a).coerceIn(0, 255); val gg = (ch[2][i] * 255 / a).coerceIn(0, 255); val bb = (ch[3][i] * 255 / a).coerceIn(0, 255)
            (a.coerceAtMost(255) shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(px, 0, w, 0, 0, w, h)
    return out
}

private fun boxPass1(s: IntArray, t: IntArray, w: Int, h: Int, r: Int, horiz: Boolean) {
    val lines = if (horiz) h else w
    val len = if (horiz) w else h
    val div = 2 * r + 1
    for (l in 0 until lines) {
        fun idx(k: Int): Int { val kk = k.coerceIn(0, len - 1); return if (horiz) l * w + kk else kk * w + l }
        var sum = 0
        for (i in -r..r) sum += s[idx(i)]
        for (i in 0 until len) {
            t[idx(i)] = sum / div
            sum += s[idx(i + r + 1)] - s[idx(i - r)]
        }
    }
}
