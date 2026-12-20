package com.feng.ioskeyboard

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Akun lokal aplikasi (hanya di perangkat ini): nama pengguna, password, dan satu pertanyaan keamanan.
 * Password dan jawaban tidak disimpan polos, hanya hash PBKDF2 dengan garam acak.
 */
object Account {
    @Volatile var unlocked = false
    private var fails = 0
    private var lockUntil = 0L

    private fun sp(c: Context) = c.getSharedPreferences("kb_account", Context.MODE_PRIVATE)

    fun exists(c: Context) = sp(c).contains("pw")
    fun username(c: Context): String = sp(c).getString("user", "") ?: ""
    fun question(c: Context): String = sp(c).getString("q", "") ?: ""

    private fun newSalt(): String { val b = ByteArray(16); SecureRandom().nextBytes(b); return Base64.encodeToString(b, Base64.NO_WRAP) }

    private fun hash(text: String, salt: String): String {
        val spec = PBEKeySpec(text.toCharArray(), Base64.decode(salt, Base64.NO_WRAP), 20000, 256)
        val out = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun norm(a: String) = a.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun create(c: Context, user: String, question: String, answer: String, password: String) {
        val ps = newSalt(); val ass = newSalt()
        sp(c).edit().putString("user", user.trim()).putString("q", question.trim())
            .putString("ps", ps).putString("pw", hash(password, ps))
            .putString("as", ass).putString("ans", hash(norm(answer), ass)).apply()
        fails = 0; lockUntil = 0L
    }

    fun setPassword(c: Context, password: String) {
        val ps = newSalt()
        sp(c).edit().putString("ps", ps).putString("pw", hash(password, ps)).apply()
        fails = 0; lockUntil = 0L
    }

    /** Sisa detik penguncian setelah terlalu banyak percobaan salah (0 = boleh mencoba). */
    fun lockLeft(): Int {
        val left = lockUntil - System.currentTimeMillis()
        return if (left > 0) ((left + 999) / 1000).toInt() else 0
    }

    private fun fail() { fails++; if (fails >= 5) { fails = 0; lockUntil = System.currentTimeMillis() + 30_000L } }

    fun checkPassword(c: Context, user: String, password: String): Boolean {
        if (lockLeft() > 0) return false
        val p = sp(c)
        val ok = user.trim().equals(p.getString("user", ""), ignoreCase = true) &&
            hash(password, p.getString("ps", "") ?: "") == p.getString("pw", "")
        if (ok) fails = 0 else fail()
        return ok
    }

    fun checkAnswer(c: Context, answer: String): Boolean {
        if (lockLeft() > 0) return false
        val p = sp(c)
        val ok = hash(norm(answer), p.getString("as", "") ?: "") == p.getString("ans", "")
        if (ok) fails = 0 else fail()
        return ok
    }
}
