package com.feng.ioskeyboard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs
import kotlin.math.min

/**
 * Pindai teks dari kamera (mirip "Text from Camera" iOS): panel di bagian bawah layar,
 * teks dikenali langsung (ML Kit, di perangkat), tombol Sisipkan memasukkan teks ke kolom ketik.
 */
@Suppress("DEPRECATION")
class ScanActivity : Activity() {
    private lateinit var tv: TextureView
    private lateinit var info: TextView
    private lateinit var sheet: FrameLayout
    private lateinit var holder: FrameLayout
    private var cam: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private val thread = HandlerThread("scan").also { it.start() }
    private val bg = Handler(thread.looper)
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val barcodes by lazy {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build())
    }
    @Volatile private var latestText = ""
    @Volatile private var latestCode = ""
    /** Barcode/QR didahulukan; bila tidak ada, teks hasil pindai. */
    private val latest: String get() = if (latestCode.isNotBlank()) latestCode else latestText
    @Volatile private var busy = false
    @Volatile private var lastRun = 0L
    @Volatile private var closed = false
    private var sensor = 90
    private var torch = false
    private var hasFlash = false
    private var reqBuilder: CaptureRequest.Builder? = null
    private lateinit var torchBtn: ImageView
    private var preview = Size(1280, 960)

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Lang.load(this)
        val root = FrameLayout(this).apply { setBackgroundColor(0x40000000) }
        root.setOnClickListener { finish() }
        sheet = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(0xFF1C1C1E.toInt()); val r = dp(30f)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            isClickable = true
        }
        val full = getSharedPreferences("kb", Context.MODE_PRIVATE).getBoolean("scan_full", false)
        val sh = if (full) ViewGroup.LayoutParams.MATCH_PARENT
            else intent.getIntExtra("h", 0).let { if (it > dp(200f)) it else (resources.displayMetrics.heightPixels * 0.5f).toInt() }
        root.addView(sheet, FrameLayout.LayoutParams(-1, sh, Gravity.BOTTOM))

        holder = FrameLayout(this)
        holder.clipToOutline = true
        holder.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, -dp(40f).toInt(), v.width, v.height, dp(30f)) }
        }
        sheet.addView(holder, FrameLayout.LayoutParams(-1, -1))
        tv = TextureView(this)
        holder.addView(tv, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        holder.addView(Brackets(this), FrameLayout.LayoutParams(-1, -1))

        info = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER; maxLines = 2
            setPadding(dp(14f).toInt(), dp(8f).toInt(), dp(14f).toInt(), dp(8f).toInt())
            background = GradientDrawable().apply { setColor(0x99000000.toInt()); cornerRadius = dp(16f) }
            text = Lang.tr("Arahkan kamera ke teks atau barcode")
        }
        holder.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(26f).toInt(); leftMargin = dp(60f).toInt(); rightMargin = dp(60f).toInt() })

        // pegangan kecil di atas panel
        sheet.addView(View(this).apply {
            background = GradientDrawable().apply { setColor(0x66FFFFFF); cornerRadius = dp(3f) }
        }, FrameLayout.LayoutParams(dp(38f).toInt(), dp(5f).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8f).toInt() })

        val close = ImageView(this).apply {
            setImageBitmap(Sf.get(context, "chevron")); setColorFilter(Color.WHITE)
            setPadding(dp(11f).toInt(), dp(12f).toInt(), dp(11f).toInt(), dp(10f).toInt())
            background = GradientDrawable().apply { setColor(0x99000000.toInt()); shape = GradientDrawable.OVAL }
            setOnClickListener { finish() }
        }
        sheet.addView(close, FrameLayout.LayoutParams(dp(38f).toInt(), dp(38f).toInt(), Gravity.TOP or Gravity.END).apply { topMargin = dp(30f).toInt(); rightMargin = dp(22f).toInt() })

        val insert = TextView(this).apply {
            text = Lang.tr("Sisipkan"); setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER
            typeface = Fonts.medium(context)
            background = GradientDrawable().apply { setColor(0xFF0A84FF.toInt()); cornerRadius = dp(26f) }
            setOnClickListener { insertNow() }
        }
        sheet.addView(insert, FrameLayout.LayoutParams(dp(170f).toInt(), dp(48f).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(13f).toInt() })
        torchBtn = ImageView(this).apply {
            setImageBitmap(Sf.get(context, "torchoff")); setColorFilter(Color.WHITE)
            val p = dp(12f).toInt(); setPadding(p, p, p, p)
            background = GradientDrawable().apply { setColor(0x99000000.toInt()); shape = GradientDrawable.OVAL }
            setOnClickListener { toggleTorch() }
            visibility = View.GONE
        }
        sheet.addView(torchBtn, FrameLayout.LayoutParams(dp(48f).toInt(), dp(48f).toInt(), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(13f).toInt(); leftMargin = dp(22f).toInt() })
        setContentView(root)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
    }

    private class Brackets(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFD60A.toInt(); strokeCap = Paint.Cap.ROUND }
        override fun onDraw(cv: Canvas) {
            val d = resources.displayMetrics.density
            p.strokeWidth = 3f * d
            val m = 22f * d; val l = 26f * d; val w = width.toFloat(); val h = height.toFloat()
            cv.drawLine(m, m + l, m, m, p); cv.drawLine(m, m, m + l, m, p)
            cv.drawLine(w - m - l, m, w - m, m, p); cv.drawLine(w - m, m, w - m, m + l, p)
            cv.drawLine(m, h - m - l, m, h - m, p); cv.drawLine(m, h - m, m + l, h - m, p)
            cv.drawLine(w - m - l, h - m, w - m, h - m, p); cv.drawLine(w - m, h - m, w - m, h - m - l, p)
        }
    }

    private fun insertNow() {
        val t = latest.trim()
        if (t.isEmpty()) { Toast.makeText(this, Lang.tr("Belum ada teks terdeteksi"), Toast.LENGTH_SHORT).show(); return }
        ScanBridge.put(t)
        finish()
    }

    override fun onResume() {
        super.onResume()
        closed = false
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 7)
            return
        }
        startWhenReady()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) startWhenReady()
        else { Toast.makeText(this, Lang.tr("Izin kamera diperlukan untuk memindai teks dan barcode"), Toast.LENGTH_LONG).show(); finish() }
    }

    private fun startWhenReady() {
        if (tv.isAvailable) openCamera() else tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { openCamera() }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
        }
    }

    private fun pickSize(sizes: Array<Size>, maxW: Int): Size {
        val ok = sizes.filter { abs(it.width * 3 - it.height * 4) < 8 && it.width <= maxW }
        return ok.maxByOrNull { it.width } ?: sizes.filter { it.width <= maxW }.maxByOrNull { it.width } ?: sizes[0]
    }

    private fun openCamera() {
        try {
            val mgr = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = mgr.cameraIdList.firstOrNull { mgr.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
                ?: mgr.cameraIdList.first()
            val ch = mgr.getCameraCharacteristics(id)
            sensor = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            runOnUiThread { torchBtn.visibility = if (hasFlash) View.VISIBLE else View.GONE }
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
            preview = pickSize(map.getOutputSizes(SurfaceTexture::class.java), 1920)
            val ana = pickSize(map.getOutputSizes(ImageFormat.YUV_420_888), 1600)
            fitPreview()
            reader = ImageReader.newInstance(ana.width, ana.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ r -> analyze(r) }, bg)
            }
            @Suppress("MissingPermission")
            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { cam = d; if (closed) closeCamera() else startSession(d) }
                override fun onDisconnected(d: CameraDevice) { d.close(); cam = null }
                override fun onError(d: CameraDevice, e: Int) { d.close(); cam = null }
            }, bg)
        } catch (e: Exception) {
            Toast.makeText(this, Lang.tr("Kamera tidak bisa dibuka"), Toast.LENGTH_LONG).show(); finish()
        }
    }

    /** Pratinjau dalam potret: buffer kamera landscape ditampilkan dengan lebar/tinggi tertukar. */
    private fun fitPreview() {
        runOnUiThread {
            val aw = holder.width; val ah = holder.height
            if (aw == 0 || ah == 0) { holder.post { fitPreview() }; return@runOnUiThread }
            val ratio = preview.width.toFloat() / preview.height // tinggi/lebar di layar potret
            var w = aw; var h = (aw * ratio).toInt()
            if (h < ah) { h = ah; w = (ah / ratio).toInt() } // isi penuh (potong tepi)
            tv.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        }
    }

    private fun startSession(d: CameraDevice) {
        try {
            val st = tv.surfaceTexture ?: return
            st.setDefaultBufferSize(preview.width, preview.height)
            val ps = Surface(st); val rs = reader?.surface ?: return
            val rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(ps); addTarget(rs)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                if (hasFlash) set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            }
            reqBuilder = rb
            d.createCaptureSession(listOf(ps, rs), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (closed) { s.close(); return }
                    session = s
                    try { s.setRepeatingRequest(rb.build(), null, bg) } catch (_: Exception) {}
                }
                override fun onConfigureFailed(s: CameraCaptureSession) {}
            }, bg)
        } catch (_: Exception) {}
    }

    /** Senter menyala/mati selama pemindaian. */
    private fun toggleTorch() {
        if (!hasFlash) return
        torch = !torch
        reqBuilder?.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        try { reqBuilder?.let { session?.setRepeatingRequest(it.build(), null, bg) } } catch (_: Exception) {}
        torchBtn.setImageBitmap(Sf.get(this, if (torch) "torchon" else "torchoff"))
        torchBtn.setColorFilter(if (torch) 0xFFFFD60A.toInt() else Color.WHITE)
    }

    private fun analyze(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        val now = System.currentTimeMillis()
        if (busy || closed || now - lastRun < 700) { img.close(); return }
        busy = true; lastRun = now
        try {
            val deg = when (windowManager.defaultDisplay.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
            val rot = (sensor - deg + 360) % 360
            val input = InputImage.fromMediaImage(img, rot)
            val tText = recognizer.process(input)
            val tCode = barcodes.process(input)
            tText.addOnSuccessListener { t -> latestText = t.text; showResult() }
            tCode.addOnSuccessListener { list ->
                latestCode = list.mapNotNull { it.rawValue ?: it.displayValue }.filter { it.isNotBlank() }.distinct().joinToString("\n")
                showResult()
            }
            Tasks.whenAllComplete(tText, tCode).addOnCompleteListener { img.close(); busy = false }
        } catch (_: Exception) { img.close(); busy = false }
    }

    private fun showResult() {
        runOnUiThread {
            val l = latest
            val isCode = latestCode.isNotBlank()
            info.text = if (l.isBlank()) Lang.tr("Arahkan kamera ke teks atau barcode")
            else (if (isCode) Lang.tr("Barcode") + ": " else "") + l.trim().replace('\n', ' ').let { if (it.length > 70) it.take(70) + "…" else it }
        }
    }

    private fun closeCamera() {
        try { session?.close() } catch (_: Exception) {}
        try { cam?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        session = null; cam = null; reader = null
    }

    override fun onPause() { closed = true; closeCamera(); super.onPause() }

    override fun onDestroy() {
        closed = true
        try { recognizer.close() } catch (_: Exception) {}
        try { barcodes.close() } catch (_: Exception) {}
        thread.quitSafely()
        super.onDestroy()
    }

    override fun finish() { super.finish(); overridePendingTransition(0, android.R.anim.fade_out) }
}
