package com.feng.ioskeyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Aksesori di atas keyboard: emoji (type 0) atau stiker foto (type 1). Posisi x,y = pusat, 0..1 dari lebar/tinggi keyboard. */
class Acc(var type: Int = 0, var value: String = "", var x: Float = 0.5f, var y: Float = 0.1f,
          var size: Float = 0.12f, var rot: Float = 0f, var alpha: Float = 1f, var front: Boolean = false) {
    fun copy() = Acc(type, value, x, y, size, rot, alpha, front)
    fun toJson(): JSONObject = JSONObject().put("t", type).put("v", value).put("x", x.toDouble()).put("y", y.toDouble())
        .put("s", size.toDouble()).put("r", rot.toDouble()).put("a", alpha.toDouble()).put("f", front)
    companion object {
        fun from(o: JSONObject) = Acc(o.optInt("t"), o.optString("v"), o.optDouble("x", 0.5).toFloat(), o.optDouble("y", 0.1).toFloat(),
            o.optDouble("s", 0.12).toFloat(), o.optDouble("r", 0.0).toFloat(), o.optDouble("a", 1.0).toFloat(), o.optBoolean("f"))
    }
}

/** Tema keyboard buatan pengguna. */
class KbTheme(var id: String) {
    var name = "Tema baru"
    var dark = true                  // dasar: teks/popup gelap atau terang
    var bgMode = 1                   // 0 kaca bawaan, 1 warna/gradasi, 2 foto
    var c1 = 0xFF0B1026.toInt(); var c2 = 0xFF2A1B5C.toInt(); var angle = 135
    var photo = ""                   // nama file di folder themes
    var dim = 25; var blur = 0       // gelapkan dan buramkan foto (%)
    var bgAlpha = 100                // keburaman latar (%)
    var keyColor = 0xFFFFFFFF.toInt(); var keyAlpha = 14
    var funcColor = 0xFFFFFFFF.toInt()
    var textColor = 0xFFFFFFFF.toInt(); var accent = 0xFF7C83FF.toInt()
    var keyRadius = 28               // 0 = tajam, 100 = sangat bulat
    var keyInset = 0                 // jarak antar tombol: tombol dikecilkan 0..30
    var keyStroke = 0; var keyStrokeColor = 0xFFFFFFFF.toInt()  // garis tepi tombol 0..4
    var shadow = true
    var borderColor = 0xFF7C83FF.toInt(); var borderW = 1
    var rev = 0L
    val accs = ArrayList<Acc>()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("dark", dark).put("bgMode", bgMode)
        .put("c1", c1).put("c2", c2).put("angle", angle).put("photo", photo).put("dim", dim).put("blur", blur)
        .put("bgAlpha", bgAlpha).put("keyColor", keyColor).put("keyAlpha", keyAlpha).put("funcColor", funcColor)
        .put("textColor", textColor).put("accent", accent).put("keyRadius", keyRadius).put("keyInset", keyInset).put("keyStroke", keyStroke).put("keyStrokeColor", keyStrokeColor).put("shadow", shadow)
        .put("borderColor", borderColor).put("borderW", borderW).put("rev", rev)
        .put("accs", JSONArray().also { a -> accs.forEach { a.put(it.toJson()) } })

    fun copy(): KbTheme = from(toJson())

    fun usedFiles(): Set<String> {
        val s = HashSet<String>()
        if (photo.isNotBlank()) s.add(photo)
        accs.filter { it.type == 1 && it.value.isNotBlank() }.forEach { s.add(it.value) }
        return s
    }

