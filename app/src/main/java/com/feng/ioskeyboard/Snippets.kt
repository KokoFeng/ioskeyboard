package com.feng.ioskeyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Smart Snippet: template pesan yang dipicu dengan ketikan seperti /email. Tersimpan lokal di snippets.json. */
object Snippets {
    class Item(var trigger: String, var text: String)

    private var items: ArrayList<Item>? = null

    private fun file(c: Context) = File(c.filesDir, "snippets.json")

    private fun defaults(): ArrayList<Item> = arrayListOf(
        Item("/email", "Yth. Bapak/Ibu,\n\nSalam hormat, saya {nama}.\n\nDengan ini saya ingin menyampaikan hal berikut:\n[isi pesan]\n\nDemikian disampaikan. Terima kasih atas perhatian dan waktu Bapak/Ibu.\n\nHormat saya,\n{nama}"),
        Item("/halo", "Halo, apa kabar? 👋"),
        Item("/makasih", "Terima kasih banyak atas bantuannya! 🙏"),
        Item("/otw", "Oke, aku otw ya, tunggu sebentar 🙌")
    )

    @Synchronized private fun ensure(c: Context): ArrayList<Item> {
        items?.let { return it }
        val out = ArrayList<Item>()
        val f = file(c)
        if (f.exists()) {
            try {
                val a = JSONArray(f.readText())
                for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(Item(o.getString("t"), o.getString("x"))) }
            } catch (_: Exception) {}
        } else { out.addAll(defaults()); items = out; save(c) }
        items = out
        return out
    }

    @Synchronized private fun save(c: Context) {
        try {
            val a = JSONArray()
            for (it in items ?: return) a.put(JSONObject().put("t", it.trigger).put("x", it.text))
            file(c).writeText(a.toString())
        } catch (_: Exception) {}
    }

    @Synchronized fun reset() { items = null }
    @Synchronized fun list(c: Context): List<Item> = ensure(c).toList()

    /** Pemicu harus diawali "/", huruf kecil/angka/garis bawah saja, 2 sampai 20 karakter. */
    fun cleanTrigger(raw: String): String? {
        var t = raw.trim().lowercase(Locale.ROOT)
        if (!t.startsWith("/")) t = "/$t"
        if (t.length < 2 || t.length > 20) return null
        if (!t.substring(1).all { it.isLetterOrDigit() || it == '_' }) return null
        return t
    }

    /** @return false bila pemicu tidak valid atau sudah dipakai snippet lain. */
    @Synchronized fun put(c: Context, oldTrigger: String?, trigger: String, text: String): Boolean {
        val l = ensure(c)
        val t = cleanTrigger(trigger) ?: return false
        if (text.isBlank()) return false
        if (l.any { it.trigger == t && it.trigger != oldTrigger }) return false
        val ex = l.firstOrNull { it.trigger == oldTrigger }
        if (ex != null) { ex.trigger = t; ex.text = text } else l.add(Item(t, text))
        save(c)
        return true
    }

    @Synchronized fun remove(c: Context, trigger: String) {
        ensure(c).removeAll { it.trigger == trigger }
        save(c)
    }

    /** Snippet yang pemicunya diawali token yang sedang diketik (maksimal 3). */
    fun match(c: Context, tok: String): List<Item> {
        val t = tok.lowercase(Locale.ROOT)
        return list(c).filter { it.trigger.startsWith(t) }.take(3)
    }

    /** Mengganti {nama} dan {tanggal} pada template. */
    fun render(c: Context, text: String): String {
        val name = c.getSharedPreferences("kb", Context.MODE_PRIVATE).getString("user_name", "")?.trim().orEmpty()
        val date = try { SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(Date()) } catch (_: Exception) { "" }
        return text.replace("{nama}", if (name.isNotEmpty()) name else "[nama]").replace("{tanggal}", date)
    }
}
