package com.redwine84.tennoscope.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.ExperimentalGetImage
import androidx.annotation.OptIn as AndroidxOptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.redwine84.tennoscope.domain.ItemMatcher
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Composable
fun CameraScannerScreen(
    dictionary: List<String>,
    onMatches: (List<Pair<String, Double>>, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        denied = !allowed
    }
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("CAMERA SCAN", style = MaterialTheme.typography.titleLarge)
        Text("Point the rear camera at your console or PC monitor. Keep the reward names inside the guide.")
        if (!granted) {
            Card {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (denied) "Camera permission is needed to scan monitor text. You can still use MediaProjection or enter parts manually." else "Allow camera access")
                    Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text(if (denied) "Request camera permission again" else "Enable camera") }
                }
            }
        } else {
            CameraPreviewAnalyzer(context, dictionary, onMatches, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@AndroidxOptIn(markerClass = [ExperimentalGetImage::class])
@Composable
private fun CameraPreviewAnalyzer(
    context: Context,
    dictionary: List<String>,
    onMatches: (List<Pair<String, Double>>) -> Unit,
    modifier: Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var lastHash by remember { mutableIntStateOf(0) }
    var lastScanAt by remember { mutableLongStateOf(0L) }
    var exposure by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        onDispose { executor.shutdown(); recognizer.close() }
    }
    Box(modifier.heightIn(min = 360.dp).background(Color.Black, RoundedCornerShape(18.dp))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                    val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastScanAt < 900L) { proxy.close(); return@setAnalyzer }
                        lastScanAt = now
                        val image = proxy.image
                        if (image == null) { proxy.close(); return@setAnalyzer }
                        val frameHash = image.planes.firstOrNull()?.buffer?.let { buffer ->
                            var hash = 1
                            val limit = minOf(buffer.remaining(), 4096)
                            for (i in 0 until limit step 16) hash = 31 * hash + buffer.get(buffer.position() + i)
                            hash
                        } ?: 0
                        if (abs(frameHash - lastHash) < 2) { proxy.close(); return@setAnalyzer }
                        lastHash = frameHash
                        val input = InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees)
                        recognizer.process(input)
                            .addOnSuccessListener { result ->
                                val matches = result.textBlocks.flatMap { block -> block.lines }.mapNotNull { ItemMatcher.match(it.text, dictionary) }.distinctBy { it.first }
                                if (matches.isNotEmpty()) onMatches(matches, frameHash.toString())
                            }
                            .addOnCompleteListener { proxy.close() }
                    }
                    try {
                        provider.unbindAll()
                        camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                    } catch (_: Exception) { }
                }, ContextCompat.getMainExecutor(ctx))
                view
            }
        )
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * .78f
            val h = size.height * .34f
            val left = (size.width - w) / 2f
            val top = (size.height - h) / 2f
            drawRoundRect(Color(0xFFB7F36B), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(18f), style = Stroke(3f))
            drawRect(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, top + h), androidx.compose.ui.geometry.Size(size.width, size.height - top - h))
        }
        Text("REWARD TEXT AREA", Modifier.align(Alignment.TopCenter).padding(10.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xAA111318)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Focus / exposure", color = Color.White)
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { camera?.cameraControl?.setExposureCompensationIndex(--exposure) }) { Text("−", color = Color.White) }
            Text(exposure.toString(), color = Color.White)
            IconButton(onClick = { camera?.cameraControl?.setExposureCompensationIndex(++exposure) }) { Text("+", color = Color.White) }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> viewForFocus(ctx) { x, y, view ->
                val point = view.meteringPointFactory.createPoint(x, y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
            } }
        )
    }
}

private fun viewForFocus(context: Context, focus: (Float, Float, PreviewView) -> Unit): PreviewView =
    PreviewView(context).apply {
        alpha = 0f
        setOnTouchListener { _, event -> if (event.action == android.view.MotionEvent.ACTION_UP) focus(event.x, event.y, this); true }
    }
