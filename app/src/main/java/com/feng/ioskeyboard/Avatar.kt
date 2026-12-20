package com.feng.ioskeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Outline
import android.media.ExifInterface
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream

/** Foto profil akun: disimpan lokal (avatar.png, persegi 512 px), ditampilkan bulat. Tanpa foto: ikon orang bawaan. */
object Avatar {
    private fun file(c: Context) = File(c.filesDir, "avatar.png")

    fun exists(c: Context) = file(c).exists()

    fun load(c: Context): Bitmap? = try {
        if (file(c).exists()) BitmapFactory.decodeFile(file(c).path) else null
    } catch (_: Exception) { null }

    fun clear(c: Context) { try { file(c).delete() } catch (_: Exception) {} }

    fun pick(a: Activity, code: Int) {
        try { a.startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), code) } catch (_: Exception) {}
    }

    /** Membaca gambar pilihan pengguna, memutar sesuai EXIF, dipotong persegi dari tengah, lalu diperkecil ke 512 px. */
    fun decodeSquare(c: Context, uri: Uri): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var ss = 1
        while (o.outWidth / ss > 1600 || o.outHeight / ss > 1600) ss *= 2
        var bmp = c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss })
        }
        if (bmp != null) {
            val orient = try {
                c.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            } catch (_: Exception) { null } ?: ExifInterface.ORIENTATION_NORMAL
            val deg = when (orient) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
            if (deg != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
            val side = minOf(bmp.width, bmp.height)
            val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            if (side > 512) Bitmap.createScaledBitmap(sq, 512, 512, true) else sq
        } else null
    } catch (_: Exception) { null }

    fun saveBitmap(c: Context, b: Bitmap): Boolean = try {
        FileOutputStream(file(c)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; true
    } catch (_: Exception) { false }

    fun saveFromUri(c: Context, uri: Uri): Boolean { val b = decodeSquare(c, uri) ?: return false; return saveBitmap(c, b) }

    /** Tampilan bulat; ikon bawaan bila belum ada foto. */
    fun view(c: Context, sizeDp: Float): ImageView {
        val px = (sizeDp * c.resources.displayMetrics.density).toInt()
        return ImageView(c).apply {
            layoutParams = ViewGroup.LayoutParams(px, px)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setOval(0, 0, v.width, v.height) }
            }
            show(this, load(c))
        }
    }

    fun show(iv: ImageView, b: Bitmap?) {
        if (b != null) { iv.clearColorFilter(); iv.setImageBitmap(b) }
        else { iv.setImageResource(R.drawable.person_crop_circle); iv.setColorFilter(0xFF8E8E93.toInt()) }
    }
}