    companion object {
        fun from(o: JSONObject): KbTheme {
            val t = KbTheme(o.optString("id"))
            t.name = o.optString("name", "Tema")
            t.dark = o.optBoolean("dark", true); t.bgMode = o.optInt("bgMode", 1)
            t.c1 = o.optInt("c1", t.c1); t.c2 = o.optInt("c2", t.c2); t.angle = o.optInt("angle", 135)
            t.photo = o.optString("photo"); t.dim = o.optInt("dim", 25); t.blur = o.optInt("blur", 0)
            t.bgAlpha = o.optInt("bgAlpha", 100); t.keyColor = o.optInt("keyColor", t.keyColor); t.keyAlpha = o.optInt("keyAlpha", 14)
            t.funcColor = o.optInt("funcColor", t.funcColor); t.textColor = o.optInt("textColor", t.textColor)
            t.accent = o.optInt("accent", t.accent); t.keyRadius = o.optInt("keyRadius", 28); t.keyInset = o.optInt("keyInset", 0); t.keyStroke = o.optInt("keyStroke", 0); t.keyStrokeColor = o.optInt("keyStrokeColor", t.keyStrokeColor); t.shadow = o.optBoolean("shadow", true)
            t.borderColor = o.optInt("borderColor", t.borderColor); t.borderW = o.optInt("borderW", 0); t.rev = o.optLong("rev")
            val a = o.optJSONArray("accs")
            if (a != null) for (i in 0 until a.length()) t.accs.add(Acc.from(a.getJSONObject(i)))
            return t
        }
    }
}

/** Gaya cepat: mengisi warna dan latar sekaligus. */
object ThemePresets {
    val NAMES = arrayOf("Midnight", "Sakura", "Neon", "Kertas", "Samudra", "Permen")

    fun apply(i: Int, t: KbTheme) {
        t.bgMode = 1; t.bgAlpha = 100; t.photo = ""; t.keyInset = 0; t.keyStroke = 0
        when (i) {
            0 -> { t.dark = true; t.c1 = 0xFF0B1026.toInt(); t.c2 = 0xFF2A1B5C.toInt(); t.angle = 135; t.keyColor = 0xFFFFFFFF.toInt(); t.keyAlpha = 14
                t.funcColor = 0xFFFFFFFF.toInt(); t.textColor = 0xFFFFFFFF.toInt(); t.accent = 0xFF7C83FF.toInt(); t.keyRadius = 28; t.borderColor = 0xFF7C83FF.toInt(); t.borderW = 1 }
            1 -> { t.dark = false; t.c1 = 0xFFFFE0EC.toInt(); t.c2 = 0xFFFFB5D2.toInt(); t.angle = 135; t.keyColor = 0xFFFFFFFF.toInt(); t.keyAlpha = 85
                t.funcColor = 0xFFFFC9DE.toInt(); t.textColor = 0xFF5A2A3F.toInt(); t.accent = 0xFFFF5C9A.toInt(); t.keyRadius = 45; t.borderColor = 0xFFFFFFFF.toInt(); t.borderW = 2 }
            2 -> { t.dark = true; t.c1 = 0xFF0D0221.toInt(); t.c2 = 0xFF1B003A.toInt(); t.angle = 160; t.keyColor = 0xFF00F5D4.toInt(); t.keyAlpha = 18
                t.funcColor = 0xFFFF00E5.toInt(); t.textColor = 0xFF00F5D4.toInt(); t.accent = 0xFFFF00E5.toInt(); t.keyRadius = 12; t.borderColor = 0xFF00F5D4.toInt(); t.borderW = 3 }
            3 -> { t.dark = false; t.c1 = 0xFFF5EFE3.toInt(); t.c2 = 0xFFE9DFC9.toInt(); t.angle = 90; t.keyColor = 0xFFFFFFFF.toInt(); t.keyAlpha = 90
                t.funcColor = 0xFFE3D6BC.toInt(); t.textColor = 0xFF3B2F1E.toInt(); t.accent = 0xFFB5651D.toInt(); t.keyRadius = 15; t.borderColor = 0xFFB5651D.toInt(); t.borderW = 0 }
            4 -> { t.dark = true; t.c1 = 0xFF03233F.toInt(); t.c2 = 0xFF0A7E8C.toInt(); t.angle = 120; t.keyColor = 0xFFFFFFFF.toInt(); t.keyAlpha = 16
                t.funcColor = 0xFFFFFFFF.toInt(); t.textColor = 0xFFFFFFFF.toInt(); t.accent = 0xFF2DE2C0.toInt(); t.keyRadius = 32; t.borderColor = 0xFF2DE2C0.toInt(); t.borderW = 1 }
            else -> { t.dark = false; t.c1 = 0xFFD4F1FF.toInt(); t.c2 = 0xFFFFD6F0.toInt(); t.angle = 45; t.keyColor = 0xFFFFFFFF.toInt(); t.keyAlpha = 80
                t.funcColor = 0xFFFFF0A8.toInt(); t.textColor = 0xFF3A3A6A.toInt(); t.accent = 0xFF7B6CFF.toInt(); t.keyRadius = 80; t.borderColor = 0xFFFFFFFF.toInt(); t.borderW = 2 }
        }
    }
}

