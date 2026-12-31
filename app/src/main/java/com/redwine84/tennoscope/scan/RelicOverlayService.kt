package com.redwine84.tennoscope.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.core.app.NotificationCompat

class RelicOverlayService : Service(), LifecycleOwner {
    companion object {
        const val ACTION_LOCK = "com.redwine84.tennoscope.overlay.LOCK"
        const val ACTION_UNLOCK = "com.redwine84.tennoscope.overlay.UNLOCK"
        const val ACTION_STOP = "com.redwine84.tennoscope.overlay.STOP"
        private const val CHANNEL = "relic_overlay"
        private const val NOTIFICATION_ID = 42
    }
    private val registry by lazy { LifecycleRegistry(this) }
    override val lifecycle: Lifecycle get() = registry
    private var windowManager: WindowManager? = null
    private var overlay: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var locked by mutableStateOf(true)
    private val prefs by lazy { getSharedPreferences("relic_overlay", Context.MODE_PRIVATE) }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        createChannel()
        startForeground(NOTIFICATION_ID, notification())
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_UNLOCK -> updateLocked(false)
            ACTION_LOCK -> updateLocked(true)
        }
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        if (overlay == null) attachOverlay()
        return START_NOT_STICKY
    }

    private fun attachOverlay() {
        val view = ComposeView(this)
        view.setViewTreeLifecycleOwner(this)
        overlay = view
        locked = true
        prefs.edit().putBoolean("locked", true).apply()
        val density = resources.displayMetrics.density
        val displayWidth = resources.displayMetrics.widthPixels
        val displayHeight = resources.displayMetrics.heightPixels
        params = WindowManager.LayoutParams(
            (320 * density).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, baseFlags(), PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 24).coerceIn(0, (displayWidth - (320 * density).toInt()).coerceAtLeast(0))
            y = prefs.getInt("y", 180).coerceIn(0, (displayHeight - (200 * density).toInt()).coerceAtLeast(0))
        }
        view.setContent {
            val slots by RelicRewardStore.slots.collectAsState()
            val scale = remember { mutableFloatStateOf(prefs.getFloat("scale", 1f).coerceIn(.75f, 1.5f)) }
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(
                    Modifier.width(300.dp * scale.floatValue).background(MaterialTheme.colorScheme.surface.copy(alpha = .94f), RoundedCornerShape(14.dp))
                        .pointerInput(locked) {
                            if (!locked) detectDragGestures { change, drag ->
                                change.consume()
                                params?.let { p ->
                                    p.x += drag.x.toInt(); p.y += drag.y.toInt()
                                    windowManager?.updateViewLayout(view, p)
                                    prefs.edit().putInt("x", p.x).putInt("y", p.y).apply()
                                }
                            }
                        }.padding(10.dp * scale.floatValue)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("RELIC REWARDS", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { updateLocked(!locked) }) { Text(if (locked) "Locked" else "Lock") }
                    }
                    if (slots.isEmpty()) Text("Waiting for scanner rewards", style = MaterialTheme.typography.bodySmall)
                    slots.take(4).forEachIndexed { index, slot ->
                        HorizontalDivider()
                        Column(Modifier.padding(vertical = 5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${index + 1}. ${slot.itemName}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(slot.highlight.name.replace('_', ' '), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            Text("Owned ${slot.ownedCount}  •  ${if (slot.ducatValue > 0) slot.ducatValue.toString() else "—"} Ducats  •  ${slot.marketPlatinum?.let { it.toString() + "p" } ?: "Market n/a"}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (!locked) {
                        Text("Overlay size", style = MaterialTheme.typography.labelSmall)
                        Slider(value = scale.floatValue, onValueChange = {
                            scale.floatValue = it
                            prefs.edit().putFloat("scale", it).apply()
                            params?.let { windowParams ->
                                windowParams.width = (320 * density * it).toInt()
                                runCatching { windowManager?.updateViewLayout(view, windowParams) }
                            }
                        }, valueRange = .75f..1.5f)
                    }
                }
            }
        }
        windowManager?.addView(view, params)
    }

    private fun baseFlags(): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (locked) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return flags
    }
    private fun updateLocked(value: Boolean) {
        locked = value
        prefs.edit().putBoolean("locked", value).apply()
        params?.let { p -> p.flags = baseFlags(); try { windowManager?.updateViewLayout(overlay, p) } catch (_: Exception) { } }
    }
    private fun removeOverlay() {
        overlay?.let { try { windowManager?.removeViewImmediate(it) } catch (_: Exception) { } }
        overlay = null; params = null
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        removeOverlay()
        if (Settings.canDrawOverlays(this)) attachOverlay()
    }
    override fun onDestroy() {
        removeOverlay()
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Relic reward overlay", NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("Tenno Scope overlay")
        .setContentText("Four-slot relic reward overlay is active").setOngoing(true).build()
}

object RelicOverlayController {
    fun hasPermission(context: Context): Boolean = Settings.canDrawOverlays(context)
    fun start(context: Context): Boolean {
        if (!hasPermission(context)) return false
        val intent = Intent(context, RelicOverlayService::class.java)
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        return true
    }
    fun lock(context: Context, locked: Boolean) {
        val intent = Intent(context, RelicOverlayService::class.java).setAction(if (locked) RelicOverlayService.ACTION_LOCK else RelicOverlayService.ACTION_UNLOCK)
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
    }
    fun stop(context: Context) { context.startService(Intent(context, RelicOverlayService::class.java).setAction(RelicOverlayService.ACTION_STOP)) }
}
