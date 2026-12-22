package com.feng.ioskeyboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Blur sungguhan untuk HP tanpa blur jendela (opsional, dinyalakan pengguna). Layar direkam sebagai gambar SANGAT kecil
 * (1/10 ukuran) hanya selama keyboard tersembunyi; saat keyboard muncul, gambar terakhir diburamkan dan dipakai sebagai latar.
 * Gambar hanya disimpan di memori, tidak ditulis ke penyimpanan dan tidak dikirim ke mana pun.
 */
class BlurCaptureService : Service() {
    companion object {
        @Volatile var running = false
        @Volatile var kbShown = false
        @Volatile var hiddenAt = 0L
        @Volatile var frame: Bitmap? = null
        const val ACT_STOP = "com.feng.ioskeyboard.BLUR_STOP"
        private const val EX_CODE = "code"
        private const val EX_DATA = "data"
        private const val CH = "blur_capture"
        private const val NID = 4107

        fun start(c: Context, code: Int, data: Intent) {
            val i = Intent(c, BlurCaptureService::class.java).putExtra(EX_CODE, code).putExtra(EX_DATA, data)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        fun stop(c: Context) { c.stopService(Intent(c, BlurCaptureService::class.java)) }
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastAt = 0L

    override fun onBind(i: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACT_STOP) { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (running) return START_NOT_STICKY
        val code = intent?.getIntExtra(EX_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EX_DATA, Intent::class.java)
            else intent?.getParcelableExtra(EX_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try { begin(code, data) } catch (_: Exception) { stopSelf() }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, Lang.tr("Blur latar keyboard"), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, BlurCaptureService::class.java).setAction(ACT_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CH) else Notification.Builder(this)
        b.setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(Lang.tr("Blur latar keyboard aktif"))
            .setContentText(Lang.tr("Layar diambil sebagai gambar kecil hanya untuk memburamkan latar keyboard. Tidak disimpan."))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, Lang.tr("Matikan"), stop).build())
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(NID, n)
    }

    @Suppress("DEPRECATION")
    private fun begin(code: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(code, data)
        if (mp == null) { stopSelf(); return }
        projection = mp
        val t = HandlerThread("kb-blur").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        mp.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, h)
        val dm = DisplayMetrics()
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = maxOf(24, dm.widthPixels / 10); val hh = maxOf(24, dm.heightPixels / 10)
        val r = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ rd -> onFrame(rd, w, hh) }, h)
        display = mp.createVirtualDisplay("kb-blur", w, hh, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, h)
        running = true
    }

    private fun onFrame(r: ImageReader, w: Int, h: Int) {
        val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val now = SystemClock.uptimeMillis()
            // jangan ambil gambar saat keyboard tampil atau baru saja turun (animasi), dan batasi laju
            if (kbShown || now - hiddenAt < 600L || now - lastAt < 100L) return
            lastAt = now
            val pl = img.planes[0]
            val bw = pl.rowStride / pl.pixelStride
            val bmp = Bitmap.createBitmap(bw, h, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(pl.buffer)
            frame = if (bw != w) Bitmap.createBitmap(bmp, 0, 0, w, h) else bmp
        } catch (_: Exception) {
        } finally { img.close() }
    }

    override fun onDestroy() {
        running = false; frame = null
        try { display?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { thread?.quitSafely() } catch (_: Exception) {}
        super.onDestroy()
    }
}