/** Penyimpanan tema: kbthemes.json + gambar di folder themes. */
object ThemeStore {
    private var list: ArrayList<KbTheme>? = null

    private fun file(c: Context) = File(c.filesDir, "kbthemes.json")
    private fun dir(c: Context): File = File(c.filesDir, "themes").apply { mkdirs() }
    fun imageFile(c: Context, name: String) = File(dir(c), name)

    @Synchronized private fun ensure(c: Context): ArrayList<KbTheme> {
        list?.let { return it }
        val out = ArrayList<KbTheme>()
        try {
            val f = file(c)
            if (f.exists()) { val a = JSONArray(f.readText()); for (i in 0 until a.length()) out.add(KbTheme.from(a.getJSONObject(i))) }
        } catch (_: Exception) {}
        list = out
        return out
    }

    @Synchronized private fun save(c: Context) {
        try {
            val a = JSONArray(); (list ?: return).forEach { a.put(it.toJson()) }
            file(c).writeText(a.toString())
        } catch (_: Exception) {}
    }

    @Synchronized fun reset() { list = null }
    @Synchronized fun all(c: Context): List<KbTheme> = ensure(c).toList()
    @Synchronized fun get(c: Context, id: String): KbTheme? = ensure(c).firstOrNull { it.id == id }

    private fun prefs(c: Context) = c.getSharedPreferences("kb", Context.MODE_PRIVATE)
    fun activeId(c: Context): String = prefs(c).getString("custom_theme", "") ?: ""
    fun active(c: Context): KbTheme? { val id = activeId(c); return if (id.isEmpty()) null else get(c, id) }
    fun setActive(c: Context, id: String) { prefs(c).edit().putString("custom_theme", id).apply() }

    fun newId() = "t" + java.lang.Long.toString(System.currentTimeMillis(), 36) + (Math.random() * 1000).toInt()

    fun fresh(c: Context): KbTheme {
        val t = KbTheme(newId())
        t.name = Lang.tr("Tema") + " " + (all(c).size + 1)
        ThemePresets.apply(0, t)
        return t
    }

    @Synchronized fun put(c: Context, t: KbTheme) {
        val l = ensure(c)
        t.rev = System.currentTimeMillis()
        val i = l.indexOfFirst { it.id == t.id }
        if (i >= 0) l[i] = t else l.add(t)
        save(c)
    }

    @Synchronized fun delete(c: Context, id: String) {
        val l = ensure(c)
        val t = l.firstOrNull { it.id == id } ?: return
        t.usedFiles().forEach { try { imageFile(c, it).delete() } catch (_: Exception) {} }
        l.remove(t); save(c)
        if (activeId(c) == id) setActive(c, "")
    }

    @Synchronized fun duplicate(c: Context, id: String) {
        val src = get(c, id) ?: return
        val t = src.copy()
        t.id = newId(); t.name = src.name + " " + Lang.tr("salinan")
        fun cp(n: String): String {
            if (n.isBlank()) return n
            val ext = n.substringAfterLast('.', "png")
            val nn = "cp" + java.lang.Long.toString(System.nanoTime(), 36) + "." + ext
            try { imageFile(c, n).copyTo(imageFile(c, nn), true) } catch (_: Exception) {}
            return nn
        }
        t.photo = cp(t.photo)
        t.accs.forEach { if (it.type == 1) it.value = cp(it.value) }
        put(c, t)
    }

