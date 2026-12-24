package com.feng.ioskeyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.widget.OverScroller
import android.widget.Toast
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Keyboard ala iPhone (gelap / terang) yang digambar langsung dengan Canvas.
 * Koordinat desain mengikuti gambar referensi 1080 x 914.
 */
class KeyboardView(ctx: Context, private val l: Listener) : View(ctx) {

    interface Listener {
        fun onText(s: String)
        fun onDelete()
        fun onSpace()
        fun onReturn()
        fun onShiftChange(state: Int)
        fun onSuggestion(slot: Int)
        fun onGlobe(long: Boolean)
        fun onMic()
        fun onCursorMove(dir: Int)
        fun onSticker(f: File)
        fun onCreateSticker()
        fun onOpenSettings()
        fun onLanguage(i: Int)
        fun onClipText(s: String)
        fun onClipImage(f: File)
        fun onCombine(a: String, b: String)
        fun onScan()
        fun onSwipe(words: List<String>, shift: Int)
    }

    // ---------- warna (tema) ----------
    private var cBg = 0; private var cKey = 0; private var cFunc = 0; private var cFuncDown = 0
    private var cPopup = 0; private var cDiv = 0; private var cSug = 0; private var cBlue = 0
    private var cBlueDown = 0; private var cHint = 0; private var cFg = Color.WHITE; private var cShadow = 0
    private var cMenuBg = 0; private var cMenuSel = 0; private var cCell = 0; private var cTabSel = 0
    private var cPill = 0
    private var light = false

