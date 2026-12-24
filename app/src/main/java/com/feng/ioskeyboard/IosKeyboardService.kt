package com.feng.ioskeyboard

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.PixelFormat
import android.view.WindowManager
import android.view.WindowInsets
import android.view.ViewGroup
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import java.io.File

class IosKeyboardService : InputMethodService(), KeyboardView.Listener {

    private lateinit var kv: KeyboardView
    @Volatile private var pred = Predictor(emptyList())
    private val word = StringBuilder()
    private var prevWord: String? = null
    private var suggestOn = true
    private var lastSpaceAt = 0L
    private var pendingMic: String? = null
    private var combinePair: Pair<String, String>? = null
    private var started = false          // saran kata baru muncul setelah pengguna mulai mengetik
    private var autoCorrect = true
    private var sr: SpeechRecognizer? = null
    private var listening = false
    private var cm: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }

    private val learnFile get() = File(filesDir, "learn.txt")

    private var blurListener: java.util.function.Consumer<Boolean>? = null

    override fun onCreate() {
        setTheme(R.style.ImeTheme)
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 31) try {
            val l = java.util.function.Consumer<Boolean> { applyMaterial() }
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addCrossWindowBlurEnabledListener(l)
            blurListener = l
        } catch (_: Exception) {}
        loadPredictor()
        cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        try { cm?.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
    }

    // riwayat clipboard (hanya disimpan lokal; klip bertanda sensitif diabaikan)
    private fun captureClip() {
        try {
            if (!getSharedPreferences("kb", Context.MODE_PRIVATE).getBoolean("clip_on", true)) return
            val clip = cm?.primaryClip ?: return
            val d = clip.description
            if (Build.VERSION.SDK_INT >= 33 && d.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true) return
            if (ClipStore.capture(this, clip)) {
                if (::kv.isInitialized) kv.reloadClip()
                if (d.hasMimeType("image/*")) {
                    val it = ClipStore.list(this, ClipStore.T_IMAGE).maxByOrNull { x -> x.ts }
                    if (it != null) { pendingClipImg = ClipStore.imageFile(this, it); pendingClipAt = SystemClock.uptimeMillis(); if (::kv.isInitialized) refresh() }
                }
            }
        } catch (_: Exception) {}
    }

    private var pendingClipImg: File? = null
    private var pendingClipAt = 0L

    /** Gambar yang baru disalin (maks 2 menit) dan didukung kolom ketik, untuk saran tempel. */
    private fun activeClipImg(): File? {
        val f = pendingClipImg ?: return null
        if (SystemClock.uptimeMillis() - pendingClipAt > 120_000L || !f.exists()) { pendingClipImg = null; return null }
        val ei = currentInputEditorInfo ?: return null
        val ok = try { EditorInfoCompat.getContentMimeTypes(ei).any { ClipDescription.compareMimeTypes("image/png", it) } } catch (_: Exception) { false }
        return if (ok) f else null
    }

    private fun isEmojiStr(s: String): Boolean {
        if (s.isEmpty()) return false
        val cp = s.codePointAt(0)
        return cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B50..0x2B55 || cp in 0x231A..0x23FF ||
            cp in 0x25AA..0x25FE || cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 ||
            cp == 0x2139 || cp == 0x2934 || cp == 0x2935 || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
    }

    /** Dua emoji terakhir sebelum kursor (bila keduanya emoji). */
    private fun detectCombine(): Pair<String, String>? {
        val ic = currentInputConnection ?: return null
        val t = ic.getTextBeforeCursor(24, 0)?.toString() ?: return null
        if (t.isEmpty()) return null
        return try {
            val bi = android.icu.text.BreakIterator.getCharacterInstance()
            bi.setText(t)
            val parts = ArrayList<String>()
            var e = t.length
            repeat(2) {
                val st = bi.preceding(e)
                if (st == android.icu.text.BreakIterator.DONE) return null
                parts.add(t.substring(st, e)); e = st
            }
            if (isEmojiStr(parts[0]) && isEmojiStr(parts[1])) Pair(parts[1], parts[0]) else null
        } catch (_: Exception) { null }
    }

    override fun onScan() {
        try { requestHideSelf(0) } catch (_: Exception) {}
        val h = if (::kv.isInitialized) kv.height else 0 // panel pindai setinggi keyboard
        startActivity(Intent(this, ScanActivity::class.java).putExtra("h", h)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (attribute == null) return
        // hasil pindai teks dari ScanActivity dimasukkan begitu kolom ketik aktif lagi
        ScanBridge.take()?.let { t ->
            currentInputConnection?.commitText(t, 1)
            word.setLength(0)
        }
    }

    override fun onCombine(a: String, b: String) {
        startActivity(Intent(this, CombineActivity::class.java).putExtra("a", a).putExtra("b", b).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onClipText(s: String) {
        combinePair = null; swipeAlts = null; snipTok.setLength(0)
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        started = true
        ic.commitText(s, 1)
        finishWord(); resync(); refresh()
    }

    override fun onClipImage(f: File) {
        val ei = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val ok = EditorInfoCompat.getContentMimeTypes(ei).any { ClipDescription.compareMimeTypes("image/png", it) }
        if (!ok) { Toast.makeText(this, Lang.tr("Aplikasi ini tidak mendukung gambar dari keyboard"), Toast.LENGTH_SHORT).show(); return }
        pendingClipImg = null
        val uri: Uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
        var flags = 0
        if (Build.VERSION.SDK_INT >= 25) flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
        else grantUriPermission(ei.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val info = InputContentInfoCompat(uri, ClipDescription("gambar", arrayOf("image/png")), null)
        InputConnectionCompat.commitContent(ic, ei, info, flags, null)
    }

    private var predSig = ""
    private var multi = true

    private fun loadPredictor() {
        val lang = Langs.cur(this)
        multi = getSharedPreferences("kb", Context.MODE_PRIVATE).getBoolean("multilang", true)
        val mask = Langs.mask(this)
        val sig = "$lang|$multi|$mask"
        if (sig == predSig) return
        predSig = sig
        val en = Langs.enabled(this)
        val isMulti = multi
        Thread {
            val files = Langs.FILES
            val lists = files.map { readWords(it) }
            val flat: List<String>
            if (isMulti) {
                // multibahasa: kata umum tiap bahasa aktif disusun selang-seling, jadi semua bahasa setara
                val ord = listOf(lang) + en.filter { it != lang }
                val rest = Langs.NAMES.indices.filter { it !in ord }
                val maxN = ord.maxOf { lists[it].size }
                val m = ArrayList<String>()
                for (i in 0 until maxN) for (li in ord) lists[li].getOrNull(i)?.let { m.add(it) }
                for (li in rest) m.addAll(lists[li])
                flat = m
            } else {
                // bahasa terpilih diutamakan; bahasa lain tetap dikenali (tidak dianggap salah ketik)
                val order = listOf(lang) + Langs.NAMES.indices.filter { it != lang }
                flat = order.flatMap { lists[it] }
            }
            val p = Predictor(flat)
            p.setLangs(lists)
            p.startWords = Langs.START[lang]
            p.load(learnFile)
            pred = p
            if (::kv.isInitialized) kv.predictor = p
        }.start()
    }

    /** Koreksi otomatis: multibahasa untuk semua bahasa berhuruf Latin; mode biasa hanya Indonesia & English. */
    private fun autoOn(): Boolean = autoCorrect &&
        (if (multi) Langs.cur(this).let { it != Langs.AR && it != Langs.RU && it != Langs.HI } else Langs.cur(this) <= Langs.EN)

    private fun readWords(f: String): List<String> = try {
        assets.open(f).bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }
    } catch (_: Exception) { emptyList() }

    override fun onFinishInput() {
        super.onFinishInput()
        pred.save(learnFile)
    }

    override fun onOpenSettings() {
        startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onLanguage(i: Int) {
        pred.save(learnFile)
        loadPredictor()
        word.setLength(0)
        refresh()
    }

    override fun onDestroy() {
        try { cm?.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 31) try {
            blurListener?.let { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeCrossWindowBlurEnabledListener(it) }
        } catch (_: Exception) {}
        pred.save(learnFile)
        try { sr?.destroy() } catch (_: Exception) {}
        if (::kv.isInitialized) kv.release()
        super.onDestroy()
    }

    private var blocked = false

    override fun onCreateInputView(): View {
        if (Guard.tampered(this)) {
            blocked = true
            return Guard.blockedView(this, false) { requestHideSelf(0) }
        }
        kv = KeyboardView(this, this)
        kv.onInsetsChanged = { applyNavBar() }
        kv.predictor = pred
        window?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.window?.setFormat(PixelFormat.TRANSLUCENT)
        applyPrefs()
        return kv
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onWindowShown() {
        super.onWindowShown()
        BlurCaptureService.kbShown = true
        if (::kv.isInitialized) kv.visibility = View.VISIBLE
        applyMaterial(); applyImeBar(); applyNavBar(true)
    }

    /** Saat jendela keyboard disembunyikan (mis. membuka Recents) isinya langsung disembunyikan agar tidak tergambar di posisi yang salah. */
    override fun onWindowHidden() {
        super.onWindowHidden()
        BlurCaptureService.kbShown = false
        BlurCaptureService.hiddenAt = android.os.SystemClock.uptimeMillis()
        if (::kv.isInitialized) kv.visibility = View.INVISIBLE
    }

    private var navHider: android.view.ViewTreeObserver.OnPreDrawListener? = null

    /** Cari bar navigasi IME milik framework (ada di proses keyboard ini) dan sembunyikan. */
    private fun hideNavFrames() {
        val root = window?.window?.decorView as? ViewGroup ?: return
        fun walk(v: View) {
            if (v.javaClass.name.startsWith("android.inputmethodservice.navigationbar")) {
                if (v.visibility != View.GONE) v.visibility = View.GONE
                return
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
    }

    /**
     * Menyembunyikan bar bawah keyboard (panah turun + tombol ganti keyboard) tanpa root.
     * Android 15+: lewat API resmi (hide captionBar). Semua versi: ikon bar milik framework
     * di jendela keyboard ini disembunyikan (cara tidak resmi, bisa gagal di sebagian HP).
     * Ganti keyboard tetap bisa lewat menu globe.
     */
    private fun applyImeBar() {
        if (!::kv.isInitialized) return
        val hide = getSharedPreferences("kb", Context.MODE_PRIVATE).getBoolean("hide_ime_bar", true)
        kv.barHidden = hide && Build.VERSION.SDK_INT >= 35
        if (Build.VERSION.SDK_INT >= 35) try {
            val c = window?.window?.insetsController
            if (c != null) { if (hide) c.hide(WindowInsets.Type.captionBar()) else c.show(WindowInsets.Type.captionBar()) }
        } catch (_: Exception) {}
        try {
            val decor = window?.window?.decorView ?: return
            val vto = decor.viewTreeObserver
            if (hide) {
                hideNavFrames()
                if (navHider == null && vto.isAlive) {
                    val l = android.view.ViewTreeObserver.OnPreDrawListener { hideNavFrames(); true }
                    navHider = l; vto.addOnPreDrawListener(l)
                }
            } else {
                navHider?.let { if (vto.isAlive) vto.removeOnPreDrawListener(it) }
                navHider = null
            }
        } catch (_: Exception) {}
    }

    /** Blur asli di belakang keyboard (Android 12+, bila HP mengizinkan); selain itu hanya material tembus pandang. */
    private fun applyMaterial() {
        if (!::kv.isInitialized) return
        val w = window?.window ?: return
        // landscape: izinkan jendela keyboard melebar sampai area kamera/cutout
        if (Build.VERSION.SDK_INT >= 28) try {
            val lp = w.attributes
            val m = if (Build.VERSION.SDK_INT >= 30) 3 else 1
            if (lp.layoutInDisplayCutoutMode != m) { lp.layoutInDisplayCutoutMode = m; w.attributes = lp }
        } catch (_: Exception) {}
        var blur = false
        var drawn = false
        try {
            val glass = kv.glassOn()
            blur = glass && kv.blurWanted() && kv.blurRadiusPx() > 0 && Build.VERSION.SDK_INT >= 31 &&
                (getSystemService(Context.WINDOW_SERVICE) as WindowManager).isCrossWindowBlurEnabled
            val r = kv.cornerPx()
            // Latar kaca digambar oleh JENDELA (bukan view) supaya area bar navigasi di bawah keyboard
            // mendapat warna dan keburaman yang persis sama dengan badan keyboard.
            val md = if (glass) kv.materialDrawable(blur) else null
            val bg: android.graphics.drawable.Drawable = md ?: ColorDrawable(Color.TRANSPARENT)
            drawn = md != null
            // dilebarkan ke bawah supaya sudut bawah tidak membulat (hanya sudut atas)
            w.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(bg, 0, 0, 0, -(r * 3).toInt()))
            if (Build.VERSION.SDK_INT >= 31) w.setBackgroundBlurRadius(if (blur) kv.blurRadiusPx() else 0)
        } catch (_: Exception) { blur = false; drawn = false }
        kv.windowBg = drawn
        kv.blurActive = blur
    }

    @Suppress("DEPRECATION")
    private fun applyPrefs() {
        val pf = getSharedPreferences("kb", Context.MODE_PRIVATE)
        autoCorrect = pf.getBoolean("autocorrect", true)
        loadPredictor()
        if (::kv.isInitialized) kv.loadPrefs()
        applyMaterial()
        applyImeBar()
        applyNavBar(true)
    }

    private var navColorSet = false
    private var lastNavColor = 0
    private var lastNavLight: Boolean? = null

    /**
     * Bar navigasi bawah: transparan saat kaca aktif (menyatu dengan latar keyboard), selain itu solid sesuai tema.
     * Setter jendela hanya dipanggil bila nilainya berubah; memanggilnya tiap kali inset berganti memicu relayout
     * jendela keyboard berulang-ulang (salah satu dugaan penyebab keyboard bergeser saat membuka Recents).
     */
    @Suppress("DEPRECATION")
    private fun applyNavBar(force: Boolean = false) {
        try {
            val w = window?.window ?: return
            val pf = getSharedPreferences("kb", Context.MODE_PRIVATE)
            val follow = pf.getBoolean("nav_follow", true)
            val isLight = ::kv.isInitialized && kv.isLight()
            val col = if (follow && ::kv.isInitialized) kv.bgColor() else (if (isLight) Color.WHITE else Color.BLACK)
            if (force || !navColorSet || col != lastNavColor) {
                w.navigationBarColor = col
                lastNavColor = col
            }
            if (force || !navColorSet) {
                if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
                if (Build.VERSION.SDK_INT >= 28) w.navigationBarDividerColor = Color.TRANSPARENT
            }
            navColorSet = true
            if (Build.VERSION.SDK_INT >= 26 && (force || lastNavLight != isLight)) {
                lastNavLight = isLight
                val f = w.decorView.systemUiVisibility
                val nf = if (isLight) f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    else f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                if (nf != f) w.decorView.systemUiVisibility = nf
            }
        } catch (_: Exception) {}
    }

    /** Berhenti mengambil gambar layar begitu keyboard diminta tampil (supaya keyboard sendiri tidak ikut terambil). */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        val r = super.onShowInputRequested(flags, configChange)
        if (r) BlurCaptureService.kbShown = true
        return r
    }

    override fun onStartInputView(ei: EditorInfo, restarting: Boolean) {
        super.onStartInputView(ei, restarting)
        if (blocked) return
        val cls = ei.inputType and InputType.TYPE_MASK_CLASS
        val variation = ei.inputType and InputType.TYPE_MASK_VARIATION
        suggestOn = cls == InputType.TYPE_CLASS_TEXT &&
            variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            variation != InputType.TYPE_TEXT_VARIATION_URI &&
            (ei.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
        val action = ei.imeOptions and EditorInfo.IME_MASK_ACTION
        val multi = (ei.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val hasAction = action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
        kv.showReturnArrow = hasAction || !multi
        kv.returnLabel = "return"
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) {
            kv.setNumberPage(when {
                cls == InputType.TYPE_CLASS_PHONE -> "+"
                ei.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0 -> "."
                ei.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0 -> "-"
                else -> ""
            })
        } else kv.resetPage()
        applyPrefs()
        captureClip()
        started = false
        combinePair = null
        kv.reloadStickers()
        word.setLength(0); prevWord = null
        resync()
        kv.shift = 0
        updateShiftFromContext()
        refresh()
        pendingMic?.let { currentInputConnection?.commitText(it, 1); pendingMic = null }
    }

    override fun onUpdateSelection(os: Int, oe: Int, ns: Int, ne: Int, cs: Int, ce: Int) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce)
        // kursor dipindah dari luar (bukan oleh keyboard) -> baca ulang kata saat ini
        if (SystemClock.uptimeMillis() - lastOwnEdit > 500 && ::kv.isInitialized) { resync(); refresh() }
    }

    private var lastOwnEdit = 0L

    // QuickPath: alternatif kata hasil geser terakhir (bisa diganti lewat bar saran)
    private var swipeAlts: List<String>? = null
    private var swipeLen = 0

    // Smart Snippet: token /pemicu yang sedang diketik
    private val snipTok = StringBuilder()
    private var snipSug: List<Snippets.Item> = emptyList()

    private fun snipAuto() = getSharedPreferences("kb", Context.MODE_PRIVATE).getBoolean("snip_auto", true)

    private fun expandSnippet(it: Snippets.Item) {
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        ic.deleteSurroundingText(snipTok.length, 0)
        ic.commitText(Snippets.render(this, it.text), 1)
        snipTok.setLength(0); word.setLength(0); snipSug = emptyList()
        started = true; lastSpaceAt = 0
    }

    private fun applyShiftTo(w: String, shift: Int) = when (shift) {
        2 -> w.uppercase()
        1 -> w.replaceFirstChar { it.uppercase() }
        else -> w
    }

    override fun onSwipe(words: List<String>, shift: Int) {
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        started = true; combinePair = null
        snipTok.setLength(0)
        finishWord()
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        val needSpace = before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([{\"'@#/"
        val out = applyShiftTo(words[0], shift)
        ic.commitText((if (needSpace) " " else "") + out + " ", 1)
        swipeAlts = words.map { applyShiftTo(it, shift) }
        swipeLen = out.length + 1
        pred.learn(prevWord, words[0])
        prevWord = words[0].lowercase()
        if (multi) pred.langOf(words[0]).let { if (it >= 0) pred.ctxLang = it }
        word.setLength(0)
        lastSpaceAt = 0
        updateShiftFromContext()
        refresh()
    }

    // ---------- aksi tombol ----------
    override fun onText(s: String) {
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        started = true
        swipeAlts = null
        // lacak token /pemicu (hanya bila "/" diketik di awal kolom atau setelah spasi)
        if (s == "/") {
            val b = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
            snipTok.setLength(0)
            if (b.isEmpty() || b[0].isWhitespace()) snipTok.append('/')
        } else if (snipTok.isNotEmpty() && s.length == 1 && (s[0].isLetterOrDigit() || s[0] == '_')) snipTok.append(s[0].lowercaseChar())
        else snipTok.setLength(0)
        ic.commitText(s, 1)
        combinePair = if (isEmojiStr(s)) detectCombine() else null
        val c = s[0]
        val allDig = word.isNotEmpty() && word.all { it.isDigit() }
        if (s.length == 1 && c.isDigit() && (word.isEmpty() || allDig)) word.append(c)
        else if (s.length == 1 && !allDig && (c.isWordLetter() || (c == '\'' && word.isNotEmpty()))) word.append(c)
        else { finishWord(); if (s == "." || s == "!" || s == "?") updateShiftFromContext() }
        lastSpaceAt = 0
        if (snipTok.length > 1 && snipAuto()) {
            // pemicu lengkap dan unik -> template langsung muncul
            val tok = snipTok.toString()
            val all = Snippets.list(this)
            val ex = all.firstOrNull { it.trigger == tok }
            if (ex != null && all.count { it.trigger.startsWith(tok) } == 1) expandSnippet(ex)
        }
        refresh()
    }

    override fun onDelete() {
        combinePair = null
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) { ic.commitText("", 1); word.setLength(0); snipTok.setLength(0); refresh(); return }
        if (swipeAlts != null) {
            // hapus seluruh kata hasil geser, seperti iOS
            ic.deleteSurroundingText(swipeLen, 0)
            swipeAlts = null; word.setLength(0); resync(); refresh(); return
        }
        if (snipTok.isNotEmpty()) snipTok.deleteCharAt(snipTok.length - 1)
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        if (word.isNotEmpty()) word.deleteCharAt(word.length - 1)
        if (word.isEmpty()) resync()
        if (capMode() != 0) kv.postDelayed({ updateShiftFromContext() }, 40)
        lastSpaceAt = 0
        refresh()
    }

    override fun onSpace() {
        combinePair = null
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        started = true
        swipeAlts = null
        if (snipTok.length > 1) {
            val tok = snipTok.toString()
            val ex = Snippets.list(this).firstOrNull { it.trigger == tok }
            if (ex != null) { expandSnippet(ex); refresh(); return }
        }
        snipTok.setLength(0)
        val now = SystemClock.uptimeMillis()
        // ketuk spasi 2x -> titik + spasi
        if (lastSpaceAt != 0L && now - lastSpaceAt < 600 && word.isEmpty()) {
            val before = ic.getTextBeforeCursor(2, 0)
            if (before != null && before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || before[0].isWordLetter())) {
                ic.deleteSurroundingText(1, 0); ic.commitText(". ", 1)
                lastSpaceAt = 0; updateShiftFromContext(); refresh(); return
            }
        }
        if (suggestOn && autoOn() && word.isNotEmpty() && !word.all { it.isDigit() }) {
            val fix = pred.autocorrect(word.toString())
            if (fix != null) {
                ic.deleteSurroundingText(word.length, 0)
                val out = matchCase(word.toString(), fix)
                ic.commitText(out, 1)
                word.setLength(0); word.append(out)
            }
        }
        ic.commitText(" ", 1)
        finishWord()
        lastSpaceAt = now
        updateShiftFromContext()
        refresh()
    }

    override fun onReturn() {
        combinePair = null; swipeAlts = null; snipTok.setLength(0)
        val ic = currentInputConnection ?: return
        lastOwnEdit = SystemClock.uptimeMillis()
        finishWord()
        val ei = currentInputEditorInfo
        val action = ei?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (ei == null || (ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else ic.performEditorAction(action)
        updateShiftFromContext()
        refresh()
    }

    override fun onShiftChange(state: Int) {}

    override fun onCreateSticker() {
        startActivity(Intent(this, StickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onSticker(f: File) {
        val ei = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val ok = EditorInfoCompat.getContentMimeTypes(ei).any { ClipDescription.compareMimeTypes("image/png", it) }
        if (!ok) { Toast.makeText(this, Lang.tr("Aplikasi ini tidak mendukung stiker dari keyboard"), Toast.LENGTH_SHORT).show(); return }
        val uri: Uri = StickerStore.uri(this, f)
        var flags = 0
        if (Build.VERSION.SDK_INT >= 25) flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
        else grantUriPermission(ei.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val info = InputContentInfoCompat(uri, ClipDescription("stiker", arrayOf("image/png")), null)
        InputConnectionCompat.commitContent(ic, ei, info, flags, null)
    }

    override fun onCursorMove(dir: Int) {
        swipeAlts = null; snipTok.setLength(0)
        sendDownUpKeyEvents(if (dir > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
        word.setLength(0)
    }

    override fun onGlobe(long: Boolean) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        if (long) imm.showInputMethodPicker()
        else if (!switchToNextInputMethod(false)) imm.showInputMethodPicker()
    }

    override fun onMic() {
        if (listening) { sr?.stopListening(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // izin mikrofon belum ada: minta lewat activity kecil yang tidak membuka aplikasi utama
            startActivity(Intent(this, MicActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, Lang.tr("Pengenalan suara tidak tersedia di HP ini"), Toast.LENGTH_SHORT).show(); return
        }
        try { sr?.destroy() } catch (_: Exception) {}
        sr = SpeechRecognizer.createSpeechRecognizer(this)
        sr?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(r: Bundle?) {
                setListening(false)
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrEmpty()) {
                    started = true
                    currentInputConnection?.commitText("$t ", 1)
                    word.setLength(0); prevWord = t.trim().split(' ').lastOrNull()?.lowercase()
                    refresh()
                }
            }
            override fun onError(e: Int) { setListening(false) }
            override fun onReadyForSpeech(p: Bundle?) { setListening(true) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        sr?.startListening(i)
        setListening(true)
    }

    private fun setListening(v: Boolean) {
        listening = v
        if (::kv.isInitialized) kv.micActive = v
    }

    // ---------- saran kata ----------
    private var sugList = arrayOf("", "", "")

    override fun onSuggestion(slot: Int) {
        combinePair = null
        val ic = currentInputConnection ?: return
        val t = sugList[slot]
        if (t.isEmpty()) return
        lastOwnEdit = SystemClock.uptimeMillis()
        if (snipTok.isNotEmpty() && snipSug.isNotEmpty()) {
            snipSug.firstOrNull { it.trigger == t }?.let { expandSnippet(it); refresh(); return }
        }
        if (swipeAlts != null) {
            // ganti kata hasil geser dengan alternatif yang dipilih
            ic.deleteSurroundingText(swipeLen, 0)
            ic.commitText("$t ", 1)
            swipeLen = t.length + 1
            prevWord = t.lowercase()
            refresh(); return
        }
        val typed = word.toString()
        if (isEmojiStr(t)) {
            // emoji ditambahkan setelah kata, kata tetap
            ic.commitText(if (typed.isNotEmpty()) " $t " else "$t ", 1)
            finishWord(); lastSpaceAt = 0; updateShiftFromContext(); refresh(); return
        }
        if (slot == 0 && typed.isNotEmpty()) {
            // kata ketikan sendiri: simpan apa adanya
            pred.learn(prevWord, typed)
            ic.commitText(" ", 1)
        } else {
            val out = if (typed.isNotEmpty()) matchCase(typed, t) else t
            if (typed.isNotEmpty()) ic.deleteSurroundingText(typed.length, 0)
            ic.commitText("$out ", 1)
            word.setLength(0); word.append(out)
        }
        finishWord()
        lastSpaceAt = 0
        updateShiftFromContext()
        refresh()
    }

    private fun refresh() {
        if (!::kv.isInitialized) return
        if (combinePair != null) {
            sugList = arrayOf("", "", ""); kv.probs = emptyMap(); kv.setSuggestions("", "", "", false); kv.setCombine(combinePair); return
        }
        kv.setCombine(null)
        val sa = swipeAlts
        if (sa != null) {
            sugList = arrayOf(sa.getOrElse(0) { "" }, sa.getOrElse(1) { "" }, sa.getOrElse(2) { "" })
            kv.probs = emptyMap(); kv.setSuggestions(sugList[0], sugList[1], sugList[2], false)
            return
        }
        snipSug = if (snipTok.isNotEmpty()) Snippets.match(this, snipTok.toString()) else emptyList()
        if (snipSug.isNotEmpty()) {
            sugList = arrayOf(snipSug[0].trigger, snipSug.getOrNull(1)?.trigger ?: "", snipSug.getOrNull(2)?.trigger ?: "")
            kv.probs = emptyMap(); kv.setSuggestions(sugList[0], sugList[1], sugList[2], false)
            return
        }
        kv.setClipSuggestion(if (suggestOn && word.isEmpty()) activeClipImg() else null)
        if (!suggestOn) { kv.probs = emptyMap(); kv.setSuggestions("", "", "", false); sugList = arrayOf("", "", ""); return }
        val w = word.toString()
        if (w.isEmpty() && !started) {
            sugList = arrayOf("", "", ""); kv.probs = emptyMap(); kv.setSuggestions("", "", "", false)
        } else if (w.isEmpty()) {
            val n = pred.nextWord(prevWord)
            val em = prevWord?.let { SugExtra.emojiFor(it) }
            sugList = arrayOf(n.getOrElse(0) { "" }, n.getOrElse(1) { "" }, em ?: n.getOrElse(2) { "" })
            kv.probs = emptyMap()
            kv.setSuggestions(sugList[0], sugList[1], sugList[2], false)
        } else if (w.all { it.isDigit() }) {
            // angka: versi bertitik ribuan, atau kata (1 -> satu), atau persen
            val lang = Langs.cur(this)
            val g = SugExtra.grouped(w, lang); val wd = SugExtra.wordFor(w, lang)
            val a = g ?: wd ?: ""
            val b = if (g != null) (wd ?: "") else if (w.length <= 3) "$w%" else ""
            sugList = arrayOf(w, a, b)
            kv.probs = emptyMap()
            kv.setSuggestions("«$w»", a, b, false)
        } else {
            val fix = if (autoOn()) pred.autocorrect(w) else null
            val s = pred.suggest(w, prevWord, 3)
            var best = fix ?: s.getOrNull(0) ?: ""
            SugExtra.digitsFor(w)?.let { best = it } // kata angka -> angka
            var second = s.firstOrNull { it != best } ?: ""
            (SugExtra.emojiFor(w) ?: SugExtra.emojiFor(best))?.let { second = it }
            sugList = arrayOf(w, best, second)
            kv.probs = pred.nextLetters(w)
            kv.setSuggestions("«$w»", cased(w, best), cased(w, second), fix != null)
            // tampilan memakai teks dengan tanda « », daftar sugList menyimpan teks asli
        }
    }

    private fun cased(typed: String, s: String): String =
        if (s.isNotEmpty() && typed.isNotEmpty() && typed[0].isUpperCase()) s.replaceFirstChar { it.uppercase() } else s

    private fun matchCase(typed: String, s: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> s.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> s.replaceFirstChar { it.uppercase() }
        else -> s
    }

    private fun finishWord() {
        if (word.isNotEmpty()) {
            val w = word.toString()
            if (suggestOn && w.any { it.isWordLetter() }) pred.learn(prevWord, w)
            prevWord = w.lowercase()
            if (multi) pred.langOf(w).let { if (it >= 0) pred.ctxLang = it }
            word.setLength(0)
        }
    }

    private fun resync() {
        swipeAlts = null; snipTok.setLength(0)
        val ic = currentInputConnection ?: return
        val t = ic.getTextBeforeCursor(40, 0)?.toString() ?: return
        word.setLength(0)
        var i = t.length
        while (i > 0 && (t[i - 1].isWordLetter() || t[i - 1] == '\'')) i--
        word.append(t.substring(i))
        var j = i
        while (j > 0 && !t[j - 1].isWordLetter()) j--
        var k = j
        while (k > 0 && t[k - 1].isWordLetter()) k--
        prevWord = if (j > k) t.substring(k, j).lowercase() else null
    }

    /** 0 otomatis (ikut aplikasi), 1 kapital duluan, 2 kecil duluan. */
    private fun capMode() = getSharedPreferences("kb", Context.MODE_PRIVATE).getInt("cap_mode", 0)

    private fun updateShiftFromContext() {
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo ?: return
        if (kv.shift == 2) return
        if (Langs.cur(this) == Langs.HI) { kv.shift = 0; return } // Devanagari tidak punya huruf kapital
        kv.shift = when (capMode()) {
            2 -> 0 // huruf kecil duluan
            1 -> { // huruf kapital duluan: awal kolom dan awal kalimat
                val v = ei.inputType and InputType.TYPE_MASK_VARIATION
                val plain = ei.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
                    v != InputType.TYPE_TEXT_VARIATION_PASSWORD && v != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
                    v != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD && v != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
                    v != InputType.TYPE_TEXT_VARIATION_URI
                val b = ic.getTextBeforeCursor(4, 0)?.toString() ?: ""
                val start = b.isEmpty() || b.endsWith("\n") ||
                    (b.last().isWhitespace() && b.trimEnd().lastOrNull().let { it == '.' || it == '!' || it == '?' })
                if (plain && start) 1 else 0
            }
            else -> if (ic.getCursorCapsMode(ei.inputType) != 0) 1 else 0
        }
    }
}
