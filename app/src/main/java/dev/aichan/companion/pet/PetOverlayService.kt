package dev.aichan.companion.pet

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.core.app.ServiceCompat
import androidx.core.content.edit
import dev.aichan.companion.MainActivity
import dev.aichan.companion.R
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.state.CompanionState
import dev.aichan.companion.core.state.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

/** Draws the small version of her over other apps. */
class PetOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var ui: Context
    private lateinit var windows: WindowManager
    private var pet: FrameLayout? = null
    private lateinit var image: ImageView
    private lateinit var params: WindowManager.LayoutParams
    private var bubble: TextView? = null
    private var bubbleJob: Job? = null
    private var blinkJob: Job? = null
    private var snap: ValueAnimator? = null
    private var bob: ObjectAnimator? = null

    private var snapshot = CompanionBus.snapshot.value
    private var since = 0L
    private var shown = ""
    private var poses = emptySet<String>()
    private var greet = false
    private var edge = Edge.RIGHT
    private var yFraction = 0.6f
    private var dragging = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must come before any stopSelf after startForegroundService.
        val foreground = runCatching {
            ServiceCompat.startForeground(this, 1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        }.isSuccess
        running = foreground
        // The system restarts a sticky service with a null intent, perhaps while the app is open.
        val unwanted = PetController.appVisible || intent != null && (intent.action == ACTION_HIDE || !wanted)
        if (!foreground || unwanted || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (pet == null) show()
        // Sticky: she should come back after a low-memory kill; a refused restart stops cleanly above.
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        snap?.cancel()
        bob?.cancel()
        hideBubble()
        pet?.let { runCatching { windows.removeView(it) } }
        pet = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        snap?.cancel()
        hideBubble()
        pet?.post { dock() }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.pet_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val hide = PendingIntent.getService(
            this, 0, Intent(this, PetOverlayService::class.java).setAction(ACTION_HIDE), immutable,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pet_notification)
            .setContentTitle(getString(R.string.pet_notification))
            .setContentIntent(PendingIntent.getActivity(this, 0, MainActivity.openChatIntent(this), immutable))
            .addAction(Notification.Action.Builder(null, getString(R.string.pet_hide), hide).build())
            .setOngoing(true)
            .build()
    }

    private fun show() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        ui = if (Build.VERSION.SDK_INT >= 30) {
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            this
        }
        windows = ui.getSystemService(WindowManager::class.java)

        val prefs = PetController.prefs(this)
        edge = if (prefs.getBoolean("left", false)) Edge.LEFT else Edge.RIGHT
        yFraction = prefs.getFloat("y", 0.6f)
        val slot = "${LocalDate.now()} ${PoseMap.slot(LocalTime.now().hour)}"
        greet = prefs.getString("greeted", null) != slot
        prefs.edit { putString("greeted", slot) }

        image = ImageView(ui)
        val view = FrameLayout(ui).apply {
            setPadding(0, dp(BOB_DP), 0, 0)
            clipToPadding = false
            addView(image)
            contentDescription = getString(R.string.pet_description)
            setOnClickListener { startActivity(MainActivity.openChatIntent(this@PetOverlayService)) }
            setOnLongClickListener {
                PetController.stop(this@PetOverlayService)
                true
            }
        }
        drag(view)
        params = window(dp(PET_DP), dp(PET_DP), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        // Permission can be revoked between the check and here.
        if (runCatching { windows.addView(view, params) }.isFailure) {
            stopSelf()
            return
        }
        pet = view
        dock()

        bob = ObjectAnimator.ofFloat(image, View.TRANSLATION_Y, 0f, -dp(BOB_DP).toFloat()).apply {
            duration = 1600
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        since = SystemClock.elapsedRealtime()
        snapshot = CompanionBus.snapshot.value
        poses = PoseStore.poses(this, snapshot.characterId)
        scope.launch { CompanionBus.snapshot.collect(::onSnapshot) }
        scope.launch {
            while (true) {
                delay(1000)
                render()
            }
        }
    }

    private fun onSnapshot(new: Snapshot) {
        val old = snapshot
        snapshot = new
        if (new.state != old.state) {
            since = SystemClock.elapsedRealtime()
            greet = false
        }
        if (new.characterId != old.characterId) {
            poses = PoseStore.poses(this, new.characterId)
            shown = ""
        }
        if (new.lastLine != old.lastLine) say(new.lastLine)
        render()
    }

    private fun render() {
        val quiet = ((SystemClock.elapsedRealtime() - since) / 1000).toInt()
        val state = if (quiet >= SLEEP_AFTER) CompanionState.SLEEPING else snapshot.state
        val pose = PoseMap.pick(state, LocalTime.now().hour, quiet, edge.takeUnless { dragging }, poses, greet)
        if (pose == shown) return
        blinkJob?.cancel()
        draw(pose)
        // A blink is much shorter than the one-second tick.
        if (pose == "idle-blink") {
            blinkJob = scope.launch {
                delay(180)
                draw("idle")
            }
        }
    }

    private fun draw(pose: String) {
        val view = pet ?: return
        val height = dp(PET_DP - BOB_DP)
        val bitmap = PoseStore.load(this, snapshot.characterId, pose, dp(PET_DP), height) ?: return
        shown = pose
        image.setImageBitmap(bitmap)
        image.layoutParams = FrameLayout.LayoutParams(bitmap.width, bitmap.height)
        // The window is only as wide as the picture, so the edge poses sit flush and nothing else is blocked.
        params.width = bitmap.width
        if (!dragging && snap?.isRunning != true) params.x = area().dockedX(edge, params.width)
        windows.updateViewLayout(view, params)
    }

    private fun dock() {
        val view = pet ?: return
        val area = area()
        params.x = area.dockedX(edge, params.width)
        params.y = area.yAt(yFraction, params.height)
        windows.updateViewLayout(view, params)
    }

    @SuppressLint("ClickableViewAccessibility") // performClick and performLongClick are called below
    private fun drag(view: View) {
        val slop = ViewConfiguration.get(ui).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var longPressed = false
        val longPress = Runnable {
            longPressed = true
            view.performLongClick()
        }
        view.setOnTouchListener { _, event ->
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snap?.cancel()
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    longPressed = false
                    view.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && !longPressed && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        view.removeCallbacks(longPress)
                        hideBubble()
                        render()
                    }
                    if (dragging) {
                        val area = area()
                        params.x = area.clampX(startX + dx.roundToInt(), params.width)
                        params.y = area.clampY(startY + dy.roundToInt(), params.height)
                        windows.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.removeCallbacks(longPress)
                    if (dragging) {
                        release(view)
                    } else if (!longPressed && event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                    }
                }
            }
            true
        }
    }

    private fun release(view: View) {
        val area = area()
        edge = area.nearestEdge(params.x, params.width)
        yFraction = area.yFraction(params.y, params.height)
        PetController.prefs(this).edit {
            putBoolean("left", edge == Edge.LEFT)
            putFloat("y", yFraction)
        }
        dragging = false
        snap = ValueAnimator.ofInt(params.x, area.dockedX(edge, params.width)).apply {
            duration = 200
            addUpdateListener {
                params.x = it.animatedValue as Int
                if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
            }
            // The tick may have changed the pose, and so the width, while she was sliding.
            doOnEnd { dock() }
            start()
        }
    }

    private fun say(line: String) {
        hideBubble()
        if (line.isBlank() || pet == null || dragging) return
        val text = TextView(ui).apply {
            text = if (line.length > 120) line.take(120) + "…" else line
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(200)
            textSize = 14f
            setTextColor(getColor(android.R.color.black))
            setBackgroundResource(R.drawable.pet_bubble_bg)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        text.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val area = area()
        val at = window(
            text.measuredWidth,
            text.measuredHeight,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        )
        at.x = area.bubbleX(area.dockedX(edge, params.width), params.width, at.width)
        at.y = area.clampY(params.y, at.height)
        // Android 12+ only lets touches through a non-touchable overlay that is this see-through.
        if (Build.VERSION.SDK_INT >= 31) {
            at.alpha = getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        }
        if (runCatching { windows.addView(text, at) }.isFailure) return
        bubble = text
        bubbleJob = scope.launch {
            delay(5000)
            hideBubble()
        }
    }

    private fun hideBubble() {
        bubbleJob?.cancel()
        bubble?.let { runCatching { windows.removeView(it) } }
        bubble = null
    }

    /** Raw display coordinates: the window manager adds no insets of its own, [area] is the only limit. */
    private fun window(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    @Suppress("DEPRECATION", "DiscouragedApi") // the only way to ask on Android 10
    private fun area(): Area {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            val bounds = metrics.bounds
            return Area(insets.left, insets.top, bounds.width() - insets.right, bounds.height() - insets.bottom)
        }
        // shortcut: a left-hand navigation bar on Android 10 in landscape is not allowed for.
        val display = windows.defaultDisplay
        val size = Point().also(display::getSize)
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val bar = if (id != 0) resources.getDimensionPixelSize(id) else 0
        val cutout = display.cutout
        return Area(
            cutout?.safeInsetLeft ?: 0,
            maxOf(bar, cutout?.safeInsetTop ?: 0),
            size.x - (cutout?.safeInsetRight ?: 0),
            size.y - (cutout?.safeInsetBottom ?: 0),
        )
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val ACTION_HIDE = "dev.aichan.companion.pet.HIDE"
        private const val CHANNEL = "pet"
        private const val PET_DP = 112
        private const val BOB_DP = 4
        private const val SLEEP_AFTER = 10 * 60

        @Volatile
        internal var running = false

        @Volatile
        internal var wanted = false
    }
}
