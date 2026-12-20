package com.feng.ioskeyboard

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** Getar adaptif: tiap jenis tombol punya kekuatan dan pola berbeda (huruf ringan, hapus sedang, enter kuat dobel). */
@Suppress("DEPRECATION")
object Haptic {
    const val LETTER = 0; const val PUNCT = 1; const val SPACE = 2; const val SHIFT = 3
    const val FUNC = 4; const val DEL = 5; const val ENTER = 6

    private var vib: Vibrator? = null

    private fun vibrator(c: Context): Vibrator? {
        vib?.let { return it }
        val v = c.applicationContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vib = v
        return v
    }

    /** @param level 0 lembut, 1 sedang, 2 kuat. */
    fun play(c: Context, kind: Int, level: Int) {
        val v = vibrator(c) ?: return
        try {
            if (!v.hasVibrator()) return
            val scale = when (level) { 0 -> 0.6f; 2 -> 1.5f; else -> 1f }
            if (kind == ENTER) {
                val t = longArrayOf(0, 14, 34, 18)
                if (Build.VERSION.SDK_INT >= 26) {
                    if (v.hasAmplitudeControl()) {
                        val a1 = (190 * scale).toInt().coerceIn(1, 255); val a2 = (255 * scale).toInt().coerceIn(1, 255)
                        v.vibrate(VibrationEffect.createWaveform(t, intArrayOf(0, a1, 0, a2), -1))
                    } else v.vibrate(VibrationEffect.createWaveform(t, -1))
                } else v.vibrate(t, -1)
                return
            }
            val ms: Long; val amp: Int
            when (kind) {
                LETTER -> { ms = 7; amp = 55 }
                PUNCT -> { ms = 8; amp = 72 }
                SPACE -> { ms = 11; amp = 88 }
                SHIFT -> { ms = 10; amp = 105 }
                FUNC -> { ms = 12; amp = 120 }
                else -> { ms = 16; amp = 150 } // DEL
            }
            val dur = (ms * (if (scale < 1f) 0.9f else scale)).toLong().coerceAtLeast(5L)
            if (Build.VERSION.SDK_INT >= 26) {
                val a = (amp * scale).toInt().coerceIn(1, 255)
                v.vibrate(VibrationEffect.createOneShot(dur, if (v.hasAmplitudeControl()) a else VibrationEffect.DEFAULT_AMPLITUDE))
            } else v.vibrate(dur)
        } catch (_: Exception) {}
    }
}
