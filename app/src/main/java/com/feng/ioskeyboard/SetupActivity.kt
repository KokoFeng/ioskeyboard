package com.feng.ioskeyboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View

/** Aplikasi pengaturan: halaman utama berisi kategori, tiap kategori punya halaman sendiri. */
class SetupActivity : Activity() {
    private var builtCode = ""
    private var builtTheme = -1
    private var backupPw = ""
    private fun appThemePref() = getSharedPreferences("kb", Context.MODE_PRIVATE).getInt("app_theme", 0)
    private var blocked = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        if (Guard.blockIfTampered(this)) { blocked = true; return }
        builtCode = Lang.code
        builtTheme = appThemePref()
        val pf = getSharedPreferences("kb", Context.MODE_PRIVATE)
        val page = intent.getStringExtra("page") ?: "main"
        if (page == "main") {
            if (!pf.getBoolean("onboarded", false)) {
                blocked = true
                startActivity(Intent(this, OnboardingActivity::class.java)); finish(); return
            }
            if (!Account.unlocked) {
                blocked = true
                startActivity(Intent(this, AccountActivity::class.java)); finish(); return
            }
            CrashReporter.showIfAny(this)
        }
        build(page, pf)
    }

    @Suppress("DEPRECATION")
    private fun open(p: String) {
        startActivity(Intent(this, SetupActivity::class.java).putExtra("page", p))
        overridePendingTransition(R.anim.ios_in_right, R.anim.ios_out_left)
    }

    @Suppress("DEPRECATION")
    private fun openBgTest() {
        startActivity(Intent(this, BgTestActivity::class.java))
        overridePendingTransition(R.anim.ios_in_right, R.anim.ios_out_left)
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        if (intent?.getStringExtra("page") != null) overridePendingTransition(R.anim.ios_in_left, R.anim.ios_out_right)
    }

    private fun build(page: String, pf: SharedPreferences) {
        val pal = palette()
        val ui = Screen(this, pal)
        if (page != "main") ui.backButton(Lang.tr("Pengaturan"))
        when (page) {
            "try" -> tryPage(ui)
            "look" -> lookPage(ui, pf)
            "layout" -> layoutPage(ui, pf)
            "typing" -> typingPage(ui, pf)
            "lang" -> languagePage(ui, pf)
            "emoji" -> emojiPage(ui, pf, pal)
            "clip" -> clipPage(ui, pf, pal)
            "profile" -> profilePage(ui, pf)
            "snippet" -> snippetPage(ui, pf)
            "account" -> accountPage(ui, pf)
            else -> mainPage(ui, pf)
        }
        ui.show()
    }

    private fun mainPage(ui: Screen, pf: SharedPreferences) {
        val name = pf.getString("user_name", "") ?: ""
        val showHeader = pf.getInt("name_show", 0).let { it == 2 || it == 3 }
        val av = Avatar.view(this, 46f)
        av.setOnClickListener { open("account") }
        ui.title("Keyboard", if (showHeader && name.isNotBlank()) Lang.tr("Halo, %s").format(name) else Lang.tr("KeyOS untuk Android"), av)
        ui.heroCard(R.mipmap.ic_launcher, if (name.isNotBlank()) name else "KeyOS", Lang.tr("Feng iOS on Droid"), { open("profile") })
        ui.section(Lang.tr("Coba"))
        ui.card(
            ui.categoryRow("keyboard", 0xFF007AFF.toInt(), Lang.tr("Coba keyboard"), Lang.tr("Huruf, angka, dan telepon")) { open("try") },
            ui.categoryRow("photo", 0xFFFF375F.toInt(), Lang.tr("Uji latar keyboard"), Lang.tr("Latar gambar untuk cek blur")) { openBgTest() }
        )
        ui.section(Lang.tr("Keyboard"))
        ui.card(
            ui.categoryRow("half", 0xFF5856D6.toInt(), Lang.tr("Tampilan"), Lang.tr("Tema, font, latar")) { open("look") },
            ui.categoryRow("grid", 0xFF8E8E93.toInt(), Lang.tr("Tata letak"), Lang.tr("Ukuran dan posisi")) { open("layout") },
            ui.categoryRow("textformat", 0xFF34C759.toInt(), Lang.tr("Pengetikan"), Lang.tr("Huruf awal, koreksi, suara, getar")) { open("typing") },
            ui.categoryRow("globe", 0xFF32ADE6.toInt(), Lang.tr("Bahasa"), Lang.tr("Bahasa ketikan dan aplikasi")) { open("lang") }
        )
        ui.section(Lang.tr("Konten"))
        ui.card(
            ui.categoryRow("smile", 0xFFFF9500.toInt(), Lang.tr("Emoji & Stiker"), Lang.tr("Pencarian, stiker, emoji buatan")) { open("emoji") },
            ui.categoryRow("clip", 0xFFAF52DE.toInt(), "Clipboard", Lang.tr("Riwayat salinan")) { open("clip") },
            ui.categoryRow("sparkle", 0xFF00C7BE.toInt(), "Smart Snippet", Lang.tr("Template pesan, ketik /email")) { open("snippet") }
        )
        ui.section(Lang.tr("Lainnya"))
        ui.card(
            ui.categoryRow("profile", 0xFF5AC8FA.toInt(), Lang.tr("Profil"), Lang.tr("Nama di spasi dan header")) { open("profile") },
            ui.categoryRow("redo", 0xFF636366.toInt(), Lang.tr("Jalankan setup lagi"), Lang.tr("Panduan awal")) { startActivity(Intent(this, OnboardingActivity::class.java)) },
            ui.categoryRow("heart", 0xFFFF2D55.toInt(), Lang.tr("Dukungan"), SupportConfig.LABEL) { openSupport() }
        )
    }

    private fun tryPage(ui: Screen) {
        ui.title(Lang.tr("Coba keyboard"), Lang.tr("Ketuk kolom untuk memunculkan keyboard."))
        ui.section(Lang.tr("Huruf"))
        ui.rawCard(ui.tryField(Lang.tr("Ketik di sini…"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 3))
        ui.section(Lang.tr("Number keyboard"))
        ui.rawCard(ui.tryField(Lang.tr("Angka"), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL))
        ui.section(Lang.tr("Telepon"))
        ui.rawCard(ui.tryField(Lang.tr("Nomor telepon"), InputType.TYPE_CLASS_PHONE))
        ui.footer(Lang.tr("Putar HP untuk mencoba tampilan landscape."))
    }

    private fun lookPage(ui: Screen, pf: SharedPreferences) {
        ui.title(Lang.tr("Tampilan"))
        ui.section(Lang.tr("Tema aplikasi"))
        ui.card(ui.segmentRow(Lang.tr("Tampilan aplikasi"), arrayOf(Lang.tr("Sistem"), Lang.tr("Terang"), Lang.tr("Gelap")), pf.getInt("app_theme", 0)) {
            pf.edit().putInt("app_theme", it).apply(); recreate()
        })
        ui.footer(Lang.tr("Mengatur tampilan aplikasi KeyOS ini (pengaturan, login, editor). Tema keyboard diatur terpisah di bawah."))
        ui.section(Lang.tr("Tema"))
        ui.card(
            ui.segmentRow(Lang.tr("Tema"), arrayOf(Lang.tr("Gelap"), Lang.tr("Terang"), Lang.tr("Sistem")), pf.getInt("theme", 0)) { pf.edit().putInt("theme", it).apply() },
            ui.segmentRow(Lang.tr("Gaya font"), arrayOf(Lang.tr("Reguler"), "Bold"), pf.getInt("font_style", 0)) { pf.edit().putInt("font_style", it).apply(); window.decorView.post { recreate() } }
        )
        ui.section(Lang.tr("Tema buatan sendiri"))
        val activeTheme = ThemeStore.active(this)
        val trows = ArrayList<View>()
        trows.add(ui.checkRow(Lang.tr("Bawaan"), Lang.tr("Gelap, Terang, atau Sistem"), activeTheme == null) { ThemeStore.setActive(this, ""); recreate() })
        for (t in ThemeStore.all(this)) trows.add(ui.checkRow(t.name, null, activeTheme?.id == t.id) { themeSheet(t) })
        trows.add(ui.actionRow("+ " + Lang.tr("Buat tema baru"), ui.pal.accent) { startActivityForResult(Intent(this, ThemeEditorActivity::class.java), 31) })
        ui.card(*trows.toTypedArray())
        ui.footer(Lang.tr("Buat tema dengan foto atau gradasi sebagai latar, warna tombol sendiri, serta aksesori emoji atau stiker foto di atas keyboard."))
        ui.section(Lang.tr("Latar"))
        ui.card(
            ui.switchRow(Lang.tr("Latar tembus pandang (blur)"), pf, "material"),
            ui.sliderRow(Lang.tr("Kekuatan blur"), pf, "bg_blur", 0, 100, 40, "%"),
            ui.sliderRow(Lang.tr("Opasitas latar"), pf, "bg_opacity", 30, 100, 100, "%"),
            ui.toggleRow(Lang.tr("Blur sungguhan (rekam layar)"), BlurCaptureService.running) { on ->
                if (on) askBlurCapture() else { BlurCaptureService.stop(this); refreshSoon() }
            },
            ui.switchRow(Lang.tr("Bar bawah ikut warna keyboard"), pf, "nav_follow")
        )
        val blur = android.os.Build.VERSION.SDK_INT >= 31 &&
            (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).isCrossWindowBlurEnabled
        ui.footer(Lang.tr(when {
            BlurCaptureService.running && !blur -> "Mode latar: blur sungguhan lewat gambar layar kecil (aktif). Gambar hanya di memori. Matikan saklar atau notifikasinya untuk berhenti."
            blur -> "Mode latar: blur sungguhan (isi layar di belakang keyboard ikut diburamkan). Kekuatan blur mengatur seberapa buram; Opasitas latar mengatur seberapa tembus pandang kacanya."
            android.os.Build.VERSION.SDK_INT >= 29 -> "Mode latar: kaca berkabut. HP ini tidak mendukung blur sungguhan (edisi Go dan sebagian HP memang mematikannya), jadi kaca dibuat berkabut: makin besar Kekuatan blur, makin tersamar detail di belakang keyboard, ditambah kilau dan butiran halus. Ini bukan blur asli."
            else -> "Mode latar: kaca tipis (Android 9 ke bawah). Tanpa blur sungguhan; Kekuatan blur membuat kaca lebih berkabut dan Opasitas latar mengatur tembus pandangnya."
        }))
        ui.section(Lang.tr("Bar sistem"))
        ui.card(ui.switchRow(Lang.tr("Sembunyikan bar bawah"), pf, "hide_ime_bar"))
        ui.footer(Lang.tr(if (android.os.Build.VERSION.SDK_INT >= 35)
            "Hanya bisa menyembunyikan bar bawah yang digambar keyboard (Android 15+). Bar milik sistem tidak bisa disembunyikan tanpa root. Tombol ganti keyboard di bar itu biasanya muncul hanya bila ada lebih dari satu keyboard aktif."
            else "Di bawah Android 15 bar bawah itu digambar sistem, jadi tidak bisa disembunyikan tanpa root. Tombol ganti keyboard di bar itu biasanya muncul hanya bila ada lebih dari satu keyboard aktif."))
    }

    private fun layoutPage(ui: Screen, pf: SharedPreferences) {
        ui.title(Lang.tr("Tata letak"))
        ui.section(Lang.tr("Ukuran"))
        ui.card(
            ui.sliderRow(Lang.tr("Tinggi keyboard"), pf, "kb_h", 85, 110, 100, "%"),
            ui.sliderRow(Lang.tr("Tinggi saran teks"), pf, "sug_h", 70, 140, 100, "%"),
            ui.sliderRow(Lang.tr("Tinggi kolom pencarian emoji"), pf, "search_h", 70, 120, 100, "%")
        )
        ui.section(Lang.tr("Ikon bawah"))
        ui.card(
            ui.segmentRow(Lang.tr("Ikon kiri bawah"), arrayOf("Globe", "Emoji", Lang.tr("Keduanya")), pf.getInt("left_icon", 0)) { pf.edit().putInt("left_icon", it).apply() },
            ui.sliderRow(Lang.tr("Posisi ikon globe & mic"), pf, "icon_y", -60, 60, 0),
            ui.sliderRow(Lang.tr("Ukuran ikon globe & mic"), pf, "icon_sz", 60, 140, 100, "%")
        )
        ui.footer(Lang.tr("Posisi ikon: nilai negatif menaikkan, positif menurunkan. Perubahan berlaku saat keyboard dibuka lagi."))
    }

    private fun typingPage(ui: Screen, pf: SharedPreferences) {
        ui.title(Lang.tr("Pengetikan"))
        ui.section(Lang.tr("Huruf awal"))
        ui.card(ui.segmentRow(Lang.tr("Huruf awal"), arrayOf(Lang.tr("Otomatis"), Lang.tr("Kapital"), Lang.tr("Kecil")), pf.getInt("cap_mode", 0)) { pf.edit().putInt("cap_mode", it).apply() })
        ui.footer(Lang.tr("Otomatis mengikuti aplikasi. Kapital: awal kalimat selalu besar. Kecil: selalu mulai huruf kecil."))
        ui.section(Lang.tr("Bantuan"))
        ui.card(ui.switchRow(Lang.tr("Koreksi otomatis"), pf, "autocorrect"), ui.switchRow(Lang.tr("Pindai teks & barcode layar penuh"), pf, "scan_full", false))
        ui.section("QuickPath")
        ui.card(ui.switchRow(Lang.tr("Ketik dengan menggeser jari"), pf, "quickpath"))
        ui.footer(Lang.tr("Tulis kata dengan menggeser jari dari satu huruf ke huruf lain tanpa mengangkat jari. Kata dikenali dari kamus dan kata yang kamu pelajari. Hapus sekali untuk membuang seluruh kata hasil geser; alternatif kata ada di bar saran."))
        ui.section(Lang.tr("Respons"))
        ui.card(
            ui.switchRow(Lang.tr("Suara ketik"), pf, "sound"),
            ui.switchRow(Lang.tr("Getar saat mengetik"), pf, "haptic"),
            ui.switchRow(Lang.tr("Getar adaptif"), pf, "haptic_adaptive"),
            ui.segmentRow(Lang.tr("Kekuatan getar"), arrayOf(Lang.tr("Lembut"), Lang.tr("Sedang"), Lang.tr("Kuat")), pf.getInt("haptic_level", 1)) { pf.edit().putInt("haptic_level", it).apply() }
        )
        ui.footer(Lang.tr("Getar adaptif: tiap jenis tombol berbeda. Huruf paling ringan, spasi dan shift lebih tegas, hapus sedang, enter kuat dua kali."))
    }

    private fun languagePage(ui: Screen, pf: SharedPreferences) {
        ui.title(Lang.tr("Bahasa"))
        ui.section(Lang.tr("Bahasa keyboard"))
        ui.card(*Array(Langs.NAMES.size) { i ->
            ui.toggleRow(Langs.NAMES[i], (Langs.mask(this) and (1 shl i)) != 0) { on ->
                var m = Langs.mask(this)
                m = if (on) m or (1 shl i) else m and (1 shl i).inv()
                pf.edit().putInt("lang_mask", if (m and Langs.ALL == 0) Langs.ALL else m and Langs.ALL).apply()
            }
        })
        ui.footer(Lang.tr("Ketuk globe untuk berganti bahasa ketikan. Tekan lama globe untuk memilih langsung."))
        ui.section(Lang.tr("Pengetikan multibahasa"))
        ui.card(ui.switchRow(Lang.tr("Pengetikan multibahasa"), pf, "multilang"))
        ui.footer(Lang.tr("Saran kata dan koreksi memakai semua bahasa aktif sekaligus, jadi kamu bisa mengetik campur Indonesia, English, dan lainnya tanpa berganti keyboard. Keyboard mengikuti bahasa kata terakhir yang kamu ketik."))
        ui.section(Lang.tr("Bahasa"))
        ui.card(
            ui.navRow(Lang.tr("Bahasa"), ui.valueText(Lang.currentName())) { startActivity(Intent(this, LanguageActivity::class.java)) }
        )
    }

    private fun emojiPage(ui: Screen, pf: SharedPreferences, pal: Palette) {
        ui.title(Lang.tr("Emoji & Stiker"))
        ui.section("Emoji")
        ui.card(ui.switchRow(Lang.tr("Pencarian emoji"), pf, "emoji_search"))
        ui.footer(Lang.tr("Sematkan emoji: tekan-tahan emoji di panel emoji, seret ke baris bawah lalu lepas. Tekan-tahan emoji tersemat untuk melepas."))
        ui.section(Lang.tr("Alat"))
        ui.card(
            ui.navRow(Lang.tr("Stiker")) { startActivity(Intent(this, StickerActivity::class.java)) }
        )
        ui.section(Lang.tr("Emoji buatan"))
        ui.card(
            ui.actionRow(Lang.tr("Hapus semua emoji buatan"), pal.red) {
                IosDialog.alert(this, Lang.tr("Hapus semua emoji buatan?"),
                    Lang.tr("Emoji gabungan yang disimpan di tab Terbaru akan dihapus. Stiker tidak ikut dihapus."),
                    listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
                        IosDialog.Action(Lang.tr("Hapus"), IosDialog.DESTRUCTIVE) { GenStore.clear(this) }))
            }
        )
        ui.footer(Lang.tr("Buat emoji gabungan: ketik dua emoji lalu ketuk Gabungkan, atau pakai tombol Gabung di panel emoji."))
    }

    private fun clipPage(ui: Screen, pf: SharedPreferences, pal: Palette) {
        ui.title("Clipboard")
        ui.section("Clipboard")
        ui.card(
            ui.switchRow(Lang.tr("Simpan riwayat clipboard"), pf, "clip_on"),
            ui.actionRow(Lang.tr("Hapus riwayat"), pal.red) {
                IosDialog.alert(this, Lang.tr("Hapus riwayat clipboard?"), Lang.tr("Item yang disematkan tidak ikut dihapus."),
                    listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
                        IosDialog.Action(Lang.tr("Hapus"), IosDialog.DESTRUCTIVE) { ClipStore.clearUnpinned(this) }))
            }
        )
        ui.footer(Lang.tr("Riwayat clipboard dan kata yang kamu ketik hanya disimpan di perangkat ini."))
    }

    private fun profilePage(ui: Screen, pf: SharedPreferences) {
        val name = pf.getString("user_name", "") ?: ""
        ui.title(Lang.tr("Profil"))
        ui.section(Lang.tr("Profil"))
        ui.card(
            ui.inputRow(Lang.tr("Nama kamu"), name) { pf.edit().putString("user_name", it.trim()).apply() },
            ui.segmentRow(Lang.tr("Tampilkan nama di"), arrayOf(Lang.tr("Tidak"), Lang.tr("Spasi"), "Header", Lang.tr("Keduanya")), pf.getInt("name_show", 0)) { pf.edit().putInt("name_show", it).apply() }
        )
        ui.card(
            ui.sliderRow(Lang.tr("Kemiringan huruf nama"), pf, "name_skew", -30, 30, 0, "°"),
            ui.sliderRow(Lang.tr("Putar nama di spasi"), pf, "name_rot", -30, 30, 0, "°")
        )
        ui.footer(Lang.tr("Nama muncul di tombol spasi dan/atau di bagian atas halaman ini. Kemiringan huruf: negatif miring ke kiri, positif miring ke kanan (seperti huruf miring). Putar: mengangkat sisi kanan atau kiri."))
    }

    private fun refreshSoon() { android.os.Handler(mainLooper).postDelayed({ recreate() }, 700) }

    private fun askBlurCapture() {
        IosDialog.alert(this, Lang.tr("Blur sungguhan lewat rekam layar"),
            Lang.tr("HP ini tidak punya blur jendela, jadi keyboard bisa memburamkan isi layar dengan mengambil gambar layar berukuran sangat kecil (1/10) saat keyboard tersembunyi. Gambar hanya ada di memori, tidak disimpan, dan tidak dikirim ke mana pun. Android akan menampilkan izin rekam layar dan notifikasi tetap selama fitur aktif. Aplikasi yang memblokir tangkapan layar (misalnya bank) akan terlihat hitam dan memburamkan jadi gelap. Pilih rekam seluruh layar."),
            listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL) { recreate() },
                IosDialog.Action(Lang.tr("Lanjutkan"), IosDialog.BOLD) { requestProjection() })
        ).setOnCancelListener { recreate() }
    }

    @Suppress("DEPRECATION")
    private fun requestProjection() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 52)
            return
        }
        launchProjection()
    }

    private fun launchProjection() {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
            val i = if (android.os.Build.VERSION.SDK_INT >= 34)
                mpm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
            else mpm.createScreenCaptureIntent()
            startActivityForResult(i, 51)
        } catch (_: Exception) { recreate() }
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == 52) launchProjection()   // lanjut walau notifikasi ditolak
    }

    private fun askBackup() {
        val f = IosDialog.field(this, Lang.tr("Password"))
        f.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val err = IosDialog.errorText(this)
        val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; addView(f); addView(err) }
        var dlg: android.app.Dialog? = null
        dlg = IosDialog.alert(this, Lang.tr("Buat cadangan"),
            Lang.tr("Masukkan password akunmu. Cadangan dienkripsi dengan password ini, dan password yang sama dibutuhkan untuk memulihkannya."),
            listOf(IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
                IosDialog.Action(Lang.tr("Lanjut"), IosDialog.BOLD, false) {
                    val pw = f.text.toString()
                    if (Account.checkPassword(this, Account.username(this), pw)) { backupPw = pw; dlg?.dismiss(); startBackupPicker() }
                    else { err.text = if (Account.lockLeft() > 0) Lang.tr("Terlalu banyak percobaan. Coba lagi dalam %d detik.").format(Account.lockLeft()) else Lang.tr("Password salah."); err.visibility = View.VISIBLE }
                }), box)
    }

    private fun startBackupPicker() {
        val name = "KeyOS-cadangan-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date()) + ".keyosbak"
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), 61)
        } catch (_: Exception) { backupPw = ""; android.widget.Toast.makeText(this, Lang.tr("Gagal menyimpan cadangan."), android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun themeSheet(t: KbTheme) {
        IosDialog.sheet(this, t.name, null, listOf(
            IosDialog.Action(Lang.tr("Pakai tema")) { ThemeStore.setActive(this, t.id); recreate() },
            IosDialog.Action(Lang.tr("Edit")) { startActivityForResult(Intent(this, ThemeEditorActivity::class.java).putExtra("id", t.id), 31) },
            IosDialog.Action(Lang.tr("Duplikat")) { ThemeStore.duplicate(this, t.id); recreate() },
            IosDialog.Action(Lang.tr("Hapus"), IosDialog.DESTRUCTIVE) {
                IosDialog.alert(this, Lang.tr("Hapus tema ini?"), Lang.tr("Tema dan gambarnya akan dihapus."), listOf(
                    IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL),
                    IosDialog.Action(Lang.tr("Hapus"), IosDialog.DESTRUCTIVE) { ThemeStore.delete(this, t.id); recreate() }))
            },
            IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL)))
    }

    private fun snippetPage(ui: Screen, pf: SharedPreferences) {
        ui.title("Smart Snippet", Lang.tr("Ketik pemicu seperti /email, template langsung muncul."))
        ui.section(Lang.tr("Pengaturan"))
        ui.card(ui.switchRow(Lang.tr("Perluas otomatis"), pf, "snip_auto"))
        ui.footer(Lang.tr("Aktif: template muncul begitu pemicu lengkap diketik. Mati: template muncul saat menekan spasi atau memilih pemicu di bar saran."))
        ui.section(Lang.tr("Snippet"))
        val w = (150 * resources.displayMetrics.density).toInt()
        val rows = ArrayList<View>()
        for (sn in Snippets.list(this)) {
            val pv = ui.valueText(sn.text.lineSequence().firstOrNull().orEmpty()).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = w; textSize = 15f
            }
            rows.add(ui.navRow(sn.trigger, pv) { editSnippet(sn) })
        }
        rows.add(ui.actionRow(Lang.tr("Tambah snippet"), ui.pal.accent) { editSnippet(null) })
        ui.card(*rows.toTypedArray())
        ui.footer(Lang.tr("Pemicu diawali / lalu huruf atau angka, contoh /email. Dalam template, {nama} diganti nama profilmu dan {tanggal} diganti tanggal hari ini."))
    }

    private fun editSnippet(item: Snippets.Item?) {
        val d = resources.displayMetrics.density
        val trig = IosDialog.field(this, "/email", item?.trigger ?: "/")
        val body = IosDialog.field(this, Lang.tr("Isi template"), item?.text ?: "", 5, true)
        val err = IosDialog.errorText(this)
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(trig)
            addView(body, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).toInt() })
            addView(err)
        }
        var dlg: android.app.Dialog? = null
        val save = IosDialog.Action(Lang.tr("Simpan"), IosDialog.BOLD, false) {
            if (Snippets.put(this, item?.trigger, trig.text.toString(), body.text.toString())) { dlg?.dismiss(); recreate() }
            else { err.text = Lang.tr("Pemicu tidak valid atau sudah dipakai, atau isi kosong."); err.visibility = View.VISIBLE }
        }
        val cancel = IosDialog.Action(Lang.tr("Batal"), IosDialog.CANCEL)
        val acts = if (item == null) listOf(cancel, save)
            else listOf(save, IosDialog.Action(Lang.tr("Hapus"), IosDialog.DESTRUCTIVE) { Snippets.remove(this, item.trigger); recreate() }, cancel)
        dlg = IosDialog.alert(this, if (item == null) Lang.tr("Snippet baru") else Lang.tr("Ubah snippet"), null, acts, box)
    }

    private fun accountPage(ui: Screen, pf: SharedPreferences) {
        ui.title(Lang.tr("Akun"))
        val d = resources.displayMetrics.density
        val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL }
        val av = Avatar.view(this, 108f)
        av.setOnClickListener { Avatar.pick(this, 11) }
        box.addView(av, android.widget.LinearLayout.LayoutParams((108 * d).toInt(), (108 * d).toInt()))
        box.addView(android.widget.TextView(this).apply {
            text = Account.username(this@SetupActivity).ifBlank { "KeyOS" }; textSize = 24f; setTextColor(ui.pal.text)
            typeface = Fonts.heavy(this@SetupActivity); gravity = android.view.Gravity.CENTER; setPadding(0, (12 * d).toInt(), 0, 0)
        })
        box.addView(android.widget.TextView(this).apply { text = Lang.tr("Akun KeyOS"); textSize = 15f; setTextColor(ui.pal.sub); gravity = android.view.Gravity.CENTER })
        ui.addRaw(box, 8f)
        ui.section(Lang.tr("Foto profil"))
        val photoRows = ArrayList<View>()
        photoRows.add(ui.actionRow(Lang.tr("Pilih foto…"), ui.pal.accent) { Avatar.pick(this, 11) })
        if (Avatar.exists(this)) photoRows.add(ui.actionRow(Lang.tr("Hapus foto"), ui.pal.red) { Avatar.clear(this); recreate() })
        ui.card(*photoRows.toTypedArray())
        ui.section(Lang.tr("Detail akun"))
        ui.card(
            ui.infoRow(Lang.tr("Nama pengguna"), Account.username(this)),
            ui.infoRow(Lang.tr("Pertanyaan keamanan"), Account.question(this))
        )
        ui.footer(Lang.tr("Password dan jawaban pertanyaan keamanan disimpan sebagai hash, tidak bisa dibaca ulang."))
        ui.section(Lang.tr("Cadangan"))
        ui.card(ui.actionRow(Lang.tr("Buat cadangan…"), ui.pal.accent) { askBackup() })
        ui.footer(Lang.tr("Cadangan berisi semua tema, snippet, pengaturan, foto profil, dan akunmu, dienkripsi dengan passwordmu. Untuk memakainya lagi di HP ini atau HP lain, pilih Pulihkan dari cadangan di layar masuk."))
        ui.section(Lang.tr("Keamanan"))
        ui.card(ui.actionRow(Lang.tr("Kunci sekarang"), ui.pal.accent) {
            Account.unlocked = false
            startActivity(Intent(this, AccountActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finishAffinity()
        })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 31) { recreate(); return }
        if (req == 61) {
            val u = data?.data
            if (res == RESULT_OK && u != null) {
                val ok = try {
                    val b = Backup.create(this, backupPw)
                    contentResolver.openOutputStream(u)?.use { it.write(b) }
                    true
                } catch (_: Exception) { false }
                android.widget.Toast.makeText(this, Lang.tr(if (ok) "Cadangan tersimpan." else "Gagal menyimpan cadangan."), android.widget.Toast.LENGTH_LONG).show()
            }
            backupPw = ""
            return
        }
        if (req == 51) {
            if (res == RESULT_OK && data != null) BlurCaptureService.start(this, res, data)
            refreshSoon(); return
        }
        if (req == 11 && res == RESULT_OK) {
            val u = data?.data
            if (u != null && Avatar.saveFromUri(this, u)) recreate()
            else android.widget.Toast.makeText(this, Lang.tr("Foto tidak bisa dibaca"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSupport() {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SupportConfig.URL))) }
        catch (_: Exception) { android.widget.Toast.makeText(this, Lang.tr("Tidak bisa membuka tautan"), android.widget.Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        // keluar dari halaman utama = aplikasi terkunci lagi
        if (!blocked && isFinishing && intent.getStringExtra("page") == null) Account.unlocked = false
        super.onDestroy()
    }

    override fun onRestart() {
        super.onRestart()
        // halaman utama dibangun ulang agar nama/font terbaru ikut tampil
        if (!blocked && intent.getStringExtra("page") == null) recreate()
    }

    override fun onResume() {
        super.onResume()
        // bahasa diganti dari layar Bahasa -> muat ulang tampilan
        if (!blocked && (builtCode != Lang.code || builtTheme != appThemePref())) recreate()
    }
}
