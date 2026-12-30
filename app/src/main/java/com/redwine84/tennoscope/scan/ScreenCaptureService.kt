package com.redwine84.tennoscope.scan

import android.app.*
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.redwine84.tennoscope.data.TennoDatabase
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.max

class ScreenCaptureService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var ocr: OcrMatcher? = null
    @Volatile private var dictionary: List<String> = RewardScanDictionary.items
    private var scanBatch: ScanBatch? = null
    private var lastScanAt = 0L
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensity = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(41, NotificationCompat.Builder(this, "tenno_capture")
            .setContentTitle("Tenno Scope").setContentText("Scanning reward text from the shared screen")
            .setSmallIcon(android.R.drawable.ic_menu_search).setOngoing(true).build())
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java)
            else @Suppress("DEPRECATION") intent?.getParcelableExtra("data")
        if (resultCode != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY }
        val dao = TennoDatabase.get(this@ScreenCaptureService).dao()
        scanBatch = ScanBatch(dao)
        serviceScope.launch {
            val catalogNames = runCatching { WarframePrimeCatalog.load(this@ScreenCaptureService).scanNames }.getOrDefault(emptyList())
            dictionary = (catalogNames + RewardScanDictionary.items + dao.allOwned().map { it.name }).distinct()
        }
        startProjection(resultCode, data)
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        val metrics = resources.displayMetrics
        val width = max(1, metrics.widthPixels)
        val height = max(1, metrics.heightPixels)
        val density = metrics.densityDpi
        captureWidth = width
        captureHeight = height
        captureDensity = density
        worker = HandlerThread("tenno-projection-ocr").also { it.start() }
        val handler = Handler(worker!!.looper)
        reader = createReader(width, height, handler)
        ocr = OcrMatcher()
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        display = projection?.createVirtualDisplay(
            "TennoScopeRewardCapture", width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, handler
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        resizeCaptureSurface()
    }

    private fun createReader(width: Int, height: Int, handler: Handler): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).also { imageReader ->
            imageReader.setOnImageAvailableListener({ source -> analyzeLatest(source) }, handler)
        }

    private fun resizeCaptureSurface() {
        val activeDisplay = display ?: return
        val activeWorker = worker ?: return
        val metrics = resources.displayMetrics
        val width = max(1, metrics.widthPixels)
        val height = max(1, metrics.heightPixels)
        val density = metrics.densityDpi
        if (width == captureWidth && height == captureHeight && density == captureDensity) return
        val handler = Handler(activeWorker.looper)
        val replacement = runCatching { createReader(width, height, handler) }.getOrNull() ?: return
        runCatching {
            activeDisplay.resize(width, height, density)
            activeDisplay.setSurface(replacement.surface)
        }.onFailure {
            replacement.setOnImageAvailableListener(null, null)
            replacement.close()
            return
        }
        val previous = reader
        reader = replacement
        captureWidth = width
        captureHeight = height
        captureDensity = density
        lastScanAt = 0L
        previous?.setOnImageAvailableListener(null, null)
        previous?.close()
    }
    private fun analyzeLatest(source: ImageReader) {
        val image = try { source.acquireLatestImage() } catch (_: Exception) { null } ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastScanAt < 850L) { image.close(); return }
        lastScanAt = now
        val bitmap = imageToBitmap(image)
        val hash = bitmap?.let { sampleHash(it) } ?: 0
        image.close()
        if (bitmap == null) return
        ocr?.scan(bitmap, dictionary) { matches ->
            if (matches.isNotEmpty()) serviceScope.launch {
                val batch = scanBatch?.stage(matches, frameHash = hash.toString()).orEmpty()
                if (batch.isNotBlank()) {
                    RelicRewardPublisher.publish(this@ScreenCaptureService, matches)
                    ScanBatchEventBus.publish(batch)
                }
            }
            bitmap.recycle()
        } ?: bitmap.recycle()
    }

    private fun imageToBitmap(image: Image): Bitmap? = try {
        val plane = image.planes.first()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        val buffer = plane.buffer
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        if (paddedWidth == image.width) padded else {
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            padded.recycle()
            cropped
        }
    } catch (_: Exception) { null }

    private fun sampleHash(bitmap: Bitmap): Int {
        var hash = 1
        val stepX = max(1, bitmap.width / 32)
        val stepY = max(1, bitmap.height / 32)
        for (y in 0 until bitmap.height step stepY) for (x in 0 until bitmap.width step stepX) hash = 31 * hash + bitmap.getPixel(x, y)
        return hash
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("tenno_capture", "Relic scanning", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onDestroy() {
        display?.release(); display = null
        reader?.setOnImageAvailableListener(null, null); reader?.close(); reader = null
        projection?.stop(); projection = null
        ocr?.close(); ocr = null
        worker?.quitSafely(); worker = null
        serviceScope.cancel()
        super.onDestroy()
    }
}

object RewardScanDictionary {
    val items = listOf(
        "Ash Prime Neuroptics", "Ash Prime Systems", "Ash Prime Chassis", "Ash Prime Blueprint",
        "Volt Prime Systems", "Volt Prime Chassis", "Volt Prime Neuroptics", "Volt Prime Blueprint",
        "Braton Prime Barrel", "Braton Prime Receiver", "Forma Blueprint", "Orokin Cell",
        "Paris Prime String", "Soma Prime Barrel", "Rhino Prime Blueprint", "Nekros Prime Systems",
        "Frost Prime Chassis", "Ember Prime Neuroptics", "Saryn Prime Systems", "Wukong Prime Blueprint"
    )
}
