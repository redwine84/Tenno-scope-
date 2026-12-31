package com.redwine84.tennoscope.scan

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn as AndroidxOptIn
import androidx.camera.core.Camera
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.redwine84.tennoscope.domain.ItemMatcher
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Composable
fun CameraScannerScreen(
    dictionary: List<String>,
    onMatches: (List<Pair<String, Double>>, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var granted by rememberSaveable { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var roiWidth by rememberSaveable { mutableFloatStateOf(.78f) }
    var roiHeight by rememberSaveable { mutableFloatStateOf(.34f) }
    var roiCenterX by rememberSaveable { mutableFloatStateOf(.5f) }
    var roiCenterY by rememberSaveable { mutableFloatStateOf(.5f) }
    var focusLocked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        granted = allowed
        denied = !allowed
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Column(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("CAMERA SCAN", style = MaterialTheme.typography.titleLarge)
        Text("Aim at the reward panel on a TV or monitor. Adjust the crop guide to exclude HUD text.", style = MaterialTheme.typography.bodySmall)
        if (!granted) {
            val activity = context as? Activity
            val rationale = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (denied) "Camera permission is needed for optical scanning. Screen capture and manual entry remain available." else "Camera access is used only while this scanner screen is open.")
                    if (denied && !rationale) {
                        Button(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }) { Text("Open app permission settings") }
                    } else {
                        Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text(if (denied) "Try camera permission again" else "Allow camera") }
                    }
                }
            }
        } else {
            CameraPreviewAnalyzer(
                context = context, dictionary = dictionary, onMatches = onMatches,
                roiWidth = roiWidth, roiHeight = roiHeight, roiCenterX = roiCenterX, roiCenterY = roiCenterY,
                focusLocked = focusLocked, modifier = Modifier.fillMaxWidth().weight(1f)
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Focus lock", style = MaterialTheme.typography.labelLarge)
                Switch(checked = focusLocked, onCheckedChange = { focusLocked = it })
                Text(if (focusLocked) "AF/AE held" else "Tap to focus", style = MaterialTheme.typography.bodySmall)
            }
            Text("ROI width ${(roiWidth * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(value = roiWidth, onValueChange = { roiWidth = it; roiCenterX = roiCenterX.coerceIn(it / 2f, 1f - it / 2f) }, valueRange = .35f..0.95f)
            Text("ROI height ${(roiHeight * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(value = roiHeight, onValueChange = { roiHeight = it; roiCenterY = roiCenterY.coerceIn(it / 2f, 1f - it / 2f) }, valueRange = .15f..0.8f)
            Text("ROI horizontal position ${(roiCenterX * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(value = roiCenterX, onValueChange = { roiCenterX = it }, valueRange = (roiWidth / 2f)..(1f - roiWidth / 2f))
            Text("ROI vertical position ${(roiCenterY * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
            Slider(value = roiCenterY, onValueChange = { roiCenterY = it }, valueRange = (roiHeight / 2f)..(1f - roiHeight / 2f))
        }
    }
}

@AndroidxOptIn(markerClass = [ExperimentalGetImage::class])
@Composable
private fun CameraPreviewAnalyzer(
    context: Context,
    dictionary: List<String>,
    onMatches: (List<Pair<String, Double>>, String) -> Unit,
    roiWidth: Float,
    roiHeight: Float,
    roiCenterX: Float,
    roiCenterY: Float,
    focusLocked: Boolean,
    modifier: Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val lastScanAt = remember { AtomicLong(0L) }
    val latestDictionary by rememberUpdatedState(dictionary)
    val latestOnMatches by rememberUpdatedState(onMatches)
    val latestRoiWidth by rememberUpdatedState(roiWidth)
    val latestRoiHeight by rememberUpdatedState(roiHeight)
    val latestRoiCenterX by rememberUpdatedState(roiCenterX)
    val latestRoiCenterY by rememberUpdatedState(roiCenterY)
    val latestFocusLocked by rememberUpdatedState(focusLocked)
    val latestCameraProvider by rememberUpdatedState(cameraProvider)
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraStarting by remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        onDispose {
            latestCameraProvider?.unbindAll()
            executor.shutdown()
            recognizer.close()
        }
    }
    LaunchedEffect(focusLocked, camera) {
        if (!focusLocked) camera?.cameraControl?.cancelFocusAndMetering()
    }
    Box(modifier.heightIn(min = 280.dp).background(Color.Black, RoundedCornerShape(18.dp))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener({
                    try {
                        val provider = providerFuture.get()
                        cameraProvider = provider
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(executor) { proxy ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastScanAt.get() < 900L) { proxy.close(); return@setAnalyzer }
                        lastScanAt.set(now)
                        val image = proxy.image
                        if (image == null) { proxy.close(); return@setAnalyzer }
                        val frameHash = image.planes.firstOrNull()?.buffer?.let { buffer ->
                            var hash = 1
                            val limit = minOf(buffer.remaining(), 4096)
                            for (i in 0 until limit step 16) hash = 31 * hash + buffer.get(buffer.position() + i)
                            hash
                        } ?: 0
                        val rotation = proxy.imageInfo.rotationDegrees
                        val imageWidth = if (rotation % 180 == 0) proxy.width else proxy.height
                        val imageHeight = if (rotation % 180 == 0) proxy.height else proxy.width
                        val input = InputImage.fromMediaImage(image, rotation)
                        recognizer.process(input)
                            .addOnSuccessListener { result ->
                                val width = latestRoiWidth
                                val height = latestRoiHeight
                                val left = (latestRoiCenterX - width / 2f).coerceIn(0f, 1f - width)
                                val top = (latestRoiCenterY - height / 2f).coerceIn(0f, 1f - height)
                                val matches = result.textBlocks.filter { block ->
                                    val bounds = block.boundingBox ?: return@filter false
                                    val x = bounds.centerX().toFloat() / imageWidth.coerceAtLeast(1)
                                    val y = bounds.centerY().toFloat() / imageHeight.coerceAtLeast(1)
                                    x in left..(left + width) && y in top..(top + height)
                                }.flatMap { block -> block.lines }
                                    .mapNotNull { ItemMatcher.match(it.text, latestDictionary) }
                                    .distinctBy { it.first }
                                if (matches.isNotEmpty()) latestOnMatches(matches, frameHash.toString())
                            }
                            .addOnCompleteListener { proxy.close() }
                    }
                        try {
                            provider.unbindAll()
                            camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                            cameraError = null
                            cameraStarting = false
                        } catch (error: Exception) {
                            cameraStarting = false
                            cameraError = "Camera could not start: " + (error.localizedMessage ?: error.javaClass.simpleName)
                        }
                    } catch (error: Exception) {
                        cameraStarting = false
                        cameraError = "Camera setup failed: " + (error.localizedMessage ?: error.javaClass.simpleName)
                    }
                }, ContextCompat.getMainExecutor(ctx))
                view
            }
        )
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> viewForFocus(ctx) { x, y, view ->
                val point = view.meteringPointFactory.createPoint(x, y)
                val builder = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                if (latestFocusLocked) builder.disableAutoCancel()
                else builder.setAutoCancelDuration(3, TimeUnit.SECONDS)
                camera?.cameraControl?.startFocusAndMetering(builder.build())
            } }
        )
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * latestRoiWidth
            val h = size.height * latestRoiHeight
            val left = ((latestRoiCenterX - latestRoiWidth / 2f).coerceIn(0f, 1f - latestRoiWidth)) * size.width
            val top = ((latestRoiCenterY - latestRoiHeight / 2f).coerceIn(0f, 1f - latestRoiHeight)) * size.height
            drawRoundRect(Color(0xFFB7F36B), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(18f), style = Stroke(3f))
            drawRect(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, top + h), androidx.compose.ui.geometry.Size(size.width, size.height - top - h))
        }
        Text("REWARD TEXT AREA • TAP TO FOCUS", Modifier.align(Alignment.TopCenter).padding(10.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
        if (cameraStarting && camera == null) {
            Surface(Modifier.align(Alignment.Center), color = Color(0xDD20242A), shape = RoundedCornerShape(12.dp)) {
                Text("Starting camera…", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = Color.White)
            }
        }
        cameraError?.let { message ->
            Surface(Modifier.align(Alignment.Center).padding(12.dp), color = Color(0xEE20242A), shape = RoundedCornerShape(12.dp)) {
                Text(message, Modifier.padding(14.dp), color = Color.White)
            }
        }
    }
}

private fun viewForFocus(context: Context, focus: (Float, Float, PreviewView) -> Unit): PreviewView =
    PreviewView(context).apply {
        alpha = 0.01f
        setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) focus(event.x, event.y, this)
            true
        }
    }
