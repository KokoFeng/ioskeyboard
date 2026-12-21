package com.feng.ioskeyboard

import android.content.Context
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

/**
 * Latar keyboard "Liquid Glass Clear": kaca bening dengan lapisan film tipis, kilau di atas, dan tepi bercahaya.
 * Sengaja TANPA efek pembiasan per piksel supaya ringan; kejernihan memakai blur jendela bila HP mendukung.
 * @param clearLvl 0 (pekat) .. 100 (paling bening)
 * @param blurOk true bila blur jendela sungguhan aktif; bila tidak, latar dibuat lebih pekat agar tetap terbaca.
 */
class LgBg(private val ctx: Context, private val clearLvl: Int, private val blurOk: Boolean) : Drawable() {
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
        val clear = clearLvl.coerceIn(0, 100) / 100f
        rf.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset(); path.addRoundRect(rf, r, r, Path.Direction.CW)
        val film = if (blurOk) 0x26 + ((1f - clear) * 0x50).toInt() else 0x80 + ((1f - clear) * 0x50).toInt()
        c.save(); c.clipPath(path)
        // film tipis (menggelapkan sedikit agar teks putih terbaca)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = Color.argb(film * a / 255, 12, 14, 20)
        c.drawRect(rf, p)
        // kilau lembut di bagian atas
        p.shader = LinearGradient(0f, rf.top, 0f, rf.top + rf.height() * 0.5f, 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        p.alpha = a
        c.drawRect(rf.left, rf.top, rf.right, rf.top + rf.height() * 0.5f, p)
        p.shader = null
        c.restore()
        // tepi bercahaya: terang di atas, memudar ke bawah
        val sw = 1.3f * d
        rf2.set(rf.left + sw / 2, rf.top + sw / 2, rf.right - sw / 2, rf.bottom + r)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw
        p.shader = LinearGradient(0f, rf.top, 0f, rf.top + rf.height() * 0.65f, 0xB8FFFFFF.toInt(), 0x10FFFFFF, Shader.TileMode.CLAMP)
        p.alpha = a
        c.drawRoundRect(rf2, r - sw / 2, r - sw / 2, p)
        p.shader = null; p.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) { a = alpha }
    override fun getAlpha(): Int = a
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
