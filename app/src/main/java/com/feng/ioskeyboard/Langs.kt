package com.feng.ioskeyboard

import android.content.Context

/** Bahasa ketikan keyboard: Indonesia, English, Español, العربية, Русский, Melayu, हिन्दी. */
object Langs {
    const val ID = 0; const val EN = 1; const val ES = 2; const val AR = 3; const val RU = 4; const val MS = 5; const val HI = 6
    val NAMES = arrayOf("Indonesia", "English (US)", "Español", "العربية", "Русский", "Melayu", "हिन्दी")
    val FILES = arrayOf("words_id.txt", "words_en.txt", "words_es.txt", "words_ar.txt", "words_ru.txt", "words_ms.txt", "words_hi.txt")
    val ALL = (1 shl NAMES.size) - 1
    val START = arrayOf(
        listOf("saya", "aku", "yang", "kamu", "apa"),
        listOf("I", "the", "you", "to", "it"),
        listOf("yo", "el", "la", "que", "no"),
        listOf("أنا", "هل", "في", "من", "ما"),
        listOf("я", "не", "что", "в", "это"),
        listOf("saya", "awak", "yang", "apa", "tidak"),
        listOf("मैं", "आप", "क्या", "यह", "है")
    )

    private fun prefs(c: Context) = c.getSharedPreferences("kb", Context.MODE_PRIVATE)

    fun cur(c: Context): Int = prefs(c).getInt("lang", 0).coerceIn(0, NAMES.size - 1)

    fun mask(c: Context): Int { val m = prefs(c).getInt("lang_mask", ALL) and ALL; return if (m == 0) ALL else m }

    fun enabled(c: Context): List<Int> { val m = mask(c); return NAMES.indices.filter { m and (1 shl it) != 0 } }

    /** Bahasa berikutnya yang aktif (dipakai ketuk globe). */
    fun next(c: Context, current: Int): Int {
        val e = enabled(c)
        val i = e.indexOf(current)
        return e[(i + 1) % e.size]
    }
}

/** Huruf atau tanda vokal (matra) Devanagari ikut dihitung sebagai bagian kata. */
fun Char.isWordLetter(): Boolean = isLetter() || this in '\u0900'..'\u0963' || this == '\u200C' || this == '\u200D'
