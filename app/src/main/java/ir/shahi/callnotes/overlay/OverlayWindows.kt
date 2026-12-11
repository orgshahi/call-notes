package ir.shahi.callnotes.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import ir.shahi.callnotes.R
import ir.shahi.callnotes.ui.theme.CallNotesTheme

/**
 * Small windows drawn over other apps («نمایش روی برنامه‌های دیگر»): the caller card while a
 * call rings or dials, and the optional quick-note window after a call. Everything runs on the
 * main thread. While a window is open, [OverlayService] keeps the process alive.
 */
object OverlayWindows {

    enum class Slot { CALLER_CARD, QUICK_NOTE }

    private class Open(val view: ComposeView, val owner: OverlayOwner)

    private val open = mutableMapOf<Slot, Open>()
    private val main = Handler(Looper.getMainLooper())

    fun canDraw(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isOpen(slot: Slot): Boolean = open.containsKey(slot)

    /**
     * Shows [content] in [slot], replacing what was there. [focusable] windows take the keyboard
     * (the quick note); others let every touch outside them through (the caller card).
     */
    fun show(context: Context, slot: Slot, focusable: Boolean, content: @Composable (OverlayControls) -> Unit) {
        val app = context.applicationContext
        main.post {
            if (!canDraw(app)) return@post
            removeNow(app, slot)
            val wm = app.getSystemService(WindowManager::class.java)
            val owner = OverlayOwner()
            val view = ComposeView(app)
            view.setViewTreeLifecycleOwner(owner)
            view.setViewTreeSavedStateRegistryOwner(owner)
            view.setViewTreeViewModelStoreOwner(owner)
            lateinit var params: WindowManager.LayoutParams
            val controls = OverlayControls(
                close = { remove(app, slot) },
                dragBy = { dy ->
                    params.y = (params.y + dy.toInt()).coerceAtLeast(0)
                    runCatching { wm.updateViewLayout(view, params) }
                },
            )
            view.setContent { CallNotesTheme { content(controls) } }
            params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                (if (focusable) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = if (slot == Slot.CALLER_CARD) dp(app, 56) else dp(app, 96)
                if (focusable) softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
            try {
                owner.start()
                wm.addView(view, params)
                open[slot] = Open(view, owner)
                OverlayService.start(app)
            } catch (e: Exception) {
                owner.stop()
            }
        }
    }

    fun remove(context: Context, slot: Slot) {
        val app = context.applicationContext
        main.post { removeNow(app, slot) }
    }

    private fun removeNow(app: Context, slot: Slot) {
        val o = open.remove(slot) ?: return
        runCatching { app.getSystemService(WindowManager::class.java).removeView(o.view) }
        o.owner.stop()
        if (open.isEmpty()) OverlayService.stop(app)
    }

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
}

/** What a floating window's content can do with its window. */
class OverlayControls(val close: () -> Unit, val dragBy: (Float) -> Unit)

/** Lifecycle, saved state and view models for a Compose view that lives outside any activity. */
private class OverlayOwner : SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start() {
        savedState.performAttach()
        savedState.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/**
 * Keeps the app alive while a floating window is open (Android may otherwise stop the process
 * in the middle of a call). Shows a quiet, low-priority notification, as Android requires.
 */
class OverlayService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "پنجرهٔ شناور", NotificationManager.IMPORTANCE_MIN).apply {
                description = "فقط تا وقتی کارت تماس یا پنجرهٔ یادداشت باز است"
                setShowBadge(false)
            }
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle("CallMind")
            .setContentText("پنجرهٔ شناور باز است")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        val ok = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        }.isSuccess
        if (!ok) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "overlay"
        private const val NOTIFICATION_ID = 1_999_999_990

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, OverlayService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, OverlayService::class.java)) }
        }
    }
}