    companion object {
        const val SHIFT = -1; const val DEL = -2; const val NUM = -3; const val ABC = -4
        const val EMOJI = -5; const val SPACE = -6; const val RET = -7; const val SYM = -8
        const val GLOBE = -9; const val MIC = -10; const val SCAN = -11; const val PIN0 = -100
        const val K_LETTER = 0; const val K_FUNC = 1; const val K_ICON = 2; const val K_PLAIN = 4; const val K_PAD = 5
        // ruang desain landscape (mengikuti gambar referensi 1868 x 405)
        const val LW = 1868f; const val LH = 405f
        private val PAD_SUB = arrayOf("", "", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ")
        const val DW = 1080f; const val DH = 914f
        private const val ONE_F = 0.82f // lebar keyboard mode satu tangan
        private val TAB_ICONS = arrayOf("🌙", "🕘", "😀", "🐶", "🍎", "⚽", "🚗", "💡", "❤️", "🏁")
    }

    class Key(val label: String, val code: Int, val x: Float, val y: Float, val w: Float, val h: Float, val kind: Int)

    // ---------- state ----------
    var shift = 1
        set(v) { field = v; invalidate() }
    private var page = 0 // 0 huruf, 1 angka, 2 simbol, 3 emoji, 4 clipboard, 5 number pad
    private var wide = false // tata letak landscape lebar (huruf/angka)
    private var padExtra = ""
    private var material = true // latar tembus pandang + blur
    private var glassNow = false
    var barHidden = false
        set(v) { if (field != v) { field = v; requestApplyInsets() } }
    var blurActive = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Dipanggil setiap tinggi bar sistem berubah, agar warna bar bawah diterapkan ulang. */
    var onInsetsChanged: (() -> Unit)? = null
    var showReturnArrow = true
    var returnLabel = ""
    var probs: Map<Char, Float> = emptyMap()
    private var sug = arrayOf("", "", "")
    private var sugBold = false
    private var bottomInset = 0
    private var scale = 1f
    private var hf = 1f
    private var userHf = 1f
    private var land = false
    private var landOff = 0f
    private var tf = 1f
    private var sugDelta = 0f
    private fun ts(v: Float) = v * tf
    private var iconDy = 0f
    private var iconSz = 1f
    private var oneHand = 0 // 0 normal, 1 kiri, 2 kanan
    private var iconMode = 0 // 0 globe, 1 emoji, 2 keduanya
    private var iconScan = true
    private var pinned: MutableList<String> = ArrayList()
    private var pinHover = false
    private var pinKeyTarget: Key? = null
    private val pinZone = RectF()
    private val leftEmoji get() = iconMode >= 1
    private val pGlass = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private var edgeKey = ""
    private var edgeShader: Shader? = null
    private var bottomShader: Shader? = null
    private var clipSugFile: File? = null
    private var clipSugBmp: Bitmap? = null
    private var langFlash = ""
    private var langFlashAt = 0L
    private val keysCache = HashMap<Int, List<Key>>()
    private var langIdx = 0
    private val rf = RectF()
    private val path = Path()
    private val handler = Handler(Looper.getMainLooper())

    // emoji / stiker
    val repo = EmojiRepo(ctx)
    private val sounds = KeySounds(ctx)
    private val prefs = ctx.getSharedPreferences("kb", Context.MODE_PRIVATE)
    private var tab = 2
    var micActive = false
        set(v) { field = v; invalidate() }
    private var searchEnabled = true
    private var searchScale = 1f
    private var lastTapAt = 0L
    private var tapGap = 220f
    private var query = ""
    private var searchMode = false
    private var scrollPx = 0f
    private val scroller = OverScroller(ctx)
    private var vt: VelocityTracker? = null
    private var stickerFiles: List<File> = emptyList()
    private val thumbs = ConcurrentHashMap<String, Bitmap>()
    private val loading = HashSet<String>()
    private val exec = Executors.newSingleThreadExecutor()

    // animasi fade saran kata
    private var fromSug = arrayOf("", "", "")
    private var curSug = arrayOf("", "", "")
    private var fadeStart = 0L
    private var fadeDur = 120L

    // menu tekan-tahan globe
    private var menuOpen = false
    private var menuHover = -1
    private var menuHoverCell = -1
    private var menuFresh = true

    private val pKey = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val pEmoji = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pTab = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5.5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pBmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val globe: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_globe)
    private val mic: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_mic)

    private val catIds = intArrayOf(R.drawable.emoji_cat_0, R.drawable.emoji_cat_1, R.drawable.emoji_cat_2, R.drawable.emoji_cat_3,
        R.drawable.emoji_cat_4, R.drawable.emoji_cat_5, R.drawable.emoji_cat_6, R.drawable.emoji_cat_7, R.drawable.emoji_cat_8, R.drawable.emoji_cat_9)
    private val catBmps = Array(10) { BitmapFactory.decodeResource(resources, catIds[it]) }
    private val kbEmojiWhite: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_kb_emoji_white)
    private val kbEmojiBlack: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_kb_emoji_black)
    private val addLight: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_add_photo_light)
    private val addDark: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.ic_add_photo_dark)
    private val pTint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sfShift by lazy { Sf.get(context, "shift") }
    private val sfShiftFill by lazy { Sf.get(context, "shiftfill") }
    private val sfDelete by lazy { Sf.get(context, "delete") }
    private val sfReturn by lazy { Sf.get(context, "return") }
    private val sfGlobe by lazy { Sf.get(context, "globe") }
    private val sfMic by lazy { Sf.get(context, "mic") }
    private val sfSmile by lazy { Sf.get(context, "smile") }
    private val sfScan by lazy { Sf.get(context, "scan") }

    // clipboard
    private var clipTab = 0 // 0 teks, 1 gambar, 2 prompt
    private var clipItems: List<ClipStore.Item> = emptyList()
    private val clipThumbs = ConcurrentHashMap<String, Bitmap>()
    private val clipLoading = HashSet<String>()
    private var prevItem: ClipStore.Item? = null
    private var prevT0 = 0L
    private var blurBmp: Bitmap? = null
    private var pvLayout: StaticLayout? = null
    private var pvBitmap: Bitmap? = null
    private var capturing = false
    private val pvCard = RectF(); private val pvPin = RectF(); private val pvDel = RectF()
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    // emoji gabungan, zoom, nama
    private val zoomer = EmojiZoom(ctx)
    private var zoomActive = false
    private var zoomPid = -1
    private var zoomItem: String? = null
    private var accentActive = false
    private var accentKey: Key? = null
    private var accentPid = -1
    private var accentList: List<String> = emptyList()
    private var accentHover = -1
    private val accentRect = RectF()
    private val accentRunnable = Runnable { startAccent() }
    private val ALT_LATIN = mapOf("a" to "à á â ä æ ã å ā", "c" to "ç ć č", "e" to "è é ê ë ē ė ę", "i" to "î ï í ī į ì", "l" to "ł",
        "n" to "ñ ń", "o" to "ô ö ò ó œ ø ō õ", "s" to "ß ś š", "u" to "û ü ù ú ū", "y" to "ÿ ý", "z" to "ž ź ż")
    private val ALT_ES = mapOf("a" to "á à ä â", "e" to "é è ë ê", "i" to "í ì ï î", "o" to "ó ò ö ô", "u" to "ú ü ù û", "n" to "ñ", "c" to "ç", "?" to "¿", "!" to "¡")
    private val ALT_RU = mapOf("е" to "ё", "ь" to "ъ")
    // Hindi (InScript): baris normal dan baris saat shift aktif
    private val HI1 = "ौ ै ा ी ू ब ह ग द ज ड".split(' ')
    private val HI2 = "ो े ् ि ु प र क त च ट".split(' ')
    private val HI3 = "ं म न व ल स य ृ".split(' ')
    private val HI_SHIFT: Map<String, String> =
        (HI1 + HI2 + HI3).zip("औ ऐ आ ई ऊ भ ङ घ ध झ ढ ओ ए अ इ उ फ ञ ख थ छ ठ ँ ण ष ळ श ॉ ऑ ऋ".split(' ')).toMap()
    private val ALT_HI = mapOf("ं" to "ँ ः ऽ", "ज" to "ज़ ज्ञ", "क" to "क़ क्ष", "त" to "त्र", "स" to "श ष श्र",
        "ड" to "ड़", "ढ" to "ढ़", "फ" to "फ़", "ख" to "ख़", "ग" to "ग़", "र" to "ऱ ॅ", "ृ" to "ॄ ऋ", "न" to "ऩ ण", "य" to "य़", "द" to "। ॥ ़")

    /** Huruf yang benar-benar ditampilkan/diketik (Hindi: shift menukar ke set karakter kedua). */
    private fun hi(label: String): String = if (langIdx == Langs.HI && page == 0 && shift != 0) HI_SHIFT[label] ?: label else label

    private val ALT_AR = mapOf("ا" to "أ إ آ ء", "و" to "ؤ", "ي" to "ئ ى", "ه" to "ة")
    private var toneBase: String? = null
    private var toneVars: List<String> = emptyList()
    private var toneHover = -1
    private val toneRect = RectF()
    private var toneAbove = true
    private var zoomD0 = 0f
    private var zoomZ0 = 1f
    private var combineBtn: Pair<String, String>? = null
    private var combineMode = false
    private val combineSel = ArrayList<String>()
    private var genFiles: List<File> = emptyList()
    private var userName = ""
    private var nameShow = 0
    private var nameSkew = 0
    private var nameRot = 0
    private val layouts = HashMap<Long, StaticLayout>()

    init {
        applyTheme(false)
        repo.onChange = {
            repo.face?.let { pEmoji.typeface = it; pTab.typeface = it }
            invalidate()
        }
        repo.load()
        if (repo.recents().isNotEmpty()) tab = 1
        loadPrefs()
    }

    // ---------- tema ----------
    private fun applyTheme(isLight: Boolean) {
        light = isLight
        if (!isLight) {
            cBg = 0xFF191919.toInt(); cKey = 0xFF3B3B3B.toInt(); cFunc = 0xFF3B3B3B.toInt(); cFuncDown = 0xFF646464.toInt()
            cPopup = 0xFF6A6A6A.toInt(); cDiv = 0xFF424242.toInt(); cSug = 0xFFB0B0B0.toInt()
            cBlue = 0xFF0464DF.toInt(); cBlueDown = 0xFF3A86E8.toInt(); cHint = 0xFF8E8E93.toInt(); cFg = Color.WHITE
            cShadow = 0; cMenuBg = 0xFF3A3A3C.toInt(); cMenuSel = 0xFF59595D.toInt(); cCell = 0xFF262626.toInt()
            cTabSel = 0xFF4A4A4A.toInt(); cPill = 0xFF3B3B3B.toInt()
        } else {
            cBg = 0xFFD2D4DB.toInt(); cKey = 0xFFFFFFFF.toInt(); cFunc = 0xFFADB2BD.toInt(); cFuncDown = 0xFFFFFFFF.toInt()
            cPopup = 0xFFFFFFFF.toInt(); cDiv = 0xFFB7B9C0.toInt(); cSug = 0xFF6E6E73.toInt()
            cBlue = 0xFF007AFF.toInt(); cBlueDown = 0xFF4DA0FF.toInt(); cHint = 0xFF6E6E73.toInt(); cFg = Color.BLACK
            cShadow = 0x55000000; cMenuBg = 0xFFF1F1F5.toInt(); cMenuSel = 0xFFD6D8DE.toInt(); cCell = 0xFFE4E5EA.toInt()
            cTabSel = 0xFFC3C6CE.toInt(); cPill = 0xFFC4C7CF.toInt()
        }
        pStroke.color = cFg; pFill.color = cFg; pTxt.color = cFg
    }

    private fun isLandNow() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    fun glassOn() = material || customTheme != null
    fun cornerPx(): Float = 40f * resources.displayMetrics.density

    private var cBgRes = 0xFF1F1F1F.toInt()
    private var opacity = 100
    private var bgDrawable: android.graphics.drawable.Drawable? = null

    /** Konteks dengan mode terang/gelap sesuai pengaturan keyboard (bukan mode sistem), untuk membaca values-night. */
    private fun themedCtx(isLight: Boolean): Context {
        val cfg = Configuration(resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (isLight) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES)
        return context.createConfigurationContext(cfg)
    }

    /** Warna dan latar dari res/values(-night)/colors.xml dan res/drawable/keyboard_background.xml. */
    private fun applyColors(isLightIn: Boolean) {
        val ct = customTheme
        val isLight = if (ct != null) !ct.dark else isLightIn
        applyTheme(isLight)
        glassNow = glassOn()
        if (!glassNow) return
        val tc = themedCtx(isLight)
        cKey = tc.getColor(R.color.keyboard_key); cFunc = tc.getColor(R.color.keyboard_special_key)
        cFg = tc.getColor(R.color.keyboard_text); cBgRes = tc.getColor(R.color.keyboard_bg)
        pStroke.color = cFg; pFill.color = cFg; pTxt.color = cFg
        if (!isLight) { cShadow = 0x38000000; cDiv = 0x30FFFFFF; cSug = 0xFFD6D6DB.toInt() }
        else { cDiv = 0x30000000; cSug = 0xFF4A4A50.toInt() }
        bgDrawable = try { tc.getDrawable(R.drawable.keyboard_background)?.mutate() } catch (_: Exception) { null }
        if (ct != null) applyCustom(ct)
    }

    // ---------- tema buatan sendiri ----------
    private var customTheme: KbTheme? = null
    private var previewOnly = false
    private var customBg: ThemeBg? = null
    private var customPhoto: Bitmap? = null
    private var customPhotoKey = ""
    private val accImgs = HashMap<String, Bitmap?>()
    private val pKeyLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pAcc = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { textAlign = Paint.Align.CENTER }

    /** Radius blur jendela (piksel) menurut pengaturan "Kekuatan blur" (0 = tanpa blur). */
    fun blurRadiusPx(): Int = (prefs.getInt("bg_blur", 40) * 0.8f * resources.displayMetrics.density).toInt()

    fun customActive() = customTheme != null
    /** Blur jendela hanya dipakai bila latar memakai kaca bawaan. */
    fun blurWanted(): Boolean = customTheme?.let { it.bgMode == 0 } ?: true

    /** Dipakai editor tema: pratinjau memakai tema yang sedang diedit tanpa menyimpannya. */
    fun setPreviewTheme(t: KbTheme?) {
        previewOnly = true; customTheme = t
        applyColors(light)
        invalidate()
    }

    private fun al(c: Int, pct: Int) = (c and 0x00FFFFFF) or ((pct.coerceIn(0, 100) * 255 / 100) shl 24)
    private fun lighten(c: Int) = Color.rgb(minOf(255, Color.red(c) + 45), minOf(255, Color.green(c) + 45), minOf(255, Color.blue(c) + 45))

    private fun applyCustom(ct: KbTheme) {
        cKey = al(ct.keyColor, ct.keyAlpha)
        cFunc = al(ct.funcColor, ct.keyAlpha)
        cFuncDown = al(ct.keyColor, (ct.keyAlpha + 28).coerceAtMost(100))
        cFg = ct.textColor
        cBlue = ct.accent; cBlueDown = lighten(ct.accent)
        cHint = al(ct.textColor, 65); cSug = al(ct.textColor, 88); cDiv = al(ct.textColor, 20)
        cShadow = if (ct.shadow) 0x44000000 else 0
        val lum = (Color.red(ct.textColor) * 299 + Color.green(ct.textColor) * 587 + Color.blue(ct.textColor) * 114) / 1000
        cPopup = if (lum > 140) 0xFF4A4A52.toInt() else 0xFFF2F2F7.toInt()
        pStroke.color = cFg; pFill.color = cFg; pTxt.color = cFg
        if (ct.bgMode != 0) {
            val key = ct.photo + "|" + ct.blur + "|" + ct.bgMode
            if (key != customPhotoKey) { customPhotoKey = key; customPhoto = if (ct.bgMode == 2) ThemeStore.loadPhoto(context, ct) else null }
            customBg = ThemeBg(context, ct, customPhoto)
        } else customBg = null
    }

    private fun accBitmap(n: String): Bitmap? {
        if (accImgs.containsKey(n)) return accImgs[n]
        accImgs[n] = null
        exec.execute {
            val b = try { BitmapFactory.decodeFile(ThemeStore.imageFile(context, n).path) } catch (_: Exception) { null }
            post { accImgs[n] = b; invalidate() }
        }
        return null
    }

    private fun drawAccessories(c: Canvas, front: Boolean) {
        val ct = customTheme ?: return
        if (ct.accs.isEmpty() || page == 3 || page == 4 || searchMode) return
        val w = width.toFloat(); val h = height.toFloat()
        for (a in ct.accs) {
            if (a.front != front) continue
            val cx = a.x * w; val cy = a.y * h; val sz = a.size * w
            c.save(); c.rotate(a.rot, cx, cy)
            pAcc.color = Color.WHITE
            pAcc.alpha = (a.alpha * 255).toInt().coerceIn(0, 255)
            if (a.type == 0) {
                repo.face?.let { pAcc.typeface = it }
                pAcc.textSize = sz * 0.82f
                c.drawText(a.value, cx, cy + pAcc.textSize * 0.35f, pAcc)
            } else {
                val b = accBitmap(a.value)
                if (b != null) {
                    val ar = b.width.toFloat() / b.height
                    val dw = if (ar >= 1f) sz else sz * ar; val dh = if (ar >= 1f) sz / ar else sz
                    rf.set(cx - dw / 2, cy - dh / 2, cx + dw / 2, cy + dh / 2)
                    c.drawBitmap(b, null, rf, pAcc)
                }
            }
            c.restore()
        }
    }

    /** true = latar kaca digambar oleh jendela keyboard (juga di bawah bar navigasi), jadi view tidak menggambar latar sendiri. */
    var windowBg = false
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Salinan latar kaca (warna + keburaman sesuai pengaturan) untuk dipasang sebagai latar jendela keyboard. */
    /** @param realBlur true bila blur jendela sungguhan aktif; bila tidak, latar memakai kaca berkabut (FrostBg). */
    fun materialDrawable(realBlur: Boolean = true): android.graphics.drawable.Drawable? {
        if (!glassOn()) return null
        val ct = customTheme
        if (ct != null && ct.bgMode != 0) return ThemeBg(context, ct, customPhoto)
        if (!realBlur) {
            val fr = BlurCaptureService.frame
            if (BlurCaptureService.running && fr != null) {
                val dm = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(dm)
                return BlurBg(context, fr, cBgRes and 0x00FFFFFF, Color.alpha(cBgRes) / 255f * opacity / 100f,
                    prefs.getInt("bg_blur", 40), (cornerPx() * 3).toInt(), dm.heightPixels, light)
            }
            return FrostBg(context, cBgRes and 0x00FFFFFF, Color.alpha(cBgRes) / 255f, opacity,
                prefs.getInt("bg_blur", 40).coerceIn(0, 100), light)
        }
        val d = try { bgDrawable?.constantState?.newDrawable()?.mutate() } catch (_: Exception) { null }
        if (d != null) { d.alpha = 255 * opacity / 100; return d }
        return android.graphics.drawable.GradientDrawable().apply {
            setColor(materialColor()); cornerRadius = cornerPx()
        }
    }

    private fun materialRgb(): Int = cBgRes or (0xFF shl 24)
    private fun materialColor(): Int = (cBgRes and 0x00FFFFFF) or ((Color.alpha(cBgRes) * opacity / 100) shl 24)

    /** Warna bar navigasi: bila latar kaca aktif, bar dibuat transparan supaya latar (dan blur) keyboard menerus ke bawah tanpa strip. */
    fun bgColor(): Int {
        if (!glassOn()) return cBg
        return Color.TRANSPARENT
    }
    fun isLight(): Boolean = light

    /** Latar memakai res/drawable/keyboard_background.xml; sudut bawahnya diletakkan di luar layar (hanya sudut atas membulat). */
    private fun drawBackground(c: Canvas) {
        val r = cornerPx()
        val ct = customTheme
        if (ct != null && ct.bgMode != 0) {
            val bg = customBg
            if (bg != null) { bg.setBounds(0, 0, width, height + (r * 2).toInt()); bg.draw(c); return }
        }
        if (!glassNow) { rf.set(0f, 0f, width.toFloat(), height + r + 1f); pKey.color = cBg; c.drawRoundRect(rf, r, r, pKey); return }
        val d = bgDrawable
        if (d == null) { rf.set(0f, 0f, width.toFloat(), height + r + 1f); pKey.color = materialColor(); c.drawRoundRect(rf, r, r, pKey); return }
        d.alpha = 255 * opacity / 100
        d.setBounds(0, 0, width, height + (r * 2).toInt())
        d.draw(c)
    }

    fun loadPrefs() {
        val t = prefs.getInt("theme", 0)
        val sysDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        material = prefs.getBoolean("material", true)
        opacity = prefs.getInt("bg_opacity", 100).coerceIn(30, 100)
        if (!previewOnly) customTheme = ThemeStore.active(context)
        applyColors(t == 1 || (t == 2 && !sysDark))
        layouts.clear()
        searchEnabled = prefs.getBoolean("emoji_search", true)
        userName = prefs.getString("user_name", "") ?: ""
        pinned = (prefs.getString("pinned_emoji", "") ?: "").split("|").filter { it.isNotEmpty() }.toMutableList()
        keysCache.clear()
        langIdx = Langs.cur(context)
        nameShow = prefs.getInt("name_show", 0)
        nameSkew = prefs.getInt("name_skew", 0)
        nameRot = prefs.getInt("name_rot", 0)
        searchScale = prefs.getInt("search_h", 100) / 100f
        val nhf = prefs.getInt("kb_h", 100) / 100f
        val ndy = prefs.getInt("icon_y", 0).toFloat()
        val nsz = prefs.getInt("icon_sz", 100) / 100f
        oneHand = prefs.getInt("onehand", 0)
        val nmode = prefs.getInt("left_icon", 0); val nscan = prefs.getBoolean("icon_scan", true)
        val nsd = (prefs.getInt("sug_h", 100) - 100) * 0.8f
        pTxt.typeface = Fonts.main(context)
        if (nhf != userHf || ndy != iconDy || nsz != iconSz || nmode != iconMode || nscan != iconScan || nsd != sugDelta) {
            userHf = nhf; hf = nhf * (if (land) 0.5f else 1f); iconDy = ndy; iconSz = nsz; iconMode = nmode; iconScan = nscan; sugDelta = nsd
            keysCache.clear()
            requestLayout()
        }
        syncGeometry()
        invalidate()
    }

    // ---------- tata letak ----------
    private fun ky(y: Float) = (y + sugDelta) * hf
    private fun kh() = 120f * hf
    private fun iconCy() = if (wide) 332f * hf + iconDy * 0.4f else ky(838f) + iconDy
    private fun dw() = if (wide) LW else DW
    private fun keyR(): Float {
        val ct = customTheme
        if (ct != null) return (ct.keyRadius * 0.2f) * resources.displayMetrics.density / scale
        return if (glassNow) 13f * resources.displayMetrics.density / scale else if (wide) 14f else 21f
    }
    private fun sugBottom() = if (wide) 92f * hf else ky(165f)
    private fun landPanelPx(w: Int): Float {
        val maxH = resources.displayMetrics.heightPixels * 0.55f - bottomInset
        return min(LH * w / LW * userHf, maxH)
    }

    /** Landscape: huruf/angka memakai tata letak lebar; emoji/clipboard tetap di tengah. Tingginya sama. */
    private fun syncGeometry() {
        val w = width
        if (land && w > 0) {
            val wantWide = !searchMode
            val panel = landPanelPx(w)
            wide = wantWide
            if (wide) {
                scale = w / LW; landOff = 0f
                hf = panel / (LH * scale)
                tf = 0.68f * min(1f, hf)
            } else {
                hf = userHf * 0.5f; tf = 0.62f
                scale = min(panel / ((DH + sugDelta) * hf), w / DW)
                landOff = max(0f, (w - DW * scale) / 2f)
            }
        } else if (!land) { wide = false }
        if (glassOn() != glassNow) applyColors(light)
    }

    private fun spread(chars: List<String>, left: Float, right: Float, y: Float, gap: Float = 12f): List<Key> {
        val w = (right - left - (chars.size - 1) * gap) / chars.size
        return chars.mapIndexed { i, c -> Key(c, c[0].code, left + i * (w + gap), y * hf, w, 53f * hf, K_LETTER) }
    }

    private fun letters(s: String) = s.map { it.toString() }

    /** Tata letak landscape sesuai gambar: tombol di tengah, emoji kiri bawah dan mikrofon kanan bawah di luar tombol. */
    private fun buildWide(p: Int): List<Key> {
        val k = ArrayList<Key>()
        val x0 = 236f; val x1 = 1632f
        val y1 = 96f; val y2 = 165f; val y3 = 234f; val y4 = 302f
        val h = 53f * hf
        fun fn(label: String, code: Int, x: Float, y: Float, w: Float) = Key(label, code, x, y * hf, w, h, K_FUNC)
        if (p == 0) when (langIdx) {
            Langs.RU -> {
                k += spread(letters("ЙЦУКЕНГШЩЗХ"), x0, x1, y1)
                k += spread(letters("ФЫВАПРОЛДЖЭ"), x0, x1, y2)
                k += fn("shift", SHIFT, x0, y3, 128f)
                k += spread(letters("ЯЧСМИТЬБЮ"), 376f, 1492f, y3)
                k += fn("del", DEL, 1504f, y3, 128f)
            }
            Langs.HI -> {
                k += spread(HI1, x0, x1, y1, 10f)
                k += spread(HI2, x0, x1, y2, 10f)
                k += fn("shift", SHIFT, x0, y3, 128f)
                k += spread(HI3, 376f, 1492f, y3, 10f)
                k += fn("del", DEL, 1504f, y3, 128f)
            }
            Langs.AR -> {
                k += spread(letters("ضصثقفغعهخحجد"), x0, x1, y1, 10f)
                k += spread(letters("شسيبلاتنمكطذ"), x0, x1, y2, 10f)
                k += spread(listOf("ئ", "ء", "ؤ", "ر", "لا", "ى", "ة", "و", "ز", "ظ"), x0, 1492f, y3, 10f)
                k += fn("del", DEL, 1504f, y3, 128f)
            }
            else -> {
                val pitch = (x1 - x0 + 12f) / 10f; val half = pitch / 2
                k += spread(letters("QWERTYUIOP"), x0, x1, y1)
                k += if (langIdx == Langs.ES) spread(letters("ASDFGHJKLÑ"), x0, x1, y2)
                    else spread(letters("ASDFGHJKL"), x0 + half, x1 - half, y2)
                k += fn("shift", SHIFT, x0, y3, 172f)
                k += spread(letters("ZXCVBNM"), x0 + pitch + half, x1 - pitch - half, y3)
                k += fn("del", DEL, x1 - 172f, y3, 172f)
            }
        } else {
            k += spread(letters(if (p == 1) "1234567890" else "[]{}#%^*+="), x0, x1, y1)
            k += spread(letters(if (p == 1) "-/:;()$&@\"" else "_\\|~<>€£¥•"), x0, x1, y2)
            k += fn(if (p == 1) "#+=" else "123", SYM, x0, y3, 172f)
            k += spread(if (langIdx == Langs.AR) listOf(".", "،", "؟", "!", "'") else if (langIdx == Langs.HI) listOf("।", ",", "?", "!", ".") else listOf(".", ",", "?", "!", "'"), 450f, 1418f, y3)
            k += fn("del", DEL, x1 - 172f, y3, 172f)
        }
        k += if (p == 0) fn("123", NUM, x0, y4, 270f) else fn("ABC", ABC, x0, y4, 270f)
        k += fn(" ", SPACE, 518f, y4, 832f)
        k += fn("\n", RET, 1362f, y4, 270f)
        val s = 90f * iconSz
        k += Key("emoji", EMOJI, 83f - s / 2, iconCy() - s / 2, s, s, K_ICON)
        if (iconMode != 1) k += Key("globe", GLOBE, 191f - s / 2, iconCy() - s / 2, s, s, K_ICON)
        k += Key("mic", MIC, 1785f - s / 2, iconCy() - s / 2, s, s, K_ICON)
        k += pinKeys()
        return k
    }

    /** Number pad ala iOS. */
    private fun buildPad(): List<Key> {
        val k = ArrayList<Key>()
        val xs: FloatArray; val ys: FloatArray; val w: Float; val h: Float
        if (wide) {
            w = (1396f - 24f) / 3; h = 83f * hf
            xs = floatArrayOf(236f, 236f + w + 12f, 236f + 2 * (w + 12f))
            ys = floatArrayOf(18f * hf, 113f * hf, 208f * hf, 303f * hf)
        } else {
            w = 346f; h = 134f * hf
            xs = floatArrayOf(9f, 367f, 725f)
            ys = floatArrayOf(ky(48f), ky(199f), ky(350f), ky(501f))
        }
        for (i in 0 until 9) k += Key("${i + 1}", '1'.code + i, xs[i % 3], ys[i / 3], w, h, K_PAD)
        if (padExtra.isNotEmpty()) k += Key(padExtra, padExtra[0].code, xs[0], ys[3], w, h, K_PAD)
        k += Key("0", '0'.code, xs[1], ys[3], w, h, K_PAD)
        k += Key("del", DEL, xs[2], ys[3], w, h, K_PLAIN)
        k += Key("ABC", ABC, 20f, iconCy() - 45f, 150f, 90f, K_PLAIN)
        k += Key("↵", RET, dw() - 170f, iconCy() - 45f, 150f, 90f, K_PLAIN)
        return k
    }

    /** Baris tombol yang dibagi rata antara left..right. */
    private fun fitRow(chars: List<String>, left: Float, right: Float, y: Float, gap: Float): List<Key> {
        val n = chars.size; val w = (right - left - (n - 1) * gap) / n
        return chars.mapIndexed { i, c -> Key(c, c[0].code, left + i * (w + gap), ky(y), w, kh(), K_LETTER) }
    }

    private fun row(chars: List<String>, x0: Float, pitch: Float, w: Float, y: Float): List<Key> =
        chars.mapIndexed { i, c -> Key(c, c[0].code, x0 + i * pitch, ky(y), w, kh(), K_LETTER) }

    private fun savePinned() { prefs.edit().putString("pinned_emoji", pinned.joinToString("|")).apply(); keysCache.clear(); invalidate() }

    /** Emoji yang disematkan, ditampilkan di baris bawah di antara ikon kiri dan mic. */
    private fun pinKeys(): List<Key> {
        val cap = if (wide) 8 else 5
        val list = pinned.take(cap)
        val s = 90f * iconSz
        val pitch = if (wide) 130f else 112f
        val mid = if (wide) 990f else 550f
        return list.mapIndexed { i, e ->
            val cx = mid + (i - (list.size - 1) / 2f) * pitch
            Key(e, PIN0 - i, cx - s / 2, iconCy() - s / 2, s, s, K_ICON)
        }
    }

    private fun pinItem(item: String) {
        if (item.startsWith("@")) return
        if (pinned.contains(item)) { Toast.makeText(context, Lang.tr("Emoji sudah tersemat"), Toast.LENGTH_SHORT).show(); return }
        pinned.add(item); while (pinned.size > 8) pinned.removeAt(0)
        savePinned()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(context, Lang.tr("Emoji disematkan di baris bawah"), Toast.LENGTH_SHORT).show()
    }

    private val pinLong = Runnable {
        val k = pinKeyTarget ?: return@Runnable
        down.clear()
        pinned.remove(k.label); savePinned()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(context, Lang.tr("Sematan emoji dilepas"), Toast.LENGTH_SHORT).show()
    }

    private fun drawPinZone(c: Canvas) {
        if (!zoomActive || isStickerTab() || zoomItem?.startsWith("@") == true) return
        val h = 96f
        pinZone.set(if (wide) 260f else 200f, iconCy() - h / 2, if (wide) 1700f else 890f, iconCy() + h / 2)
        pKey.color = if (pinHover) cBlueDown else cPill
        c.drawRoundRect(pinZone, h / 2, h / 2, pKey)
        pTxt.textAlign = Paint.Align.CENTER; pTxt.textSize = ts(38f)
        pTxt.color = if (pinHover) Color.WHITE else cHint
        c.drawText(Lang.tr(if (pinHover) "Lepas untuk menyematkan" else "Seret ke sini untuk menyematkan"), pinZone.centerX(), pinZone.centerY() + 13f * tf, pTxt)
        pTxt.color = cFg
    }

    private fun iconKeys(): List<Key> {
        val s = 90f * iconSz
        val out = ArrayList<Key>()
        fun add(label: String, code: Int, cx: Float) { out += Key(label, code, cx - s / 2, iconCy() - s / 2, s, s, K_ICON) }
        val both = iconMode == 2
        if (iconMode != 1) add("globe", GLOBE, if (both) 100f else 135f)
        if (iconMode >= 1) add("emoji", EMOJI, if (both) 218f else 135f)
        add("mic", MIC, 945f)
        return out
    }

    private fun bottomRow(first: Key, second: Key): List<Key> =
        if (leftEmoji) listOf(
            Key(first.label, first.code, first.x, first.y, 252f, first.h, first.kind),
            Key(" ", SPACE, 290f, ky(628f), 500f, kh(), K_FUNC),
            Key("\n", RET, 808f, ky(628f), 252f, kh(), K_FUNC)
        ) + iconKeys() + pinKeys()
        else listOf(
            first, second,
            Key(" ", SPACE, 298f, ky(628f), 492f, kh(), K_FUNC),
            Key("\n", RET, 808f, ky(628f), 252f, kh(), K_FUNC)
        ) + iconKeys() + pinKeys()

    private fun build(p: Int): List<Key> {
        val ck = langIdx * 16 + p + (if (wide) 8 else 0)
        keysCache[ck]?.let { return it }
        if (p == 5) return buildPad().also { keysCache[ck] = it }
        if (wide && p < 3) return buildWide(p).also { keysCache[ck] = it }
        val k = ArrayList<Key>()
        when (p) {
            0 -> {
                val bottom = bottomRow(Key("123", NUM, 20f, ky(628f), 121f, kh(), K_FUNC), Key("emoji", EMOJI, 160f, ky(628f), 121f, kh(), K_FUNC))
                when (langIdx) {
                    Langs.RU -> {
                        k += fitRow("ЙЦУКЕНГШЩЗХ".map { it.toString() }, 20f, 1060f, 182f, 10f)
                        k += fitRow("ФЫВАПРОЛДЖЭ".map { it.toString() }, 20f, 1060f, 331f, 10f)
                        k += Key("shift", SHIFT, 20f, ky(479f), 121f, kh(), K_FUNC)
                        k += fitRow("ЯЧСМИТЬБЮ".map { it.toString() }, 152f, 925f, 479f, 10f)
                        k += Key("del", DEL, 937f, ky(479f), 123f, kh(), K_FUNC)
                    }
                    Langs.HI -> {
                        k += fitRow(HI1, 20f, 1060f, 182f, 10f)
                        k += fitRow(HI2, 20f, 1060f, 331f, 10f)
                        k += Key("shift", SHIFT, 20f, ky(479f), 121f, kh(), K_FUNC)
                        k += fitRow(HI3, 152f, 925f, 479f, 10f)
                        k += Key("del", DEL, 937f, ky(479f), 123f, kh(), K_FUNC)
                    }
                    Langs.AR -> {
                        k += fitRow("ضصثقفغعهخحجد".map { it.toString() }, 20f, 1060f, 182f, 8f)
                        k += fitRow("شسيبلاتنمكطذ".map { it.toString() }, 20f, 1060f, 331f, 8f)
                        k += fitRow(listOf("ئ", "ء", "ؤ", "ر", "لا", "ى", "ة", "و", "ز", "ظ"), 20f, 925f, 479f, 8f)
                        k += Key("del", DEL, 937f, ky(479f), 123f, kh(), K_FUNC)
                    }
                    else -> {
                        k += row("QWERTYUIOP".map { it.toString() }, 20f, 105.6f, 88f, 182f)
                        if (langIdx == Langs.ES) k += row("ASDFGHJKLÑ".map { it.toString() }, 20f, 105.6f, 88f, 331f)
                        else k += row("ASDFGHJKL".map { it.toString() }, 72f, 105.6f, 88f, 331f)
                        k += Key("shift", SHIFT, 20f, ky(479f), 121f, kh(), K_FUNC)
                        k += row("ZXCVBNM".map { it.toString() }, 178f, 105.6f, 88f, 479f)
                        k += Key("del", DEL, 937f, ky(479f), 123f, kh(), K_FUNC)
                    }
                }
                k += bottom
            }
            1, 2 -> {
                val r1 = if (p == 1) "1234567890" else "[]{}#%^*+="
                val r2 = if (p == 1) "-/:;()$&@\"" else "_\\|~<>€£¥•"
                k += row(r1.map { it.toString() }, 20f, 105.6f, 88f, 182f)
                k += row(r2.map { it.toString() }, 20f, 105.6f, 88f, 331f)
                k += Key(if (p == 1) "#+=" else "123", SYM, 20f, ky(479f), 121f, kh(), K_FUNC)
                k += row(if (langIdx == Langs.AR) listOf(".", "،", "؟", "!", "'") else if (langIdx == Langs.HI) listOf("।", ",", "?", "!", ".") else listOf(".", ",", "?", "!", "'"), 188f, 144f, 126f, 479f)
                k += Key("del", DEL, 937f, ky(479f), 123f, kh(), K_FUNC)
                k += bottomRow(Key("ABC", ABC, 20f, ky(628f), 121f, kh(), K_FUNC), Key("emoji", EMOJI, 160f, ky(628f), 121f, kh(), K_FUNC))
            }
            else -> {
                k += Key("ABC", ABC, 20f, iconCy() - 45f, 150f, 90f, K_PLAIN)
                if (p == 3) k += Key("del", DEL, if (wide) 1560f else 937f, tabCy() - 42f, 123f, 84f, K_PLAIN)
                val ms = 90f * iconSz
                k += Key("mic", MIC, (if (wide) 1785f else 945f) - ms / 2, iconCy() - ms / 2, ms, ms, K_ICON)
            }
        }
        keysCache[ck] = k
        return k
    }

    // geometri panel emoji (mengikuti proporsi emoji iPhone asli)
    private fun tabCy() = if (wide) 338f * hf else ky(687f)
    private fun gridTop() = if (wide) 88f * hf else ky(144f)
    private fun rowH() = if (wide) 100f * hf else 126f * hf
    private val GX0 = 8f

    private fun keys() = build(page)

    // ---------- isi grid ----------
    private fun isStickerTab() = query.isEmpty() && tab == 0
    private var cachedQ = ""
    private var cachedRes: List<String> = emptyList()
    private fun searchRes(): List<String> {
        if (query != cachedQ) { cachedQ = query; cachedRes = repo.search(query) }
        return cachedRes
    }
    private fun gridItems(): List<String> = when {
        query.isNotEmpty() -> searchRes()
        tab == 0 -> emptyList()
        tab == 1 -> genFiles.map { "@" + it.name } + repo.recents()
        else -> repo.byCat[EmojiRepo.CATS[tab - 2]] ?: emptyList()
    }
    private fun gridRows() = if (isStickerTab()) (if (wide) 1 else 2) else (if (wide) 2 else 4)
    private fun cellH() = if (isStickerTab()) rowH() * 2 else rowH()
    private fun cellW() = if (isStickerTab()) cellH() else (if (wide) 118f else 145f)
    private fun itemCount(): Int = if (isStickerTab()) stickerFiles.size + 1 else gridItems().size
    private fun maxScroll(): Float {
        if (page == 4) {
            val cols = ceil(clipItems.size / clipRows().toFloat())
            return max(0f, cols * (clipCardW() + 14f) * scale - dw() * scale + 20f * scale)
        }
        val cols = ceil(itemCount() / gridRows().toFloat())
        return max(0f, cols * cellW() * scale - dw() * scale + 20f * scale)
    }

    fun reloadStickers() {
        stickerFiles = StickerStore.list(context)
        genFiles = GenStore.list(context)
        invalidate()
    }

    private fun thumb(f: File): Bitmap? {
        val key = f.path
        thumbs[key]?.let { return it }
        if (loading.add(key)) {
            exec.execute {
                try {
                    val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(key, o)?.let { thumbs[key] = it }
                } catch (_: Exception) {}
                postInvalidate()
            }
        }
        return null
    }

    // ---------- ukuran ----------
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        val isLand = isLandNow()
        if (isLand != land) {
            land = isLand
            hf = userHf; tf = 1f; wide = false
            keysCache.clear()
        }
        val h = if (land) landPanelPx(w).toInt() + bottomInset
            else { scale = w / DW; landOff = 0f; ((DH + sugDelta) * hf * scale).toInt() + bottomInset }
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        keysCache.clear()
        syncGeometry()
    }

    override fun onApplyWindowInsets(i: WindowInsets): WindowInsets {
        @Suppress("DEPRECATION")
        val b = i.systemWindowInsetBottom
        // bila bar sistem disembunyikan, sisakan jarak kecil untuk gestur
        val pad = if (barHidden) maxOf(b, (8f * resources.displayMetrics.density).toInt()) else b
        if (pad != bottomInset) { bottomInset = pad; requestLayout() }
        onInsetsChanged?.invoke()
        return i
    }

    fun release() { zoomer.hideNow(); sounds.release(); exec.shutdown() }

    /** Saran tempel gambar (thumbnail gambar yang baru disalin), seperti saran paste di iOS. */
    fun setClipSuggestion(f: File?) {
        if (f == clipSugFile) return
        clipSugFile = f; clipSugBmp = null
        invalidate(0, 0, width, (sugBottom() * scale).toInt())
        if (f == null) return
        exec.execute {
            val b = try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                var ss = 1; while (o.outWidth / ss > 256 && o.outHeight / ss > 256) ss *= 2
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ss })
            } catch (_: Exception) { null }
            post { if (clipSugFile == f) { clipSugBmp = b; invalidate(0, 0, width, (sugBottom() * scale).toInt()) } }
        }
    }

    fun setCombine(p: Pair<String, String>?) { combineBtn = p; invalidate(0, 0, width, (sugBottom() * scale).toInt()) }

    // ---------- API untuk service ----------
    fun setSuggestions(a: String, b: String, c: String, boldMiddle: Boolean) {
        for (i in 0..2) fromSug[i] = curSug[i]
        sug[0] = a; sug[1] = b; sug[2] = c; sugBold = boldMiddle
        for (i in 0..2) curSug[i] = sug[i]
        fadeDur = (tapGap * 0.6f).toLong().coerceIn(70L, 220L)
        fadeStart = SystemClock.uptimeMillis()
        invalidate(0, 0, width, (sugBottom() * scale).toInt())
    }

    private fun fadeT(now: Long): Float = ((now - fadeStart).toFloat() / fadeDur).coerceIn(0f, 1f)

    fun resetPage() { page = 0; searchMode = false; query = ""; menuOpen = false; invalidate() }
    fun setNumberPage(extra: String) { page = 5; padExtra = extra; searchMode = false; menuOpen = false; keysCache.clear(); invalidate() }

    // ---------- gambar ----------
    private fun oneOff(): Float = if (oneHand == 1) 0f else width * (1f - ONE_F)

    override fun onDraw(c: Canvas) {
        syncGeometry()
        val s = scale
        if (!capturing) panelUsed = false
        if (!windowBg) drawBackground(c)
        drawAccessories(c, false)

        val oh = oneHand != 0 && !land
        if (oh) { c.save(); c.translate(oneOff(), 0f); c.scale(ONE_F, 1f) }
        if (land) { c.save(); c.translate(landOff, 0f) }
        c.save(); c.scale(s, s)
        if (page == 3) {
            drawEmojiTop(c)
            drawGrid(c, s)
            drawTabs(c)
        } else if (page == 4) {
            drawClipPage(c, s)
        } else if (searchMode) {
            drawSearchTop(c)
        } else if (page != 5 && !cursorMode) drawSuggestions(c)
        for (k in keys()) drawKey(c, k, down.indexOfValue(k) >= 0)
        for (i in 0 until down.size()) {
            val k = down.valueAt(i)
            if (k.kind == K_LETTER && page < 3) drawPopup(c, k)
        }
        if (swiping) drawTrail(c)
        if (!capturing) {
            if (menuOpen) drawMenu(c)
            drawPinZone(c)
            drawToneStrip(c)
            drawAccentStrip(c)
            if (prevItem != null) drawPreview(c)
        }
        c.restore()
        if (land) c.restore()
        if (oh) { c.restore(); drawOneHandButton(c) }
        drawAccessories(c, true)
        if (!capturing && !panelUsed) underBmp = null
    }

    private fun drawOneHandButton(c: Canvas) {
        val stripW = width * (1f - ONE_F)
        val cx = if (oneHand == 1) width - stripW / 2 else stripW / 2
        val cy = height * 0.5f
        pKey.color = cFunc; c.drawCircle(cx, cy, 34f * scale + 8f, pKey)
        pStroke.strokeWidth = 5f * scale + 1f
        val d = if (oneHand == 1) 1 else -1
        c.drawLine(cx - 8f * d * scale, cy - 14f * scale, cx + 8f * d * scale, cy, pStroke)
        c.drawLine(cx + 8f * d * scale, cy, cx - 8f * d * scale, cy + 14f * scale, pStroke)
        pStroke.strokeWidth = 5.5f
    }

    private fun drawMagnifier(c: Canvas, cx: Float, cy: Float) {
        pStroke.color = cHint; pStroke.strokeWidth = 5f
        c.drawCircle(cx - 4f, cy - 4f, 14f, pStroke)
        c.drawLine(cx + 6f, cy + 6f, cx + 17f, cy + 17f, pStroke)
        pStroke.color = cFg; pStroke.strokeWidth = 5.5f
    }

    private fun drawPill(c: Canvas, top: Float, bottom: Float, left: Float = 20f, right: Float = 1060f) {
        pKey.color = cPill
        rf.set(left, top, right, bottom)
        c.drawRoundRect(rf, (bottom - top) / 2, (bottom - top) / 2, pKey)
        val cy = (top + bottom) / 2
        drawMagnifier(c, left + 44f, cy)
        pTxt.textAlign = Paint.Align.LEFT; pTxt.textSize = ts(44f)
        if (query.isEmpty()) { pTxt.color = cHint; c.drawText(Lang.tr("Cari Emoji"), left + 84f, cy + 15f, pTxt) }
        else {
            pTxt.color = cFg
            var t = query; while (pTxt.measureText(t) > (right - left) - 280f && t.length > 1) t = t.drop(1)
            c.drawText(t, left + 84f, cy + 15f, pTxt)
            if (searchMode) { val x = left + 84f + pTxt.measureText(t) + 3f; pKey.color = cBlue; c.drawRect(x, cy - 24f, x + 3f, cy + 24f, pKey) }
            pKey.color = cHint; c.drawCircle(right - 45f, cy, 22f, pKey)
            pStroke.color = cPill; pStroke.strokeWidth = 4f
            c.drawLine(right - 53f, cy - 8f, right - 37f, cy + 8f, pStroke); c.drawLine(right - 37f, cy - 8f, right - 53f, cy + 8f, pStroke)
            pStroke.color = cFg; pStroke.strokeWidth = 5.5f
        }
        pTxt.textAlign = Paint.Align.CENTER; pTxt.color = cFg
    }

    /** Ikon "Genmoji": wajah dengan percikan plus. */
    private fun drawGenIcon(c: Canvas, cx: Float, cy: Float, color: Int) {
        pStroke.color = color; pFill.color = color; pStroke.strokeWidth = 3.4f
        rf.set(cx - 17f, cy - 15f, cx + 17f, cy + 19f); c.drawArc(rf, 55f, 280f, false, pStroke)
        c.drawCircle(cx - 6f, cy - 2f, 2.3f, pFill); c.drawCircle(cx + 6f, cy - 2f, 2.3f, pFill)
        rf.set(cx - 9f, cy + 1f, cx + 9f, cy + 13f); c.drawArc(rf, 20f, 140f, false, pStroke)
        c.drawLine(cx + 14f, cy - 24f, cx + 14f, cy - 12f, pStroke); c.drawLine(cx + 8f, cy - 18f, cx + 20f, cy - 18f, pStroke)
        pStroke.color = cFg; pFill.color = cFg; pStroke.strokeWidth = 5.5f
    }

    private fun drawGenButton(c: Canvas, top: Float, bottom: Float, left: Float, right: Float, label: String) {
        pKey.color = cPill
        rf.set(left, top, right, bottom); c.drawRoundRect(rf, (bottom - top) / 2, (bottom - top) / 2, pKey)
        val cy = (top + bottom) / 2
        val iconW = 46f
        pTxt.textSize = ts(38f); pTxt.color = cFg
        val tw = pTxt.measureText(label)
        val total = iconW + 12f + tw
        val x0 = (left + right) / 2 - total / 2
        if (label != Lang.tr("Batal")) drawGenIcon(c, x0 + 22f, cy + 2f, cFg)
        pTxt.textAlign = Paint.Align.LEFT
        c.drawText(label, if (label == Lang.tr("Batal")) (left + right) / 2 - tw / 2 else x0 + iconW + 12f, cy + 13f, pTxt)
        pTxt.textAlign = Paint.Align.CENTER
    }

    private fun drawEmojiTop(c: Canvas) {
        val h = (if (wide) 64f else 97f) * searchScale * hf
        val mid = if (wide) 46f * hf else ky(68.5f)
        val top = mid - h / 2; val bot = mid + h / 2
        val pr = if (wide) 1360f else 790f
        val gl = pr + 20f; val gr = dw() - 20f
        if (combineMode) {
            pKey.color = cPill; rf.set(20f, top, pr, bot); c.drawRoundRect(rf, (bot - top) / 2, (bot - top) / 2, pKey)
            val cy = (top + bot) / 2
            pTxt.textAlign = Paint.Align.LEFT; pTxt.textSize = ts(38f); pTxt.color = cHint
            c.drawText(if (combineSel.isEmpty()) Lang.tr("Pilih dua emoji…") else Lang.tr("Pilih satu lagi…"), 54f, cy + 13f * tf, pTxt)
            pEmoji.textSize = ts(56f)
            for (i in combineSel.indices) c.drawText(combineSel[i], pr - 150f + i * 76f, cy + 21f * tf, pEmoji)
            pTxt.textAlign = Paint.Align.CENTER; pTxt.color = cFg
            drawGenButton(c, top, bot, gl, gr, Lang.tr("Batal"))
        } else if (searchEnabled) {
            drawPill(c, top, bot, 20f, pr)
            drawGenButton(c, top, bot, gl, gr, Lang.tr("Gabung"))
        } else drawGenButton(c, top, bot, 20f, gr, Lang.tr("Gabung emoji"))
    }

    private fun drawSearchTop(c: Canvas) {
        val ph = 74f * searchScale
        drawPill(c, 10f, 10f + ph)
        val res = searchRes()
        pEmoji.textSize = ts(50f)
        val sy = 10f + ph + 10f
        for (i in 0 until min(res.size, 10)) c.drawText(res[i], 20f + i * 104f + 52f, sy + 40f, pEmoji)
    }

    private fun drawGrid(c: Canvas, s: Float) {
        val rows = gridRows(); val cw = cellW(); val ch = cellH(); val top = gridTop()
        c.save(); c.clipRect(0f, top, dw(), top + rows * ch)
        val off = scrollPx / s
        val first = max(0, ((off - GX0) / cw).toInt())
        val last = ((off + dw()) / cw).toInt() + 1
        if (isStickerTab()) {
            for (col in first..last) for (r in 0 until rows) {
                val idx = col * rows + r
                if (idx > stickerFiles.size) continue
                val x = GX0 + col * cw - off; val y = top + r * ch
                if (idx == 0) {
                    pKey.color = cFunc; rf.set(x + 8f, y + 8f, x + cw - 8f, y + ch - 8f); c.drawRoundRect(rf, 28f, 28f, pKey)
                    val ab = if (light) addLight else addDark
                    pBmp.alpha = 255; pBmp.colorFilter = null
                    rf.set(x + cw / 2 - 70f, y + ch / 2 - 70f, x + cw / 2 + 70f, y + ch / 2 + 70f)
                    c.drawBitmap(ab, null, rf, pBmp)
                } else {
                    pKey.color = cCell; rf.set(x + 8f, y + 8f, x + cw - 8f, y + ch - 8f); c.drawRoundRect(rf, 28f, 28f, pKey)
                    val b = thumb(stickerFiles[idx - 1])
                    if (b != null) { rf.set(x + 18f, y + 18f, x + cw - 18f, y + ch - 18f); c.drawBitmap(b, null, rf, pBmp) }
                }
            }
        } else {
            val items = gridItems()
            pEmoji.textSize = ts(if (wide) 100f else 93f)
            for (col in first..last) for (r in 0 until rows) {
                val idx = col * rows + r
                if (idx >= items.size) continue
                val it0 = items[idx]
                val ccx = GX0 + col * cw - off + cw / 2; val ccy = top + r * ch + ch / 2
                if (it0.startsWith("@")) {
                    val gb = thumb(File(GenStore.dir(context), it0.substring(1)))
                    if (gb != null) { rf.set(ccx - 50f, ccy - 50f, ccx + 50f, ccy + 50f); c.drawBitmap(gb, null, rf, pBmp) }
                } else c.drawText(repo.shown(it0), ccx, ccy + pEmoji.textSize * 0.355f, pEmoji)
            }
            if (items.isEmpty()) {
                pTxt.color = cHint; pTxt.textSize = ts(40f)
                c.drawText(if (query.isNotEmpty()) Lang.tr("Tidak ada hasil") else if (tab == 1) Lang.tr("Belum ada emoji terbaru") else Lang.tr("Memuat emoji…"), dw() / 2, top + rows * ch / 2, pTxt)
                pTxt.color = cFg
            }
        }
        c.restore()
    }

    private fun drawTabs(c: Canvas) {
        val cy = tabCy()
        for (i in 0..9) {
            val cx = (if (wide) 330f else 69f) + i * (if (wide) 120f else 82.5f)
            val sel = query.isEmpty() && i == tab
            if (sel) { pKey.color = cTabSel; c.drawCircle(cx, cy, if (wide) 34f else 40f, pKey) }
            // kanvas ikon jam 60px (penuh), ikon lain 120px (berpadding): disamakan ke ukuran iOS asli
            val half = (if (i == 1) 22f else 46.8f) * tf
            pTint.colorFilter = PorterDuffColorFilter(if (sel) cFg else cHint, PorterDuff.Mode.SRC_IN)
            rf.set(cx - half, cy - half, cx + half, cy + half)
            c.drawBitmap(catBmps[i], null, rf, pTint)
        }
        pTint.colorFilter = null
    }

    private fun drawSuggestions(c: Canvas) {
        val cy = if (wide) 48f * hf else 0.6f * (182f + sugDelta) * hf
        val mx = dw() / 2
        if (combineBtn != null) {
            pTxt.textSize = ts(44f); pTxt.color = cFg
            drawGenIcon(c, mx - 100f, cy, cFg)
            pTxt.textAlign = Paint.Align.LEFT
            c.drawText(Lang.tr("Gabungkan"), mx - 54f, cy + 15f * tf, pTxt)
            pTxt.textAlign = Paint.Align.CENTER
            return
        }
        pStroke.color = cDiv; pStroke.strokeWidth = 2f
        val d1 = if (wide) 700f else 363f; val d2 = if (wide) 1166f else 716f
        if (clipSugFile != null) {
            val sz = 66f * tf.coerceAtLeast(0.7f)
            val lbl = Lang.tr("Tempel gambar"); pTxt.textSize = ts(44f); pTxt.color = cFg; pTxt.isFakeBoldText = false
            val tw = pTxt.measureText(lbl); val total = sz + 18f + tw; val x0 = mx - total / 2
            c.drawLine(40f, cy - 35f * tf, 40f, cy + 35f * tf, pStroke)
            c.drawLine(dw() - 40f, cy - 35f * tf, dw() - 40f, cy + 35f * tf, pStroke)
            rf.set(x0, cy - sz / 2, x0 + sz, cy + sz / 2)
            val b = clipSugBmp
            if (b != null) {
                c.save(); path.reset(); path.addRoundRect(rf, 12f, 12f, Path.Direction.CW); c.clipPath(path)
                c.drawBitmap(b, null, rf, pBmp); c.restore()
            } else { pKey.color = cPill; c.drawRoundRect(rf, 12f, 12f, pKey) }
            pTxt.textAlign = Paint.Align.LEFT
            c.drawText(lbl, x0 + sz + 18f, cy + 15f * tf, pTxt)
            pTxt.textAlign = Paint.Align.CENTER
            return
        }
        c.drawLine(d1, cy - 35f * tf, d1, cy + 35f * tf, pStroke)
        c.drawLine(d2, cy - 35f * tf, d2, cy + 35f * tf, pStroke)
        pStroke.color = cFg; pStroke.strokeWidth = 5.5f
        pTxt.textSize = ts(48f)
        val xs = if (wide) floatArrayOf(467f, 933f, 1399f) else floatArrayOf(188f, 540f, 892f)
        val t = fadeT(SystemClock.uptimeMillis())
        for (i in 0..2) {
            if (fromSug[i] == curSug[i] || t >= 1f) drawSugText(c, curSug[i], xs[i], cy, i, 255)
            else {
                val aOld = (1f - t / 0.4f).coerceIn(0f, 1f)
                val aNew = ((t - 0.4f) / 0.6f).coerceIn(0f, 1f)
                if (aOld > 0f) drawSugText(c, fromSug[i], xs[i], cy, i, (aOld * 255).toInt())
                if (aNew > 0f) drawSugText(c, curSug[i], xs[i], cy, i, (aNew * 255).toInt())
            }
        }
        if (t < 1f) postInvalidateOnAnimation(0, 0, width, (sugBottom() * scale).toInt())
        pTxt.isFakeBoldText = false
        pTxt.color = cFg; pTxt.alpha = 255
    }

    private fun drawSugText(c: Canvas, t: String, x: Float, cy: Float, i: Int, a: Int) {
        if (t.isEmpty() || a <= 0) return
        val cp0 = t.codePointAt(0)
        if (cp0 >= 0x1F000 || cp0 in 0x2600..0x27BF || cp0 in 0x2B50..0x2B55) {
            pEmoji.textSize = ts(54f); pEmoji.alpha = a.coerceIn(0, 255)
            c.drawText(t, x, cy + 19f * tf, pEmoji); pEmoji.alpha = 255
            return
        }
        pTxt.color = if (i == 1 && sugBold) cFg else cSug
        pTxt.alpha = a.coerceIn(0, 255)
        pTxt.isFakeBoldText = (i == 1 && sugBold)
        var txt = t
        while (pTxt.measureText(txt) > 330f && txt.length > 3) txt = txt.dropLast(1)
        c.drawText(txt, x, cy + 17f * tf, pTxt)
    }

    private fun drawKey(c: Canvas, k: Key, pressed: Boolean) {
        if (k.kind == K_ICON) { drawIcon(c, k); return }
        val cx = k.x + k.w / 2; val cy = k.y + k.h / 2
        if (k.kind == K_PLAIN) {
            pTxt.color = if (pressed) cHint else cFg
            if (k.code == DEL) { pStroke.alpha = if (pressed) 120 else 255; c.save(); c.scale(tf, tf, cx, cy); drawDelete(c, cx, cy); c.restore(); pStroke.alpha = 255 }
            else if (k.code == RET) drawSf(c, sfReturn, cx, cy, 56f * tf, if (pressed) cHint else cFg)
            else { pTxt.textSize = ts(46f); c.drawText(k.label, cx, cy + 16f * tf, pTxt) }
            pTxt.color = cFg
            return
        }
        val isRet = k.code == RET
        val letterLook = k.kind == K_LETTER || k.kind == K_PAD || k.code == SPACE
        val base = when {
            isRet && showReturnArrow -> if (pressed) cBlueDown else cBlue
            letterLook -> if (pressed && k.code == SPACE) cFunc else if (pressed && k.kind == K_PAD) cFuncDown else cKey
            else -> if (pressed) cFuncDown else cFunc
        }
        val kct = customTheme
        val ins = if (kct != null) k.h * kct.keyInset / 200f else 0f
        if (cShadow != 0) {
            pKey.color = cShadow
            rf.set(k.x + ins, k.y + 2.5f + ins, k.x + k.w - ins, k.y + k.h + 2.5f - ins); c.drawRoundRect(rf, keyR(), keyR(), pKey)
        }
        val blank = cursorMode && page < 3
        pKey.color = if (!blank) base else when {
            isRet && showReturnArrow -> cBlue
            k.code == SHIFT -> if (light) 0xFFB4B8C2.toInt() else 0xFF9C9C9C.toInt()
            k.kind == K_LETTER || k.code == SPACE -> if (light) 0xFFE6E8ED.toInt() else 0xFF555555.toInt()
            else -> cFunc
        }
        rf.set(k.x + ins, k.y + ins, k.x + k.w - ins, k.y + k.h - ins)
        c.drawRoundRect(rf, keyR(), keyR(), pKey)
        if (kct != null && kct.keyStroke > 0) {
            pKeyLine.strokeWidth = kct.keyStroke * 0.6f * resources.displayMetrics.density / scale
            pKeyLine.color = kct.keyStrokeColor
            c.drawRoundRect(rf, keyR(), keyR(), pKeyLine)
        }
        if (blank) return
        pTxt.color = cFg
        if (k.kind == K_PAD) {
            val sub = PAD_SUB.getOrElse(k.code - '0'.code) { "" }
            pTxt.textSize = ts(62f)
            c.drawText(k.label, cx, cy + (if (k.code == '0'.code || k.code < '0'.code) 22f else 4f) * tf, pTxt)
            if (sub.isNotEmpty()) {
                pTxt.textSize = ts(24f); pTxt.letterSpacing = 0.18f; pTxt.isFakeBoldText = true
                c.drawText(sub, cx, cy + 42f * tf, pTxt)
                pTxt.letterSpacing = 0f; pTxt.isFakeBoldText = false
            }
            return
        }
        when (k.code) {
            SHIFT -> { c.save(); c.scale(tf, tf, cx, cy); drawShift(c, cx, cy); c.restore() }
            DEL -> { c.save(); c.scale(tf, tf, cx, cy); drawDelete(c, cx, cy); c.restore() }
            EMOJI -> { c.save(); c.scale(tf, tf, cx, cy); drawSmiley(c, cx, cy); c.restore() }
            RET -> if (showReturnArrow) { c.save(); c.scale(tf, tf, cx, cy); drawArrow(c, cx, cy); c.restore() } else { pTxt.textSize = ts(44f); c.drawText(returnLabel, cx, cy + 15f * tf, pTxt) }
            SPACE -> {
                val fl = SystemClock.uptimeMillis() - langFlashAt
                val flashing = langFlashAt != 0L && fl < 1600L
                if (flashing) postInvalidateOnAnimation()
                val fa = if (flashing && fl > 1200L) (1600L - fl) / 400f else 1f
                val n = if (flashing) langFlash else if ((nameShow == 1 || nameShow == 3) && userName.isNotBlank()) userName else ""
                if (n.isNotEmpty()) {
                    pTxt.textSize = ts(34f); pTxt.color = cHint; pTxt.alpha = (255 * fa).toInt()
                    var t = n; while (EmojiText.measure(t, pTxt, repo.face) > 440f && t.length > 3) t = t.dropLast(1)
                    pTxt.textSkewX = -Math.tan(Math.toRadians(nameSkew.toDouble())).toFloat()
                    val ex = if (flashing) cx else k.x + k.w - 34f // nama pengguna di ujung kanan spasi
                    if (!flashing) pTxt.textAlign = Paint.Align.RIGHT
                    c.save(); c.rotate(nameRot.toFloat(), ex, cy)
                    EmojiText.drawText(c, t, ex, cy + 12f * tf, pTxt, repo.face)
                    c.restore()
                    pTxt.textAlign = Paint.Align.CENTER
                    pTxt.textSkewX = 0f; pTxt.color = cFg
                }
            }
            NUM, ABC, SYM -> { pTxt.textSize = ts(if (k.label.length > 2) 46f else 50f); c.drawText(k.label, cx, cy + 17f * tf, pTxt) }
            else -> {
                pTxt.textSize = ts(58f)
                val t = if (page == 0 && shift != 0) hi(k.label) else if (page == 0) k.label.lowercase() else k.label
                c.drawText(t, cx, cy + 20f * tf, pTxt)
            }
        }
    }

    private fun drawSf(c: Canvas, b: Bitmap, cx: Float, cy: Float, size: Float, color: Int, alpha: Int = 255) {
        val r = size / max(b.width, b.height)
        val hw = b.width * r / 2; val hh = b.height * r / 2
        rf.set(cx - hw, cy - hh, cx + hw, cy + hh)
        pTint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN); pTint.alpha = alpha
        c.drawBitmap(b, null, rf, pTint)
        pTint.colorFilter = null; pTint.alpha = 255
    }

    private fun drawIcon(c: Canvas, k: Key) {
        val cx = k.x + k.w / 2; val cy = k.y + k.h / 2
        val a = if (down.indexOfValue(k) >= 0) 140 else 255
        val col = if (k.code == MIC && micActive) cBlueDown else cFg
        when (k.code) {
            EMOJI -> {
                val h = 38f * iconSz * tf
                rf.set(cx - h, cy - h, cx + h, cy + h)
                pBmp.alpha = a; pBmp.colorFilter = null
                c.drawBitmap(if (light) kbEmojiBlack else kbEmojiWhite, null, rf, pBmp)
                pBmp.alpha = 255
            }
            GLOBE -> drawSf(c, sfGlobe, cx, cy, 68f * iconSz * tf, col, a)
            SCAN -> drawSf(c, sfScan, cx, cy, 66f * iconSz * tf, col, a)
            in Int.MIN_VALUE..PIN0 -> {
                pEmoji.textSize = ts(62f) * iconSz; pEmoji.alpha = a
                c.drawText(repo.shown(k.label), cx, cy + pEmoji.textSize * 0.355f, pEmoji); pEmoji.alpha = 255
            }
            else -> drawSf(c, sfMic, cx, cy, 80f * iconSz * tf, col, a)
        }
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float) {
        drawSf(c, if (shift != 0) sfShiftFill else sfShift, cx, cy - (if (shift == 2) 4f else 0f), 62f, cFg)
        if (shift == 2) c.drawLine(cx - 18f, cy + 38f, cx + 18f, cy + 38f, pStroke)
    }

    private fun drawDelete(c: Canvas, cx: Float, cy: Float) { drawSf(c, sfDelete, cx, cy, 74f, pStroke.color, pStroke.alpha) }

    private fun drawArrow(c: Canvas, cx: Float, cy: Float) { drawSf(c, sfReturn, cx, cy, 62f, Color.WHITE) }

    private fun drawSmiley(c: Canvas, cx: Float, cy: Float) {
        rf.set(cx - 36f, cy - 36f, cx + 36f, cy + 36f)
        pBmp.alpha = 255; pBmp.colorFilter = null
        c.drawBitmap(if (light) kbEmojiBlack else kbEmojiWhite, null, rf, pBmp)
    }

    private fun drawPopup(c: Canvas, k: Key) {
        val bw = k.w * 1.5f; val bh = k.h * 1.25f
        var left = k.x + k.w / 2 - bw / 2
        left = left.coerceIn(6f, dw() - bw - 6f)
        val top = k.y - bh + k.h * 0.25f
        if (cShadow != 0) { pKey.color = cShadow; rf.set(left, top + 3f, left + bw, top + bh + 3f); c.drawRoundRect(rf, 30f, 30f, pKey) }
        pKey.color = cPopup
        rf.set(left, top, left + bw, top + bh)
        c.drawRoundRect(rf, 30f, 30f, pKey)
        rf.set(k.x, top + bh - 40f * tf, k.x + k.w, k.y + k.h)
        c.drawRoundRect(rf, keyR(), keyR(), pKey)
        pTxt.color = cFg; pTxt.textSize = ts(86f)
        val t = if (page == 0 && shift == 0) k.label.lowercase() else hi(k.label)
        c.drawText(t, left + bw / 2, top + bh * 0.55f + 28f * tf, pTxt)
    }

    // ---------- menu tekan-tahan globe (seperti iOS) ----------
    /** Susunan baris menu: 0 pengaturan, 10..14 bahasa aktif, 3 emoji, 4 clipboard, 5 ganti keyboard, 6 ikon satu tangan. */
    private fun menuModel(): List<Int> = listOf(0) + Langs.enabled(context).map { 10 + it } + (if (land) listOf(3, 4, 7, 5) else listOf(3, 4, 7, 5, 6))
    private fun menuCols() = if (land) 2 else 1
    private fun menuRows() = (menuModel().size + menuCols() - 1) / menuCols()
    private fun menuW() = if (land) 480f else MENU_W
    private fun menuRow(): Float = min(116f, (menuBottom() - 16f - 28f) / menuRows())
    private val MENU_L = 16f
    private val MENU_W = 600f
    private fun menuBottom() = iconCy() - 55f * iconSz
    private fun menuTop() = menuBottom() - (menuRows() * menuRow() + 28f)

    // ---------- panel popup kaca buram (menu tekan-lama, nada kulit, aksen huruf) ----------
    private var underBmp: Bitmap? = null
    private var underPending = false
    private var panelUsed = false
    private val panelPath = Path()
    private val panelSrc = Rect()
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Gambar kecil isi keyboard (tanpa popup), diburamkan; jadi latar buram di dalam panel popup. */
    private fun refreshUnder() {
        if (width <= 0 || height <= 0) return
        val k = 5
        val bw = max(8, width / k); val bh = max(8, height / k)
        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.scale(bw.toFloat() / width, bh.toFloat() / height)
        capturing = true
        try { draw(cv) } catch (_: Throwable) {} finally { capturing = false }
        underBmp = boxBlurArgb(b, 2)
    }

    private fun drawGlassPanel(c: Canvas, r: RectF, rad: Float) {
        panelUsed = true
        val ub = underBmp
        if (ub == null) {
            if (!underPending) { underPending = true; post { refreshUnder(); underPending = false; invalidate() } }
            pKey.color = cMenuBg; c.drawRoundRect(r, rad, rad, pKey); return
        }
        val s = scale
        fun px(x: Float): Float {
            var v = x * s
            if (land) v += landOff
            if (oneHand != 0 && !land) v = oneOff() + ONE_F * v
            return v
        }
        val sx = ub.width.toFloat() / width; val sy = ub.height.toFloat() / height
        panelSrc.set((px(r.left) * sx).toInt().coerceIn(0, ub.width - 1), (r.top * s * sy).toInt().coerceIn(0, ub.height - 1),
            (px(r.right) * sx).toInt().coerceIn(1, ub.width), (r.bottom * s * sy).toInt().coerceIn(1, ub.height))
        panelPath.reset(); panelPath.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.save(); c.clipPath(panelPath)
        if (panelSrc.width() >= 1 && panelSrc.height() >= 1) c.drawBitmap(ub, panelSrc, r, panelPaint)
        pKey.color = (cMenuBg and 0x00FFFFFF) or 0xC4000000.toInt()
        c.drawRect(r, pKey)
        c.restore()
    }

    private fun drawMenu(c: Canvas) {
        val model = menuModel()
        val top = menuTop(); val mr = menuRow()
        val total = menuW() * menuCols(); val rows = menuRows()
        if (cShadow != 0) { pKey.color = cShadow; rf.set(MENU_L, top + 4f, MENU_L + total, menuBottom() + 4f); c.drawRoundRect(rf, 56f, 56f, pKey) }
        rf.set(MENU_L, top, MENU_L + total, menuBottom()); drawGlassPanel(c, rf, 56f)
        pTxt.textAlign = Paint.Align.LEFT; pTxt.textSize = if (land) 30f else ts(if (mr < 88f) 36f else 44f)
        for ((i, code) in model.withIndex()) {
            val y0 = top + 14f + (i % rows) * mr
            val x0 = MENU_L + (i / rows) * menuW()
            if (code == 6) {
                pTxt.textAlign = Paint.Align.CENTER
                val cw = MENU_W / 3
                for (j in 0..2) {
                    val mode = when (j) { 0 -> 1; 1 -> 0; else -> 2 }
                    val sel = oneHand == mode
                    val cx = MENU_L + cw * j + cw / 2; val cy = y0 + mr / 2
                    if (sel || (menuHover == i && menuHoverCell == j)) {
                        pKey.color = cMenuSel; rf.set(cx - 62f, cy - min(46f, mr / 2 - 4f), cx + 62f, cy + min(46f, mr / 2 - 4f)); c.drawRoundRect(rf, 40f, 40f, pKey)
                    }
                    drawKbIcon(c, cx, cy, j)
                }
                continue
            }
            val label = when {
                code == 0 -> Lang.tr("Pengaturan Keyboard...")
                code in 10 until 10 + Langs.NAMES.size -> Langs.NAMES[code - 10]
                code == 3 -> "Emoji"
                code == 4 -> "Clipboard"
                code == 7 -> Lang.tr("Pindai teks")
                else -> Lang.tr("Ganti keyboard")
            }
            val sel = code in 10 until 10 + Langs.NAMES.size && code - 10 == langIdx
            if (sel || menuHover == i) {
                pKey.color = cMenuSel; rf.set(x0 + 12f, y0 + 6f, x0 + menuW() - 12f, y0 + mr - 6f)
                c.drawRoundRect(rf, (mr - 12f) / 2, (mr - 12f) / 2, pKey)
            }
            pTxt.color = cFg
            c.drawText(label, x0 + 46f, y0 + mr / 2 + pTxt.textSize * 0.34f, pTxt)
            if (code == 7) drawSf(c, sfScan, x0 + menuW() - 70f, y0 + mr / 2, min(44f, mr * 0.55f), cFg)
        }
        pTxt.textAlign = Paint.Align.CENTER
    }

    private fun drawKbIcon(c: Canvas, cx: Float, cy: Float, i: Int) {
        pStroke.strokeWidth = 4.5f
        rf.set(cx - 36f, cy - 22f, cx + 36f, cy + 22f); c.drawRoundRect(rf, 8f, 8f, pStroke)
        for (r in 0..1) for (q in 0..4) c.drawPoint(cx - 24f + q * 12f, cy - 9f + r * 11f, pStroke)
        c.drawLine(cx - 18f, cy + 12f, cx + 18f, cy + 12f, pStroke)
        if (i != 1) {
            // segitiga kecil menunjukkan arah keyboard bergeser
            val d = if (i == 0) -1f else 1f
            val ax = cx + d * 50f
            path.reset(); path.moveTo(ax + d * 12f, cy); path.lineTo(ax - d * 6f, cy - 11f); path.lineTo(ax - d * 6f, cy + 11f); path.close()
            c.drawPath(path, pFill)
        }
        pStroke.strokeWidth = 5.5f
    }

    private fun menuHit(x: Float, y: Float): Int {
        if (x < MENU_L || x >= MENU_L + menuW() * menuCols()) return -1
        val r = ((y - menuTop() - 14f) / menuRow()).toInt()
        if (y < menuTop() + 14f || r !in 0 until menuRows()) return -1
        val i = ((x - MENU_L) / menuW()).toInt() * menuRows() + r
        return if (i < menuModel().size) i else -1
    }

    private fun menuAct(row: Int, x: Float) {
        val model = menuModel()
        if (row !in model.indices) return
        val code = model[row]
        when {
            code == 0 -> l.onOpenSettings()
            code in 10 until 10 + Langs.NAMES.size -> setLanguage(code - 10)
            code == 3 -> { page = 3; searchMode = false; scrollPx = 0f; if (query.isEmpty() && tab == 0) reloadStickers() }
            code == 4 -> { page = 4; searchMode = false; scrollPx = 0f; scroller.forceFinished(true); reloadClip() }
            code == 7 -> l.onScan()
            code == 5 -> l.onGlobe(false)
            code == 6 -> {
                val i = ((x - MENU_L) / (MENU_W / 3)).toInt().coerceIn(0, 2)
                oneHand = when (i) { 0 -> 1; 1 -> 0; else -> 2 }
                prefs.edit().putInt("onehand", oneHand).apply()
            }
        }
        invalidate()
    }

    private fun setLanguage(i: Int) {
        if (i == langIdx) { langFlash = Langs.NAMES[i]; langFlashAt = SystemClock.uptimeMillis(); invalidate(); return }
        prefs.edit().putInt("lang", i).apply()
        langIdx = i
        if (i == Langs.HI) { shift = 0; l.onShiftChange(0) }
        l.onLanguage(i)
        langFlash = Langs.NAMES[i]; langFlashAt = SystemClock.uptimeMillis()
        probs = emptyMap()
        invalidate()
    }

    private fun closeMenu() { menuOpen = false; menuHover = -1; menuHoverCell = -1; invalidate() }

    private fun handleMenuTouch(e: MotionEvent): Boolean {
        val idx = e.actionIndex
        val x = e.getX(idx) / scale; val y = e.getY(idx) / scale
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_MOVE -> {
                menuHover = menuHit(x, y)
                menuHoverCell = if (menuHover >= 0 && menuModel().getOrNull(menuHover) == 6) ((x - MENU_L) / (MENU_W / 3)).toInt().coerceIn(0, 2) else -1
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val h = menuHover
                if (h >= 0) { menuAct(h, x); closeMenu() }
                else if (menuFresh) { menuFresh = false; menuHover = -1; invalidate() }
                else closeMenu()
            }
            MotionEvent.ACTION_CANCEL -> closeMenu()
        }
        return true
    }

    // ---------- sentuhan ----------
    private val down = SparseArray<Key>()
    private var lastShiftTap = 0L
    private var repeating: Key? = null
    private var cursorMode = false
        set(v) { field = v; invalidate() }
    private var cursorLastX = 0f
    private val repeatRunnable = object : Runnable {
        var n = 0
        override fun run() {
            if (repeating?.code == DEL) {
                dispatchDelete(); n++
                handler.postDelayed(this, if (n > 12) 30L else 55L)
            }
        }
    }
    private val spaceLong = Runnable {
        cursorMode = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    private val globeLong = Runnable {
        down.clear()
        menuOpen = true; menuFresh = true; menuHover = -1; menuHoverCell = -1
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    // grid
    private var gridId = -1
    private var gridX0 = 0f
    private var gridY0 = 0f
    private var gridScroll0 = 0f
    private var gridMoved = false
    private val gridLong = Runnable {
        if (gridId >= 0 && !gridMoved) {
            val idx = cellAt(gridX0, gridY0)
            if (isStickerTab()) {
                if (idx in 1..stickerFiles.size) {
                    val f = stickerFiles[idx - 1]
                    f.delete(); thumbs.remove(f.path); loading.remove(f.path)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    Toast.makeText(context, Lang.tr("Stiker dihapus"), Toast.LENGTH_SHORT).show()
                    gridId = -1; reloadStickers()
                }
            } else if (idx >= 0) startZoom(idx)
        }
    }

    // ---- emoji besar (tekan-tahan) ----
    private fun toScreen(x: Float, y: Float): Pair<Int, Int> {
        val loc = IntArray(2); getLocationOnScreen(loc)
        val sx = if (land) loc[0] + landOff + x else if (oneHand != 0) loc[0] + oneOff() + x * ONE_F else loc[0] + x
        return Pair(sx.toInt(), (loc[1] + y).toInt())
    }

    private fun zoomContent(item: String): Pair<String?, Bitmap?> =
        if (item.startsWith("@")) Pair(null, try { BitmapFactory.decodeFile(File(GenStore.dir(context), item.substring(1)).path) } catch (_: Exception) { null })
        else Pair(repo.shown(item), null)

    private fun startZoom(idx: Int) {
        val items = gridItems()
        if (idx !in items.indices) return
        val item = items[idx]
        zoomItem = item; zoomActive = true; zoomPid = gridId; gridId = -1
        vt?.recycle(); vt = null
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // pilihan warna kulit (untuk emoji yang mendukung)
        toneBase = null; toneVars = emptyList(); toneHover = -1
        val base = repo.baseOf(item)
        val vars = if (base != null) repo.variants(base) else null
        var shiftY = 0
        if (base != null && vars != null) {
            toneBase = base; toneVars = listOf(base) + vars
            val col = idx / gridRows(); val row = idx % gridRows()
            val cx = GX0 + col * cellW() - scrollPx / scale + cellW() / 2
            val cellTop = gridTop() + row * cellH()
            val sw = 6 * 88f + 24f; val sh = 116f
            val left = (cx - sw / 2).coerceIn(12f, dw() - 12f - sw)
            toneAbove = cellTop - sh - 8f >= 4f
            val top = if (toneAbove) cellTop - sh - 8f else cellTop + cellH() + 8f
            toneRect.set(left, top, left + sw, top + sh)
            if (toneAbove) shiftY = ((sh + 16f) * scale).toInt()
        }
        val (sx, sy) = toScreen(gridX0, gridY0)
        val (t, b) = zoomContent(item)
        zoomer.show(this, t, b, repo.face, sx, sy - shiftY)
        invalidate()
    }

    private fun toneShift(): Int = if (toneBase != null && toneAbove) ((toneRect.height() + 16f) * scale).toInt() else 0

    private fun endZoom() {
        zoomActive = false; zoomPid = -1; zoomItem = null; zoomD0 = 0f; pinHover = false
        toneBase = null; toneVars = emptyList(); toneHover = -1
        zoomer.hide()
        invalidate()
    }

    /** Lepas jari di atas salah satu warna kulit: sisipkan dan ingat pilihannya. */
    private fun commitTone(): Boolean {
        val base = toneBase ?: return false
        val h = toneHover
        if (h < 0 || h >= toneVars.size) return false
        repo.saveTone(base, h - 1)
        tap()
        insertEmoji(toneVars[h])
        return true
    }

    private fun drawToneStrip(c: Canvas) {
        if (toneBase == null) return
        if (cShadow != 0) { pKey.color = cShadow; rf.set(toneRect.left, toneRect.top + 4f, toneRect.right, toneRect.bottom + 4f); c.drawRoundRect(rf, 44f, 44f, pKey) }
        drawGlassPanel(c, toneRect, 44f)
        pEmoji.textSize = ts(62f)
        for (i in toneVars.indices) {
            val cx = toneRect.left + 12f + i * 88f + 44f
            if (i == toneHover) { pKey.color = cMenuSel; rf.set(cx - 40f, toneRect.top + 10f, cx + 40f, toneRect.bottom - 10f); c.drawRoundRect(rf, 36f, 36f, pKey) }
            c.drawText(toneVars[i], cx, toneRect.centerY() + 22f, pEmoji)
        }
    }

    private fun altsFor(label: String): List<String> {
        val m = when (langIdx) { Langs.ES -> ALT_ES; Langs.RU -> ALT_RU; Langs.AR -> ALT_AR; Langs.HI -> ALT_HI; else -> ALT_LATIN }
        val v = m[label.lowercase()] ?: return emptyList()
        return v.split(' ').filter { it.isNotEmpty() }
    }

    private fun startAccent() {
        val k = accentKey ?: return
        if (down.get(accentPid) !== k) return
        val up = page == 0 && shift != 0
        val alts = altsFor(k.label).map { if (up && it != "ß") it.uppercase() else it }
        if (alts.isEmpty()) return
        accentList = alts; accentHover = -1
        val w = alts.size * 86f + 24f
        val left = (k.x + k.w / 2 - w / 2).coerceIn(8f, dw() - 8f - w)
        val top = max(4f, k.y - 128f)
        accentRect.set(left, top, left + w, top + 112f)
        down.remove(accentPid)
        accentActive = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun drawAccentStrip(c: Canvas) {
        if (!accentActive) return
        if (cShadow != 0) { pKey.color = cShadow; rf.set(accentRect.left, accentRect.top + 4f, accentRect.right, accentRect.bottom + 4f); c.drawRoundRect(rf, 36f, 36f, pKey) }
        drawGlassPanel(c, accentRect, 36f)
        pTxt.textSize = ts(58f)
        for (i in accentList.indices) {
            val cx = accentRect.left + 12f + i * 86f + 43f
            if (i == accentHover) { pKey.color = cBlue; rf.set(cx - 38f, accentRect.top + 10f, cx + 38f, accentRect.bottom - 10f); c.drawRoundRect(rf, 30f, 30f, pKey) }
            pTxt.color = if (i == accentHover) Color.WHITE else cFg
            c.drawText(accentList[i], cx, accentRect.centerY() + 20f, pTxt)
        }
        pTxt.color = cFg
    }

    private fun handleAccentTouch(e: MotionEvent): Boolean {
        val k = accentKey
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val pi = e.findPointerIndex(accentPid)
                if (pi >= 0) {
                    val x = e.getX(pi) / scale; val y = e.getY(pi) / scale
                    val h = if (x >= accentRect.left && x <= accentRect.right && y < accentRect.bottom + 150f)
                        ((x - accentRect.left - 12f) / 86f).toInt().coerceIn(0, accentList.size - 1) else -1
                    if (h != accentHover) { accentHover = h; invalidate() }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.actionIndex) != accentPid) return true
                val h = accentHover
                if (e.actionMasked != MotionEvent.ACTION_CANCEL && k != null) {
                    val t = if (h in accentList.indices) accentList[h] else (if (page == 0 && shift == 0) k.label.lowercase() else hi(k.label))
                    l.onText(t)
                    if (page == 0 && shift == 1) { shift = 0; l.onShiftChange(0) }
                }
                accentActive = false; accentKey = null; accentHover = -1
                invalidate()
            }
        }
        return true
    }

    private fun pinchDist(e: MotionEvent): Float {
        val dx = e.getX(0) - e.getX(1); val dy = e.getY(0) - e.getY(1)
        return Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    private fun handleZoomTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount >= 2) { zoomD0 = pinchDist(e); zoomZ0 = zoomer.zoom }
            MotionEvent.ACTION_MOVE -> {
                val pi = e.findPointerIndex(zoomPid)
                if (pi < 0) return true
                val (sx, sy0) = toScreen(e.getX(pi), e.getY(pi))
                val sy = sy0 - toneShift()
                val px = e.getX(pi) / scale; val py = e.getY(pi) / scale
                val hov = !isStickerTab() && zoomItem?.startsWith("@") != true && pinZone.contains(px - (if (land && !wide) landOff / scale else 0f), py)
                if (hov != pinHover) { pinHover = hov; invalidate() }
                if (e.pointerCount >= 2 && zoomD0 > 0f) {
                    zoomer.setZoom(zoomZ0 * pinchDist(e) / zoomD0, this, sx, sy)
                } else if (pinHover) {
                    zoomer.update(this, repo.shown(zoomItem ?: ""), null, repo.face, sx, sy)
                } else if (toneBase != null) {
                    val dx = e.getX(pi) / scale; val dy = e.getY(pi) / scale
                    val inside = dx >= toneRect.left && dx <= toneRect.right && dy >= toneRect.top - 70f && dy <= toneRect.bottom + 30f
                    val h = if (inside) ((dx - toneRect.left - 12f) / 88f).toInt().coerceIn(0, toneVars.size - 1) else -1
                    if (h != toneHover) {
                        toneHover = h; invalidate()
                        val shown = if (h >= 0) toneVars[h] else repo.shown(toneBase!!)
                        zoomer.update(this, shown, null, repo.face, sx, sy)
                    } else zoomer.update(this, toneVars.getOrNull(toneHover) ?: repo.shown(toneBase!!), null, repo.face, sx, sy)
                } else {
                    // emoji yang dipilih tetap, walau jari bergeser; popup hanya mengikuti jari
                    zoomItem?.let { cur -> val (t, b) = zoomContent(cur); zoomer.update(this, t, b, repo.face, sx, sy) }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> { if (e.getPointerId(e.actionIndex) == zoomPid) { commitTone(); endZoom() } else zoomD0 = 0f }
            MotionEvent.ACTION_UP -> { if (pinHover) zoomItem?.let { pinItem(it) } else commitTone(); endZoom() }
            MotionEvent.ACTION_CANCEL -> endZoom()
        }
        return true
    }

    private fun cellAt(px: Float, py: Float): Int {
        val s = scale; val x = px / s; val y = py / s
        val col = ((x - GX0 + scrollPx / s) / cellW()).toInt()
        val r = ((y - gridTop()) / cellH()).toInt()
        if (x < GX0 || y < gridTop() || r !in 0 until gridRows() || col < 0) return -1
        return col * gridRows() + r
    }

    private fun dispatchDelete() {
        if (searchMode) { if (query.isNotEmpty()) { query = query.dropLast(1); invalidate() } } else l.onDelete()
    }

    private fun find(px: Float, py: Float): Key? {
        val x = px / scale; val y = py / scale
        var best: Key? = null; var bd = Float.MAX_VALUE
        val useProb = page == 0 && !searchMode && probs.isNotEmpty()
        for (k in keys()) {
            if (k.kind == K_ICON) {
                if (x >= k.x - 20 && x <= k.x + k.w + 20 && y >= k.y - 10 && y <= k.y + k.h + 30) return k
                continue
            }
            val cx = k.x + k.w / 2; val cy = k.y + k.h / 2
            val gx = max(abs(x - cx) - k.w / 2, 0f); val gy = max(abs(y - cy) - k.h / 2, 0f)
            if (gx > 32f || gy > 32f) continue
            val nx = (x - cx) / k.w; val ny = (y - cy) / k.h
            var d = nx * nx + ny * ny
            if (useProb && k.kind == K_LETTER) {
                val p = probs[k.label[0].lowercaseChar()] ?: 0f
                d /= (1f + 3.5f * p)
            }
            if (d < bd) { bd = d; best = k }
        }
        return best
    }

    private fun tap(k: Int = KeySounds.STD, hk: Int = Haptic.LETTER) {
        val now = SystemClock.uptimeMillis()
        if (lastTapAt != 0L) { val g = (now - lastTapAt).coerceAtMost(600L).toFloat(); tapGap = tapGap * 0.7f + g * 0.3f }
        lastTapAt = now
        if (prefs.getBoolean("haptic", true)) {
            if (prefs.getBoolean("haptic_adaptive", true)) Haptic.play(context, hk, prefs.getInt("haptic_level", 1))
            else performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        sounds.play(k)
    }

    /** Jenis getar menurut tombol. */
    private fun hapticFor(k: Key): Int = when (k.code) {
        DEL -> Haptic.DEL
        SPACE -> Haptic.SPACE
        RET -> Haptic.ENTER
        SHIFT -> Haptic.SHIFT
        NUM, ABC, SYM, EMOJI, GLOBE, MIC, SCAN -> Haptic.FUNC
        else -> if (k.kind == K_LETTER && k.label.isNotEmpty() && !k.label[0].isLetterOrDigit() && !k.label[0].isWordLetter()) Haptic.PUNCT else Haptic.LETTER
    }

    // ---------- QuickPath (ketik dengan menggeser jari) ----------
    var predictor: Predictor? = null
    private var swipeCand = false
    private var swiping = false
    private var swipePid = -1
    private val swipePts = ArrayList<FloatArray>()
    private var swipeLen = 0f
    private val swipeKeys = HashSet<String>()
    private val pTrail = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val trailPath = Path()

    private fun swipeOn() = prefs.getBoolean("quickpath", true) && predictor != null

    private fun addSwipePt(x: Float, y: Float) {
        val last = swipePts.last()
        val d = hypot(x - last[0], y - last[1])
        if (d < 3f) return
        swipePts.add(floatArrayOf(x, y)); swipeLen += d
        if (!swiping) {
            val k = find(x * scale, y * scale)
            if (k != null && k.kind == K_LETTER) swipeKeys.add(k.label)
            if (swipeLen > 150f || swipeKeys.size >= 3) startSwipe()
        }
    }

    private fun trackSwipe(e: MotionEvent, pi: Int): Boolean {
        val s = scale
        for (h in 0 until e.historySize) addSwipePt(e.getHistoricalX(pi, h) / s, e.getHistoricalY(pi, h) / s)
        addSwipePt(e.getX(pi) / s, e.getY(pi) / s)
        if (swiping) invalidate()
        return swiping
    }

    private fun startSwipe() {
        swiping = true; swipeCand = false
        handler.removeCallbacks(accentRunnable)
        val k = down.get(swipePid)
        down.remove(swipePid)
        if (k != null) invalidateKey(k)
        invalidate()
    }

    private fun endSwipe() {
        swiping = false; swipeCand = false
        val pts = ArrayList(swipePts); swipePts.clear()
        invalidate()
        val pred = predictor
        if (pred == null || pts.size < 3) return
        val centers = HashMap<Char, FloatArray>()
        var kw = 88f
        for (k in keys()) if (k.kind == K_LETTER && k.label.length == 1) {
            centers[k.label[0].lowercaseChar()] = floatArrayOf(k.x + k.w / 2, k.y + k.h / 2); kw = k.w
        }
        val words = Swipe.decode(pred, centers, kw, pts)
        if (words.isNotEmpty()) l.onSwipe(words, shift)
        if (shift == 1) { shift = 0; l.onShiftChange(0) }
    }

    private fun drawTrail(c: Canvas) {
        if (swipePts.size < 2) return
        trailPath.reset()
        trailPath.moveTo(swipePts[0][0], swipePts[0][1])
        for (i in 1 until swipePts.size) trailPath.lineTo(swipePts[i][0], swipePts[i][1])
        pTrail.strokeWidth = 22f; pTrail.color = (cBlue and 0x00FFFFFF) or 0x55000000
        c.drawPath(trailPath, pTrail)
        pTrail.strokeWidth = 9f; pTrail.color = (cBlue and 0x00FFFFFF) or 0xCC000000.toInt()
        c.drawPath(trailPath, pTrail)
    }

    private fun soundFor(k: Key) = when (k.code) { DEL -> KeySounds.DEL; SPACE -> KeySounds.SPACE; RET -> KeySounds.RET; else -> KeySounds.STD }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollPx = scroller.currX.toFloat().coerceIn(0f, maxScroll())
            postInvalidateOnAnimation()
        }
    }

    private fun selectTab(i: Int) {
        tab = i; query = ""; scrollPx = 0f; scroller.forceFinished(true)
        if (i == 0) reloadStickers()
        invalidate()
    }

    private fun enterSearch() {
        page = 0; searchMode = true; shift = 0; scroller.forceFinished(true); invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        syncGeometry()
        if (oneHand == 0 || land) {
            if (landOff <= 0f) return touch(e)
            val ev0 = MotionEvent.obtain(e)
            ev0.offsetLocation(-landOff, 0f)
            val r0 = touch(ev0)
            ev0.recycle()
            return r0
        }
        val off = oneOff(); val w = width * ONE_F
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            val x = e.getX(e.actionIndex)
            if (x < off || x > off + w) {
                oneHand = 0; prefs.edit().putInt("onehand", 0).apply(); invalidate(); return true
            }
        }
        val ev = MotionEvent.obtain(e)
        ev.offsetLocation(-off, 0f)
        val m = Matrix(); m.setScale(1f / ONE_F, 1f)
        ev.transform(m)
        val r = touch(ev)
        ev.recycle()
        return r
    }

    private fun touch(e: MotionEvent): Boolean {
        val idx = e.actionIndex
        val id = e.getPointerId(idx)
        val s = scale

        if (zoomActive) return handleZoomTouch(e)
        if (accentActive) return handleAccentTouch(e)
        if (menuOpen) return handleMenuTouch(e)
        if (prevItem != null) return handlePreviewTouch(e)
        if (page == 4 && touchClip(e)) return true

        // ---- grid emoji/stiker (satu jari) ----
        if (page == 3) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val x = e.getX(idx); val y = e.getY(idx)
                    val gTop = gridTop() * s; val gBot = (gridTop() + gridRows() * cellH()) * s
                    if (y < gTop && y < sugBottom() * s) {
                        val xd = x / s
                        val btnL = if (searchEnabled || combineMode) (if (wide) 1380f else 810f) else 20f
                        if (xd >= btnL) { tap(); combineMode = !combineMode; combineSel.clear(); invalidate() }
                        else if (searchEnabled && !combineMode) { tap(); enterSearch() }
                        return true
                    }
                    if (y >= gTop && y < gBot && gridId < 0) {
                        gridId = id; gridX0 = x; gridY0 = y; gridScroll0 = scrollPx; gridMoved = false
                        scroller.forceFinished(true)
                        vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                        handler.postDelayed(gridLong, 650)
                        return true
                    }
                    val tx0 = if (wide) 270f else 28f; val tp = if (wide) 120f else 82.5f
                    if (abs(y - tabCy() * s) < 46f * s && x < (if (wide) 1500f else 935f) * s) {
                        val i = ((x / s - tx0) / tp).toInt()
                        if (i in TAB_ICONS.indices && x / s >= tx0) { tap(); selectTab(i) }
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> if (gridId >= 0) {
                    val pi = e.findPointerIndex(gridId)
                    if (pi >= 0) {
                        vt?.addMovement(e)
                        val dx = e.getX(pi) - gridX0
                        if (abs(dx) > 14f * s) { gridMoved = true; handler.removeCallbacks(gridLong) }
                        if (gridMoved) { scrollPx = (gridScroll0 - dx).coerceIn(0f, maxScroll()); invalidate() }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (id == gridId) {
                    handler.removeCallbacks(gridLong)
                    vt?.addMovement(e)
                    if (gridMoved) {
                        vt?.computeCurrentVelocity(1000)
                        val vx = vt?.xVelocity ?: 0f
                        scroller.fling(scrollPx.toInt(), 0, (-vx).toInt(), 0, 0, maxScroll().toInt(), 0, 0)
                        postInvalidateOnAnimation()
                    } else {
                        val i = cellAt(e.getX(idx), e.getY(idx))
                        if (i >= 0) pickCell(i)
                    }
                    vt?.recycle(); vt = null; gridId = -1
                    return true
                }
                MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(gridLong); gridId = -1 }
            }
        }

        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(idx); val y = e.getY(idx)
                if (page < 3 && y < sugBottom() * s) {
                    if (searchMode) {
                        if (y < (20f + 74f * searchScale) * s) { if (x > 960f * s && query.isNotEmpty()) { query = ""; invalidate() } }
                        else {
                            val res = searchRes()
                            val i = ((x / s - 20f) / 104f).toInt()
                            if (i in 0 until min(res.size, 10)) { tap(); insertEmoji(res[i]) }
                        }
                    } else if (combineBtn != null) {
                        tap(); combineBtn?.let { l.onCombine(it.first, it.second) }
                    } else {
                        val csf = clipSugFile
                        if (csf != null) { tap(); l.onClipImage(csf); setClipSuggestion(null); return true }
                        val slot = (if (wide) ((x / s - 234f) / 466f).toInt() else (x / (DW * s / 3f)).toInt()).coerceIn(0, 2)
                        if (sug[slot].isNotEmpty()) { tap(); l.onSuggestion(slot) }
                    }
                    return true
                }
                if (swiping) return true
                val k = find(x, y) ?: return true
                down.put(id, k)
                tap(soundFor(k), hapticFor(k))
                if (k.kind == K_LETTER && page == 0 && !searchMode && e.pointerCount == 1 && swipeOn()) {
                    swipeCand = true; swiping = false; swipePid = id
                    swipePts.clear(); swipePts.add(floatArrayOf(x / s, y / s)); swipeLen = 0f
                    swipeKeys.clear(); swipeKeys.add(k.label)
                } else swipeCand = false
                if (k.kind == K_LETTER && !searchMode && (page == 0 || page == 1) && altsFor(k.label).isNotEmpty()) {
                    accentPid = id; accentKey = k
                    handler.postDelayed(accentRunnable, 380)
                }
                when (k.code) {
                    DEL -> { repeating = k; dispatchDelete(); repeatRunnable.n = 0; handler.postDelayed(repeatRunnable, 380) }
                    SPACE -> { cursorMode = false; cursorLastX = x; if (!searchMode) handler.postDelayed(spaceLong, 420) }
                    GLOBE -> handler.postDelayed(globeLong, 450)
                    EMOJI -> if (k.kind == K_ICON) handler.postDelayed(globeLong, 450)
                    else -> if (k.code <= PIN0) { pinKeyTarget = k; handler.postDelayed(pinLong, 600) }
                }
                invalidateKey(k)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val pid = e.getPointerId(i)
                    if (pid == swipePid && (swipeCand || swiping)) { if (trackSwipe(e, i)) continue }
                    val old = down.get(pid) ?: continue
                    val x = e.getX(i); val y = e.getY(i)
                    if (cursorMode && old.code == SPACE) {
                        val step = 28f * s
                        while (x - cursorLastX > step) { l.onCursorMove(1); cursorLastX += step }
                        while (cursorLastX - x > step) { l.onCursorMove(-1); cursorLastX -= step }
                        continue
                    }
                    if (page >= 3 || old.code == DEL || old.code == SPACE || old.code == GLOBE || old.kind == K_ICON) continue
                    val nk = find(x, y)
                    if (nk != null && nk !== old) { handler.removeCallbacks(accentRunnable); down.put(pid, nk); invalidateKey(old); invalidateKey(nk) }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (swiping && id == swipePid) { endSwipe(); return true }
                if (id == swipePid) swipeCand = false
                val k = down.get(id)
                if (k != null) {
                    down.remove(id)
                    handler.removeCallbacks(repeatRunnable); handler.removeCallbacks(spaceLong); handler.removeCallbacks(globeLong); handler.removeCallbacks(pinLong); handler.removeCallbacks(accentRunnable)
                    repeating = null
                    if (!cursorMode || k.code != SPACE) commit(k)
                    cursorMode = false
                    invalidateKey(k)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(repeatRunnable); handler.removeCallbacks(spaceLong); handler.removeCallbacks(globeLong); handler.removeCallbacks(pinLong); handler.removeCallbacks(accentRunnable)
                repeating = null; down.clear(); cursorMode = false
                swipeCand = false; swiping = false; swipePts.clear()
                invalidate()
            }
        }
        return true
    }

    // =====================================================================
    // Clipboard (teks biasa, gambar, teks panjang) + pratinjau tekan-tahan
    // =====================================================================
    private val srcR = Rect()
    private val clipPath = Path()

    fun reloadClip() {
        clipItems = ClipStore.list(context, clipTab)
        layouts.clear()
        invalidate()
    }

    private fun clipTop() = if (wide) 84f * hf else ky(128f)
    private fun clipBottom() = if (wide) 302f * hf else ky(780f)
    private fun clipSw() = if (wide) 230f else 1040f / 3
    private fun clipRows() = if (wide) (if (clipTab == 2) 1 else 2) else (if (clipTab == 2) 2 else 3)
    private fun clipCardH(): Float { val r = clipRows(); return (clipBottom() - clipTop() - (r - 1) * 12f) / r }
    private fun clipCardW(): Float = when (clipTab) { 0 -> if (wide) 420f else 340f; 1 -> clipCardH(); else -> if (wide) 760f else 520f }

    private fun clipThumb(it: ClipStore.Item): Bitmap? {
        val f = ClipStore.imageFile(context, it); val key = f.path
        clipThumbs[key]?.let { b -> return b }
        if (clipLoading.add(key)) {
            exec.execute {
                try {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(key, o)
                    var ss = 1
                    while (o.outWidth / ss > 700 || o.outHeight / ss > 700) ss *= 2
                    BitmapFactory.decodeFile(key, BitmapFactory.Options().apply { inSampleSize = ss })?.let { b -> clipThumbs[key] = b }
                } catch (_: Exception) {}
                postInvalidate()
            }
        }
        return null
    }

    private fun textLayout(it: ClipStore.Item, w: Float, h: Float): StaticLayout {
        layouts[it.id]?.let { l0 -> return l0 }
        val size = if (it.type == ClipStore.T_TEXT) 38f else 31f
        val p2 = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = cFg }
        val maxLines = ((h - 40f) / (size * 1.28f)).toInt().coerceAtLeast(1)
        val lay = StaticLayout.Builder.obtain(it.value, 0, it.value.length, p2, (w - 44f).toInt())
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.05f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        layouts[it.id] = lay
        return lay
    }

    private fun drawPinBadge(c: Canvas, cx: Float, cy: Float) {
        pKey.color = cBlue; c.drawCircle(cx, cy, 17f, pKey)
        pFill.color = Color.WHITE; pStroke.color = Color.WHITE; pStroke.strokeWidth = 3.4f
        c.drawCircle(cx, cy - 4f, 5f, pFill)
        c.drawLine(cx, cy, cx, cy + 9f, pStroke)
        pFill.color = cFg; pStroke.color = cFg; pStroke.strokeWidth = 5.5f
    }

    private fun drawClipCard(c: Canvas, it: ClipStore.Item, x: Float, y: Float, w: Float, h: Float) {
        if (cShadow != 0) { pKey.color = cShadow; rf.set(x, y + 3f, x + w, y + h + 3f); c.drawRoundRect(rf, 30f, 30f, pKey) }
        pKey.color = cKey; rf.set(x, y, x + w, y + h); c.drawRoundRect(rf, 30f, 30f, pKey)
        if (it.type == ClipStore.T_IMAGE) {
            val b = clipThumb(it)
            if (b != null) {
                val bw = b.width.toFloat(); val bh = b.height.toFloat()
                val k = max(w / bw, h / bh)
                val sw = (w / k).toInt(); val sh = (h / k).toInt()
                val sx = ((bw - sw) / 2).toInt(); val sy = ((bh - sh) / 2).toInt()
                srcR.set(sx, sy, sx + sw, sy + sh)
                clipPath.reset(); clipPath.addRoundRect(x, y, x + w, y + h, 30f, 30f, Path.Direction.CW)
                c.save(); c.clipPath(clipPath)
                rf.set(x, y, x + w, y + h); c.drawBitmap(b, srcR, rf, pBmp)
                c.restore()
            }
        } else {
            val lay = textLayout(it, w, h)
            c.save(); c.translate(x + 22f, y + 20f); lay.draw(c); c.restore()
        }
        if (it.pinned) drawPinBadge(c, x + w - 28f, y + 28f)
    }

    private fun drawClipPage(c: Canvas, s: Float) {
        val top = if (wide) 10f * hf else ky(30f); val h = (if (wide) 60f else 70f) * hf; val sw = clipSw()
        pKey.color = cPill; rf.set(20f, top, 20f + 3 * sw, top + h); c.drawRoundRect(rf, h / 2, h / 2, pKey)
        pKey.color = if (light) 0xFFFFFFFF.toInt() else cMenuSel
        rf.set(20f + clipTab * sw + 5f, top + 5f, 20f + (clipTab + 1) * sw - 5f, top + h - 5f)
        c.drawRoundRect(rf, (h - 10f) / 2, (h - 10f) / 2, pKey)
        val labels = arrayOf(Lang.tr("Teks"), Lang.tr("Gambar"), Lang.tr("Prompt"))
        pTxt.textSize = ts(38f)
        for (i in 0..2) { pTxt.color = if (i == clipTab) cFg else cHint; c.drawText(labels[i], 20f + i * sw + sw / 2, top + h / 2 + 13f * tf, pTxt) }
        pTxt.color = cFg

        val rows = clipRows(); val cw = clipCardW(); val ch = clipCardH(); val tp0 = clipTop()
        c.save(); c.clipRect(0f, tp0 - 4f, dw(), clipBottom() + 6f)
        val off = scrollPx / s
        if (clipItems.isEmpty()) {
            pTxt.color = cHint; pTxt.textSize = ts(38f)
            val msg = when (clipTab) { 0 -> Lang.tr("Belum ada teks yang disalin"); 1 -> Lang.tr("Belum ada gambar yang disalin"); else -> Lang.tr("Belum ada teks panjang yang disalin") }
            c.drawText(msg, dw() / 2, tp0 + (clipBottom() - tp0) / 2, pTxt); pTxt.color = cFg
        }
        val first = max(0, ((off - 20f) / (cw + 14f)).toInt()); val last = ((off + dw()) / (cw + 14f)).toInt() + 1
        for (col in first..last) for (r in 0 until rows) {
            val idx = col * rows + r
            if (idx >= clipItems.size) continue
            drawClipCard(c, clipItems[idx], 20f + col * (cw + 14f) - off, tp0 + r * (ch + 12f), cw, ch)
        }
        c.restore()
    }

    private fun clipCellAt(px: Float, py: Float): Int {
        val s = scale; val x = px / s; val y = py / s
        val cw = clipCardW(); val ch = clipCardH()
        val fx = x - 20f + scrollPx / s; val fy = y - clipTop()
        if (fx < 0f || fy < 0f) return -1
        val col = (fx / (cw + 14f)).toInt(); val row = (fy / (ch + 12f)).toInt()
        if (fx - col * (cw + 14f) > cw || fy - row * (ch + 12f) > ch || row >= clipRows()) return -1
        val idx = col * clipRows() + row
        return if (idx < clipItems.size) idx else -1
    }

    private var clipId = -1
    private var clipX0 = 0f
    private var clipY0 = 0f
    private var clipScroll0 = 0f
    private var clipMoved = false
    private val clipLong = Runnable {
        if (clipId >= 0 && !clipMoved) {
            val i = clipCellAt(clipX0, clipY0)
            if (i >= 0) { clipId = -1; openPreview(clipItems[i]) }
        }
    }

    private fun touchClip(e: MotionEvent): Boolean {
        val idx = e.actionIndex; val id = e.getPointerId(idx); val s = scale
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(idx); val y = e.getY(idx)
                if (y < (clipTop() - 6f) * s) {
                    val i = ((x / s - 20f) / clipSw()).toInt().coerceIn(0, 2)
                    tap(); clipTab = i; scrollPx = 0f; scroller.forceFinished(true); reloadClip(); return true
                }
                if (y >= clipTop() * s && y <= clipBottom() * s && clipId < 0) {
                    clipId = id; clipX0 = x; clipY0 = y; clipScroll0 = scrollPx; clipMoved = false
                    scroller.forceFinished(true)
                    vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
                    handler.postDelayed(clipLong, 480)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (clipId >= 0) {
                val pi = e.findPointerIndex(clipId)
                if (pi >= 0) {
                    vt?.addMovement(e)
                    val dx = e.getX(pi) - clipX0
                    if (abs(dx) > 14f * s) { clipMoved = true; handler.removeCallbacks(clipLong) }
                    if (clipMoved) { scrollPx = (clipScroll0 - dx).coerceIn(0f, maxScroll()); invalidate() }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (id == clipId) {
                handler.removeCallbacks(clipLong)
                vt?.addMovement(e)
                if (clipMoved) {
                    vt?.computeCurrentVelocity(1000)
                    scroller.fling(scrollPx.toInt(), 0, (-(vt?.xVelocity ?: 0f)).toInt(), 0, 0, maxScroll().toInt(), 0, 0)
                    postInvalidateOnAnimation()
                } else {
                    val i = clipCellAt(e.getX(idx), e.getY(idx))
                    if (i >= 0) {
                        tap()
                        val it = clipItems[i]
                        if (it.type == ClipStore.T_IMAGE) l.onClipImage(ClipStore.imageFile(context, it)) else l.onClipText(it.value)
                    }
                }
                vt?.recycle(); vt = null; clipId = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(clipLong); clipId = -1 }
        }
        return false
    }

    // ---- pratinjau (popup sedang + latar blur) ----
    private fun captureBlur(): Bitmap? = try {
        val k = 8
        val bmp = Bitmap.createBitmap(max(1, width / k), max(1, height / k), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp); cv.scale(1f / k, 1f / k)
        capturing = true; draw(cv); capturing = false
        bmp
    } catch (_: Throwable) { capturing = false; null }

    private fun openPreview(it: ClipStore.Item) {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        blurBmp = captureBlur()
        pvLayout = null; pvBitmap = null
        val hd = height / scale
        val cardW: Float; val cardH: Float
        if (it.type == ClipStore.T_IMAGE) {
            val f = ClipStore.imageFile(context, it)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var ss = 1; while (o.outWidth / ss > 1000 || o.outHeight / ss > 1000) ss *= 2
            pvBitmap = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = ss })
            val b = pvBitmap
            val bw = (b?.width ?: 400).toFloat(); val bh = (b?.height ?: 300).toFloat()
            val k = min(600f / bw, 400f / bh)
            cardW = bw * k + 28f; cardH = bh * k + 28f
        } else {
            val size = if (it.type == ClipStore.T_TEXT) 44f else 36f
            val p2 = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = cFg }
            val maxLines = if (it.type == ClipStore.T_TEXT) 6 else 9
            val lay = StaticLayout.Builder.obtain(it.value, 0, it.value.length, p2, 680)
                .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.08f).build()
            pvLayout = lay
            cardW = 740f; cardH = min(lay.height + 64f, 520f)
        }
        val block = cardH + 24f + 208f
        val top = max(24f, (hd - block) / 2 - 10f)
        pvCard.set(dw() / 2 - cardW / 2, top, dw() / 2 + cardW / 2, top + cardH)
        pvPin.set(dw() / 2 - 230f, pvCard.bottom + 24f, dw() / 2 + 230f, pvCard.bottom + 24f + 104f)
        pvDel.set(dw() / 2 - 230f, pvPin.bottom, dw() / 2 + 230f, pvPin.bottom + 104f)
        prevItem = it; prevT0 = SystemClock.uptimeMillis()
        invalidate()
    }

    private fun closePreview() {
        prevItem = null; blurBmp = null; pvLayout = null; pvBitmap = null
        reloadClip()
    }

    private fun drawPreview(c: Canvas) {
        val it = prevItem ?: return
        val hd = height / scale
        val t0 = ((SystemClock.uptimeMillis() - prevT0) / 190f).coerceIn(0f, 1f)
        val e = t0 * t0 * (3f - 2f * t0)
        blurBmp?.let { b -> rf.set(0f, 0f, dw(), hd); pBmp.alpha = (255 * e).toInt(); c.drawBitmap(b, null, rf, pBmp); pBmp.alpha = 255 }
        pKey.color = if (light) Color.argb((110 * e).toInt(), 255, 255, 255) else Color.argb((150 * e).toInt(), 0, 0, 0)
        c.drawRect(0f, 0f, dw(), hd, pKey)

        val midY = (pvCard.top + pvDel.bottom) / 2
        c.saveLayerAlpha(0f, 0f, dw(), hd, (255 * e).toInt())
        val sc = 0.92f + 0.08f * e
        c.scale(sc, sc, dw() / 2, midY)
        // kartu isi
        if (cShadow != 0) { pKey.color = 0x40000000; rf.set(pvCard.left, pvCard.top + 6f, pvCard.right, pvCard.bottom + 6f); c.drawRoundRect(rf, 44f, 44f, pKey) }
        pKey.color = cMenuBg; c.drawRoundRect(pvCard, 44f, 44f, pKey)
        if (it.type == ClipStore.T_IMAGE) {
            pvBitmap?.let { b ->
                rf.set(pvCard.left + 14f, pvCard.top + 14f, pvCard.right - 14f, pvCard.bottom - 14f)
                clipPath.reset(); clipPath.addRoundRect(rf, 32f, 32f, Path.Direction.CW)
                c.save(); c.clipPath(clipPath); c.drawBitmap(b, null, rf, pBmp); c.restore()
            }
        } else {
            pvLayout?.let { lay -> c.save(); c.translate(pvCard.left + 30f, pvCard.top + 32f); lay.draw(c); c.restore() }
        }
        // menu aksi
        rf.set(pvPin.left, pvPin.top, pvPin.right, pvDel.bottom)
        pKey.color = cMenuBg; c.drawRoundRect(rf, 44f, 44f, pKey)
        pKey.color = cDiv; c.drawRect(pvPin.left + 30f, pvPin.bottom - 1f, pvPin.right - 30f, pvPin.bottom + 1f, pKey)
        pTxt.textAlign = Paint.Align.LEFT; pTxt.textSize = ts(42f)
        pTxt.color = cFg
        c.drawText(if (it.pinned) Lang.tr("Lepas sematan") else Lang.tr("Sematkan"), pvPin.left + 44f, pvPin.centerY() + 15f, pTxt)
        val red = if (light) 0xFFFF3B30.toInt() else 0xFFFF453A.toInt()
        pTxt.color = red
        c.drawText(Lang.tr("Hapus"), pvDel.left + 44f, pvDel.centerY() + 15f, pTxt)
        pTxt.textAlign = Paint.Align.CENTER; pTxt.color = cFg
        // ikon pin & tempat sampah
        val px = pvPin.right - 62f; val py = pvPin.centerY()
        pStroke.strokeWidth = 4f; pFill.color = cFg
        c.drawCircle(px, py - 7f, 8f, pFill); c.drawLine(px, py - 1f, px, py + 14f, pStroke)
        val tx = pvDel.right - 62f; val ty = pvDel.centerY()
        pStroke.color = red
        c.drawLine(tx - 13f, ty - 8f, tx + 13f, ty - 8f, pStroke); c.drawLine(tx - 5f, ty - 13f, tx + 5f, ty - 13f, pStroke)
        rf.set(tx - 10f, ty - 5f, tx + 10f, ty + 15f); c.drawRoundRect(rf, 4f, 4f, pStroke)
        pStroke.color = cFg; pStroke.strokeWidth = 5.5f
        c.restore()
        if (t0 < 1f) postInvalidateOnAnimation()
    }

    private fun handlePreviewTouch(e: MotionEvent): Boolean {
        val it = prevItem ?: return true
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            val idx = e.actionIndex
            val x = e.getX(idx) / scale; val y = e.getY(idx) / scale
            when {
                pvPin.contains(x, y) -> { ClipStore.togglePin(context, it.id); tap(); closePreview() }
                pvDel.contains(x, y) -> { ClipStore.delete(context, it.id); tap(); closePreview() }
                pvCard.contains(x, y) -> {}
                else -> closePreview()
            }
        }
        return true
    }

    private fun pickCell(i: Int) {
        if (isStickerTab()) {
            if (i == 0) l.onCreateSticker()
            else if (i - 1 < stickerFiles.size) { tap(); l.onSticker(stickerFiles[i - 1]) }
            return
        }
        val items = gridItems()
        if (i >= items.size) return
        val it0 = items[i]
        if (combineMode) {
            if (!it0.startsWith("@")) {
                tap(); combineSel.add(repo.shown(it0))
                if (combineSel.size >= 2) { val a = combineSel[0]; val b = combineSel[1]; combineMode = false; combineSel.clear(); l.onCombine(a, b) }
                invalidate()
            }
            return
        }
        tap()
        if (it0.startsWith("@")) l.onClipImage(File(GenStore.dir(context), it0.substring(1))) else insertEmoji(repo.shown(it0))
    }

    private fun insertEmoji(e: String) {
        repo.addRecent(e)
        l.onText(e)
    }

    private fun invalidateKey(k: Key) {
        val s = scale
        invalidate(((k.x - 140f) * s + landOff).toInt().coerceAtLeast(0), ((k.y - 220f) * s).toInt().coerceAtLeast(0),
            ((k.x + k.w + 140f) * s + landOff).toInt(), ((k.y + k.h + 20f) * s).toInt())
    }

    private fun commit(k: Key) {
        when (k.code) {
            DEL -> {}
            SHIFT -> {
                val now = System.currentTimeMillis()
                shift = if (shift == 2) 0 else if (shift == 1) (if (now - lastShiftTap < 350) 2 else 0) else (if (now - lastShiftTap < 350) 2 else 1)
                lastShiftTap = now
                l.onShiftChange(shift)
            }
            NUM -> { page = 1; invalidate() }
            ABC -> { page = 0; searchMode = false; invalidate() }
            SYM -> { page = if (page == 1) 2 else 1; invalidate() }
            EMOJI -> {
                if (page == 3) { page = 0 } else {
                    page = 3; searchMode = false; scrollPx = 0f
                    if (query.isEmpty() && tab == 0) reloadStickers()
                }
                invalidate()
            }
            SPACE -> if (searchMode) { query += " "; invalidate() } else l.onSpace()
            RET -> if (searchMode) { searchMode = false; page = 3; scrollPx = 0f; invalidate() } else l.onReturn()
            GLOBE -> setLanguage(Langs.next(context, langIdx))
            MIC -> l.onMic()
            SCAN -> l.onScan()
            in Int.MIN_VALUE..PIN0 -> insertEmoji(k.label)
            else -> {
                val t = if (page == 0 && shift == 0) k.label.lowercase() else hi(k.label)
                if (searchMode) { query += t.lowercase(); invalidate() } else l.onText(t)
                if (page == 0 && shift == 1) { shift = 0; l.onShiftChange(0) }
            }
        }
    }
}
