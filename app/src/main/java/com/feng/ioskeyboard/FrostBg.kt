package com.feng.ioskeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import java.util.Random

/**
 * Latar kaca "berkabut" untuk HP yang tidak punya blur jendela sungguhan (edisi Go, Android 10 dan 11, dst).
 * Ini BUKAN blur isi layar di belakang keyboard (aplikasi biasa tidak bisa membacanya tanpa merekam layar).
 * "Kekuatan blur" membuat kaca makin berkabut sehingga detail di belakangnya tersamar; di Android 10+ ditambah
 * kilau atas, bayangan bawah, dan butiran halus ala kaca susu. Android 9 ke bawah: lapisan tipis saja (lebih ringan).
 * @param rgb warna dasar kaca, @param baseAlpha 0..1 keburaman dasar tema, @param opacity 30..100 (pengaturan Opasitas latar)
 * @param frost 0..100 (pengaturan Kekuatan blur), @param rich true = kilau + butiran (Android 10+)
 */
class FrostBg(private val ctx: Context, private val rgb: Int, private val baseAlpha: Float,
              private val opacity: Int, private val frost: Int, private val light: Boolean,
              private val rich: Boolean) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rf = RectF()
    private val rf2 = RectF()
    private var a = 255
    private var grain: BitmapShader? = null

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
        if (rich) {
            // kilau lembut di atas
            p.shader = LinearGradient(0f, rf.top, 0f, rf.top + rf.height() * 0.45f,
                if (light) 0x55FFFFFF else 0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            p.alpha = (a * (0.45f + 0.55f * f)).toInt().coerceIn(0, 255)
            c.drawRect(rf.left, rf.top, rf.right, rf.top + rf.height() * 0.45f, p)
            // kedalaman di bawah
            p.shader = LinearGradient(0f, rf.bottom - rf.height() * 0.35f, 0f, rf.bottom,
                0x00000000, if (light) 0x14000000 else 0x38000000, Shader.TileMode.CLAMP)
            p.alpha = a
            c.drawRect(rf.left, rf.bottom - rf.height() * 0.35f, rf.right, rf.bottom, p)
            // butiran halus (kaca susu)
            val gs = grain ?: BitmapShader(noiseTile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also { grain = it }
            p.shader = gs
            p.alpha = ((10f + 70f * f) * a / 255f).toInt().coerceIn(0, 255)
            c.drawRect(rf, p)
        }
        p.shader = null
        c.restore()
        // tepi tipis
        val sw = 1f * d
        rf2.set(rf.left + sw / 2, rf.top + sw / 2, rf.right - sw / 2, rf.bottom + r)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw
        p.color = (if (light) 0x1A000000 else 0x26FFFFFF)
        p.alpha = (Color.alpha(p.color) * a / 255)
        c.drawRoundRect(rf2, r - sw / 2, r - sw / 2, p)
        p.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) { a = alpha }
    override fun getAlpha(): Int = a
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private var noise: Bitmap? = null

        /** Ubin derau 64x64 (abu-abu acak, transparan sebagian), dibuat sekali. */
        private fun noiseTile(): Bitmap {
            noise?.let { return it }
            val n = 64
            val px = IntArray(n * n)
            val rnd = Random(7)
            for (i in px.indices) { val g = rnd.nextInt(256); px[i] = Color.argb(70, g, g, g) }
            val b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
            noise = b
            return b
        }
    }
}