    /** Menyalin gambar pilihan pengguna ke folder tema (diperkecil). kind 0 = foto latar (JPEG), 1 = stiker (PNG). */
    fun importImage(c: Context, uri: Uri, kind: Int): String? = try {
        val maxSide = if (kind == 0) 1400 else 512
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var ss = 1
        while (o.outWidth / ss > maxSide * 2 || o.outHeight / ss > maxSide * 2) ss *= 2
        val decoded = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss }) }
        if (decoded == null) null else {
            var b: Bitmap = decoded
            val orient = try {
                c.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            } catch (_: Exception) { null } ?: ExifInterface.ORIENTATION_NORMAL
            val deg = when (orient) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
            if (deg != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
            val big = max(b.width, b.height)
            if (big > maxSide) { val k = maxSide.toFloat() / big; b = Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) }
            val fin: Bitmap = b
            val name = (if (kind == 0) "bg" else "st") + java.lang.Long.toString(System.nanoTime(), 36) + (if (kind == 0) ".jpg" else ".png")
            FileOutputStream(imageFile(c, name)).use {
                if (kind == 0) fin.compress(Bitmap.CompressFormat.JPEG, 90, it) else fin.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            name
        }
    } catch (_: Exception) { null }

    fun deleteFile(c: Context, name: String) { try { if (name.isNotBlank()) imageFile(c, name).delete() } catch (_: Exception) {} }

    /** Foto latar siap pakai: diperkecil, dan diburamkan dengan cara diperkecil lalu direntangkan lagi saat digambar. */
    fun loadPhoto(c: Context, t: KbTheme): Bitmap? {
        if (t.photo.isBlank()) return null
        return try {
            val f = imageFile(c, t.photo).path
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f, o)
            var ss = 1
            while (o.outWidth / ss > 1300 || o.outHeight / ss > 1300) ss *= 2
            var b = BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = ss }) ?: return null
            if (t.blur > 0) {
                val k = 1f + t.blur / 5f
                b = Bitmap.createScaledBitmap(b, max(8, (b.width / k).toInt()), max(8, (b.height / k).toInt()), true)
            }
            b
        } catch (_: Exception) { null }
    }
}

/** Latar tema buatan sendiri: foto (potong tengah + gelapkan) atau gradasi, sudut atas membulat, tepi bercahaya. */
class ThemeBg(private val ctx: Context, private val t: KbTheme, private val photo: Bitmap?) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val rf = RectF()
    private val rf2 = RectF()
    private val src = Rect()
    private var a = 255

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val d = ctx.resources.displayMetrics.density
        val r = 40f * d
        rf.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        path.reset(); path.addRoundRect(rf, r, r, Path.Direction.CW)
        val total = (a * t.bgAlpha.coerceIn(0, 100) / 100f).toInt().coerceIn(0, 255)
        c.save(); c.clipPath(path)
        val ph = photo
        if (t.bgMode == 2 && ph != null) {
            val w = rf.width(); val h = rf.height()
            val s = max(w / ph.width, h / ph.height)
            val sw = w / s; val sh = h / s
            src.set(((ph.width - sw) / 2).toInt(), ((ph.height - sh) / 2).toInt(), ((ph.width + sw) / 2).toInt(), ((ph.height + sh) / 2).toInt())
            p.shader = null; p.style = Paint.Style.FILL; p.color = Color.WHITE; p.alpha = total
            c.drawBitmap(ph, src, rf, p)
            if (t.dim > 0) { p.color = Color.BLACK; p.alpha = (total * t.dim / 100f).toInt().coerceIn(0, 255); c.drawRect(rf, p) }
        } else {
            val w = rf.width(); val h = rf.height()
            val rad = Math.toRadians(t.angle.toDouble())
            val dx = cos(rad).toFloat(); val dy = sin(rad).toFloat()
            val half = (abs(w * dx) + abs(h * dy)) / 2f
            val cx = rf.centerX(); val cy = rf.centerY()
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, t.c1, t.c2, Shader.TileMode.CLAMP)
            p.alpha = total
            c.drawRect(rf, p)
            p.shader = null
        }
        c.restore()
        if (t.borderW > 0) {
            val sw = t.borderW * 0.75f * d
            rf2.set(rf.left + sw / 2, rf.top + sw / 2, rf.right - sw / 2, rf.bottom + r)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = t.borderColor
            p.alpha = (255 * a / 255f).toInt()
            c.drawRoundRect(rf2, r - sw / 2, r - sw / 2, p)
            p.style = Paint.Style.FILL
        }
    }

    override fun setAlpha(alpha: Int) { a = alpha }
    override fun getAlpha(): Int = a
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
