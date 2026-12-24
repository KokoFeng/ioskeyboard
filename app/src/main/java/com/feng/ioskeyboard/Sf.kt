package com.feng.ioskeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Ikon SF Symbols (topeng putih di assets/sf) yang diberi warna saat digambar. */
object Sf {
    private val cache = HashMap<String, Bitmap>()
    @Synchronized fun get(c: Context, name: String): Bitmap = cache.getOrPut(name) {
        c.applicationContext.assets.open("sf/$name.png").use { BitmapFactory.decodeStream(it) }
    }
}

/** Jembatan hasil pindai teks dari ScanActivity ke keyboard (satu proses). */
object ScanBridge {
    @Volatile private var text: String? = null
    @Volatile private var at = 0L
    fun put(t: String) { text = t; at = System.currentTimeMillis() }
    fun take(): String? {
        val t = text; text = null
        return if (t != null && System.currentTimeMillis() - at < 120_000L) t else null
    }
}

/** Saran tambahan: emoji untuk kata dan angka <-> kata. */
object SugExtra {
    private val EMOJI = mapOf(
        "senang" to "😊", "bahagia" to "😄", "happy" to "😊", "love" to "❤️", "cinta" to "❤️", "sayang" to "❤️",
        "lol" to "😂", "haha" to "😂", "hehe" to "😄", "lucu" to "😂", "funny" to "😂", "sedih" to "😢", "sad" to "😢",
        "nangis" to "😭", "cry" to "😭", "marah" to "😡", "angry" to "😡", "kesal" to "😤", "capek" to "😩", "lelah" to "😩",
        "tired" to "😴", "ngantuk" to "😴", "tidur" to "😴", "sleep" to "😴", "takut" to "😨", "scared" to "😨",
        "kaget" to "😱", "wow" to "😮", "keren" to "😎", "cool" to "😎", "mantap" to "👍", "oke" to "👌", "ok" to "👌",
        "good" to "👍", "bagus" to "👍", "thanks" to "🙏", "thank" to "🙏", "makasih" to "🙏", "terima" to "🙏",
        "tolong" to "🙏", "please" to "🙏", "doa" to "🤲", "selamat" to "🎉", "congrats" to "🎉", "party" to "🥳",
        "pesta" to "🥳", "ulang" to "🎂", "birthday" to "🎂", "kado" to "🎁", "gift" to "🎁", "makan" to "🍽️",
        "eat" to "🍽️", "lapar" to "🤤", "hungry" to "🤤", "kopi" to "☕", "coffee" to "☕", "teh" to "🍵", "tea" to "🍵",
        "pizza" to "🍕", "burger" to "🍔", "nasi" to "🍚", "ayam" to "🍗", "es" to "🧊", "minum" to "🥤", "drink" to "🥤",
        "api" to "🔥", "fire" to "🔥", "panas" to "🥵", "hot" to "🥵", "dingin" to "🥶", "cold" to "🥶", "hujan" to "🌧️",
        "rain" to "🌧️", "matahari" to "☀️", "sun" to "☀️", "bulan" to "🌙", "moon" to "🌙", "bintang" to "⭐", "star" to "⭐",
        "mobil" to "🚗", "car" to "🚗", "motor" to "🏍️", "pesawat" to "✈️", "plane" to "✈️", "kereta" to "🚆", "train" to "🚆",
        "rumah" to "🏠", "home" to "🏠", "house" to "🏠", "sekolah" to "🏫", "school" to "🏫", "kerja" to "💼", "work" to "💼",
        "uang" to "💰", "money" to "💰", "duit" to "💸", "musik" to "🎵", "music" to "🎵", "lagu" to "🎶", "song" to "🎶",
        "foto" to "📸", "photo" to "📸", "kamera" to "📷", "camera" to "📷", "hp" to "📱", "phone" to "📱",
        "game" to "🎮", "main" to "🎮", "bola" to "⚽", "ball" to "⚽", "kucing" to "🐱", "cat" to "🐱", "anjing" to "🐶",
        "dog" to "🐶", "buku" to "📚", "book" to "📚", "belajar" to "📖", "study" to "📖", "sehat" to "💪", "kuat" to "💪",
        "strong" to "💪", "sakit" to "🤒", "sick" to "🤒", "maaf" to "🙏", "sorry" to "🙏", "hai" to "👋", "halo" to "👋",
        "hello" to "👋", "hi" to "👋", "bye" to "👋", "dadah" to "👋", "pagi" to "🌅", "morning" to "🌅", "malam" to "🌙",
        "night" to "🌙", "mikir" to "🤔", "think" to "🤔", "bingung" to "😕", "confused" to "😕", "malu" to "😳", "ciuman" to "😘",
        "kiss" to "😘", "peluk" to "🤗", "hug" to "🤗", "setuju" to "👍", "yes" to "✅", "ya" to "✅", "tidak" to "❌", "no" to "❌",
        "benar" to "✅", "salah" to "❌", "hati" to "❤️", "heart" to "❤️", "senyum" to "😊", "smile" to "😊", "tawa" to "😆"
    )
    private val NUMS = mapOf(
        "nol" to 0, "zero" to 0, "cero" to 0, "satu" to 1, "one" to 1, "uno" to 1, "dua" to 2, "two" to 2, "dos" to 2,
        "tiga" to 3, "three" to 3, "tres" to 3, "empat" to 4, "four" to 4, "cuatro" to 4, "lima" to 5, "five" to 5, "cinco" to 5,
        "enam" to 6, "six" to 6, "seis" to 6, "tujuh" to 7, "seven" to 7, "siete" to 7, "delapan" to 8, "eight" to 8, "ocho" to 8,
        "sembilan" to 9, "nine" to 9, "nueve" to 9, "sepuluh" to 10, "ten" to 10, "diez" to 10
    )
    private val ID = arrayOf("nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan", "sepuluh")
    private val EN = arrayOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

    fun emojiFor(w: String): String? = EMOJI[w.lowercase()]
    fun digitsFor(w: String): String? = NUMS[w.lowercase()]?.toString()
    fun wordFor(d: String, lang: Int): String? {
        val n = d.toIntOrNull() ?: return null
        if (lang == Langs.HI) return null
        if (d.length > 2 || n !in 0..10) return null
        return if (lang == Langs.EN) EN[n] else ID[n]
    }
    /** 1000000 -> 1.000.000 (Indonesia) atau 1,000,000 (English). */
    fun grouped(d: String, lang: Int): String? {
        if (lang == Langs.HI || d.length < 4 || d.length > 15 || d[0] == '0') return null
        val sep = if (lang == Langs.EN) ',' else '.'
        val sb = StringBuilder()
        d.forEachIndexed { i, ch -> if (i > 0 && (d.length - i) % 3 == 0) sb.append(sep); sb.append(ch) }
        return sb.toString()
    }
}
