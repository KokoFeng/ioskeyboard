package com.feng.ioskeyboard

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cadangan akun: semua pengaturan, tema buatan sendiri (beserta gambarnya), snippet, foto profil, kata yang dipelajari,
 * dan data akun dikemas jadi satu berkas terenkripsi (AES-256-GCM, kunci dari password akun lewat PBKDF2).
 * Dipulihkan lewat layar masuk di HP ini atau HP lain dengan password yang sama.
 */
object Backup {
    private val MAGIC = "KOSB1".toByteArray()

    private fun kb(c: Context) = c.getSharedPreferences("kb", Context.MODE_PRIVATE)
    private fun acc(c: Context) = c.getSharedPreferences("kb_account", Context.MODE_PRIVATE)

    private fun prefsJson(sp: SharedPreferences): JSONObject {
        val o = JSONObject()
        for ((k, v) in sp.all) {
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            o.put(k, e)
        }
        return o
    }

    private fun applyPrefs(sp: SharedPreferences, o: JSONObject) {
        val ed = sp.edit().clear()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val e = o.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "ss" -> { val a = e.getJSONArray("v"); val s = HashSet<String>(); for (i in 0 until a.length()) s.add(a.getString(i)); ed.putStringSet(k, s) }
            }
        }
        ed.commit()
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(password.toCharArray(), salt, 30000, 256)).encoded
        return SecretKeySpec(raw, "AES")
    }

    private fun encrypt(plain: ByteArray, password: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + ci.doFinal(plain)
    }

    private fun decrypt(data: ByteArray, password: String): ByteArray? = try {
        if (data.size < MAGIC.size + 28 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) null
        else {
            val salt = data.copyOfRange(MAGIC.size, MAGIC.size + 16)
            val iv = data.copyOfRange(MAGIC.size + 16, MAGIC.size + 28)
            val ci = Cipher.getInstance("AES/GCM/NoPadding")
            ci.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
            ci.doFinal(data, MAGIC.size + 28, data.size - MAGIC.size - 28)
        }
    } catch (_: Exception) { null }

    /** Membuat isi berkas cadangan (terenkripsi dengan [password]). */
    fun create(c: Context, password: String): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            fun put(name: String, b: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(b); z.closeEntry() }
            fun putFile(name: String, f: File) { if (f.exists()) put(name, f.readBytes()) }
            put("meta.json", JSONObject().put("app", "KeyOS").put("v", 1).put("user", Account.username(c)).put("at", System.currentTimeMillis()).toString().toByteArray())
            put("prefs.json", prefsJson(kb(c)).toString().toByteArray())
            put("account.json", prefsJson(acc(c)).toString().toByteArray())
            putFile("kbthemes.json", File(c.filesDir, "kbthemes.json"))
            putFile("snippets.json", File(c.filesDir, "snippets.json"))
            putFile("avatar.png", File(c.filesDir, "avatar.png"))
            putFile("learn.txt", File(c.filesDir, "learn.txt"))
            File(c.filesDir, "themes").listFiles()?.forEach { if (it.isFile) put("themes/" + it.name, it.readBytes()) }
        }
        return encrypt(bos.toByteArray(), password)
    }

    /** Memulihkan cadangan. @return false bila password salah atau berkas rusak (data HP tidak diubah). */
    fun restore(c: Context, data: ByteArray, password: String): Boolean {
        val zipBytes = decrypt(data, password) ?: return false
        val files = HashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { z ->
                var e = z.nextEntry
                var total = 0L
                while (e != null) {
                    if (!e.isDirectory) {
                        val b = z.readBytes(); total += b.size
                        if (total > 150_000_000L) return false
                        files[e.name] = b
                    }
                    z.closeEntry(); e = z.nextEntry
                }
            }
            if (files["meta.json"] == null || files["prefs.json"] == null || files["account.json"] == null) return false
            val prefs = JSONObject(String(files["prefs.json"]!!)); val account = JSONObject(String(files["account.json"]!!))
            applyPrefs(acc(c), account)
            val onb = kb(c).all["onboarded"]   // status panduan awal tetap milik HP ini (izin/aktivasi keyboard tidak ikut dipulihkan)
            applyPrefs(kb(c), prefs)
            kb(c).edit().apply { if (onb is Boolean) putBoolean("onboarded", onb) else remove("onboarded") }.commit()
            fun write(name: String) {
                val f = File(c.filesDir, name); val b = files[name]
                if (b != null) f.writeBytes(b) else if (f.exists()) f.delete()
            }
            write("kbthemes.json"); write("snippets.json"); write("avatar.png"); write("learn.txt")
            val dir = File(c.filesDir, "themes").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            for ((n, b) in files) if (n.startsWith("themes/")) {
                val base = File(n).name
                if (base.isNotEmpty() && !base.startsWith(".")) File(dir, base).writeBytes(b)
            }
            ThemeStore.reset(); Snippets.reset()
            return true
        } catch (_: Exception) { return false }
    }
}
