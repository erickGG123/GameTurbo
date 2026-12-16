package com.gameturbo.app

import android.animation.ValueAnimator
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Choreographer
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayController(private val service: Context) {

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val themedContext = ContextThemeWrapper(service, R.style.Theme_GameTurbo)
    private val inflater = LayoutInflater.from(themedContext)

    private var bubbleView: View? = null
    private var menuView: View? = null
    private var fpsView: TextView? = null

    private var menuVisible = false
    private var fpsEnabled = Prefs.isFpsEnabled(service)
    private var bubbleSizeDp = Prefs.getBubbleSizeDp(service).coerceIn(36, 96)

    private val hzMeter = ScreenHzMeter(service) { hz ->
        fpsView?.post { fpsView?.text = "$hz Hz" }
    }

    fun show() {
        if (bubbleView == null) createBubble()
        if (fpsEnabled && fpsView == null) showFps()
    }

    fun hide() {
        hideMenu()
        hideFps()
        removeViewSafe(bubbleView)
        bubbleView = null
        menuVisible = false
    }

    fun destroy() { hide() }

    fun setCurrentGame(pkg: String) { /* not needed in Hz-only mode */ }

    private fun createBubble() {
        val sizePx = dp(bubbleSizeDp)
        val bubble = FrameLayout(themedContext).apply {
            background = themedContext.getDrawable(R.drawable.bg_fab_game)
            elevation = dp(6).toFloat()
        }
        val icon = ImageView(themedContext).apply {
            setImageResource(R.drawable.ic_rocket)
            setColorFilter(0xFF0B0F14.toInt())
            val pad = max(dp(8), (sizePx * 0.24f).roundToInt())
            setPadding(pad, pad, pad, pad)
        }
        bubble.addView(icon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val params = overlayParams(
            width = sizePx,
            height = sizePx,
            gravity = Gravity.TOP or Gravity.START
        ).apply {
            x = dp(8)
            y = dp(180)
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        val touchSlop = dp(6)

        bubble.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
                    if (dragging) {
                        val dm = service.resources.displayMetrics
                        params.x = min(max(0, startX + dx), dm.widthPixels - sizePx)
                        params.y = min(max(0, startY + dy), dm.heightPixels - sizePx)
                        updateViewSafe(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        v.performClick()
                        toggleMenu()
                    } else {
                        snapToEdge(bubble, params, sizePx)
                    }
                    true
                }
                else -> false
            }
        }
        bubble.setOnClickListener { }

        try {
            wm.addView(bubble, params)
            bubbleView = bubble
        } catch (e: Throwable) {
            bubbleView = null
            Toast.makeText(service, "Erro ao criar overlay: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun recreateBubbleKeepPosition() {
        val old = bubbleView
        val lp = old?.layoutParams as? WindowManager.LayoutParams
        val x = lp?.x ?: dp(8)
        val y = lp?.y ?: dp(180)
        removeViewSafe(old)
        bubbleView = null
        createBubble()
        val v = bubbleView ?: return
        val newLp = v.layoutParams as? WindowManager.LayoutParams ?: return
        newLp.x = x
        newLp.y = y
        updateViewSafe(v, newLp)
    }

    private fun adjustBubbleSize(deltaDp: Int) {
        val newSize = (bubbleSizeDp + deltaDp).coerceIn(36, 96)
        if (newSize == bubbleSizeDp) return
        bubbleSizeDp = newSize
        Prefs.setBubbleSizeDp(service, bubbleSizeDp)
        if (bubbleView != null) recreateBubbleKeepPosition()
    }

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams, sizePx: Int) {
        val dm = service.resources.displayMetrics
        val middle = dm.widthPixels / 2
        val targetX = if (params.x + sizePx / 2 < middle) dp(4) else dm.widthPixels - sizePx - dp(4)
        val animator = ValueAnimator.ofInt(params.x, targetX)
        animator.duration = 150
        animator.addUpdateListener {
            params.x = it.animatedValue as Int
            updateViewSafe(view, params)
        }
        animator.start()
    }

    private fun toggleMenu() { if (menuVisible) hideMenu() else showMenu() }

    private fun showMenu() {
        if (menuView != null) return
        val view = inflater.inflate(R.layout.overlay_menu, null)

        val btnClose = view.findViewById<TextView>(R.id.btnCloseMenu)
        val switchDnd = view.findViewById<Switch>(R.id.switchDnd)
        val switchFps = view.findViewById<Switch>(R.id.switchFps)
        val btnSizeDown = view.findViewById<Button>(R.id.btnSizeDown)
        val btnSizeUp = view.findViewById<Button>(R.id.btnSizeUp)
        val seekVolume = view.findViewById<SeekBar>(R.id.seekVolume)
        val tvVolumeLabel = view.findViewById<TextView>(R.id.tvVolumeLabel)
        val seekBrightness = view.findViewById<SeekBar>(R.id.seekBrightness)
        val tvBrightnessLabel = view.findViewById<TextView>(R.id.tvBrightnessLabel)

        btnClose.setOnClickListener { hideMenu() }
        setupDndSwitch(switchDnd)
        setupFpsSwitch(switchFps)
        btnSizeDown.setOnClickListener { adjustBubbleSize(-6) }
        btnSizeUp.setOnClickListener { adjustBubbleSize(+6) }
        setupVolume(seekVolume, tvVolumeLabel)
        setupBrightness(seekBrightness, tvBrightnessLabel)

        val params = overlayParams(
            width = dp(260),
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            y = dp(80)
            // Focusable while menu is open so we can capture volume keys to resize the floating button.
            flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }

        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setOnKeyListener { _, keyCode, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                        adjustBubbleSize(+6)
                        Toast.makeText(service, "Tamanho do botão: ${bubbleSizeDp}dp", Toast.LENGTH_SHORT).show()
                        return@setOnKeyListener true
                    }
                    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        adjustBubbleSize(-6)
                        Toast.makeText(service, "Tamanho do botão: ${bubbleSizeDp}dp", Toast.LENGTH_SHORT).show()
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }

        try {
            wm.addView(view, params)
            menuView = view
            menuVisible = true
            view.requestFocus()
        } catch (e: Throwable) {
            Toast.makeText(service, "Erro ao abrir menu: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun hideMenu() {
        removeViewSafe(menuView)
        menuView = null
        menuVisible = false
    }

    private fun setupDndSwitch(switchDnd: Switch) {
        val nm = service.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val granted = nm.isNotificationPolicyAccessGranted
        switchDnd.isChecked = granted && nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        switchDnd.setOnCheckedChangeListener { _, isChecked ->
            if (!nm.isNotificationPolicyAccessGranted) {
                switchDnd.isChecked = false
                Toast.makeText(service, service.getString(R.string.dnd_no_permission), Toast.LENGTH_LONG).show()
                openDndSettings()
                return@setOnCheckedChangeListener
            }
            try {
                nm.setInterruptionFilter(
                    if (isChecked) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    else NotificationManager.INTERRUPTION_FILTER_ALL
                )
            } catch (e: Throwable) {
                Toast.makeText(service, "Falha ao alterar DND: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }


    private fun setupFpsSwitch(switchFps: Switch) {
        switchFps.isChecked = fpsEnabled
        switchFps.setOnCheckedChangeListener { _, isChecked ->
            fpsEnabled = isChecked
            Prefs.setFpsEnabled(service, isChecked)
            if (isChecked) showFps() else hideFps()
        }
    }

    private fun showFps() {
        if (fpsView != null) return
        val tv = TextView(themedContext).apply {
            text = "-- Hz"
            setTextColor(0xFF00E676.toInt())
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = themedContext.getDrawable(R.drawable.bg_overlay_panel)
        }
        val params = overlayParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.TOP or Gravity.END
        ).apply {
            x = dp(8)
            y = dp(20)
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        try {
            wm.addView(tv, params)
            fpsView = tv
            hzMeter.start()
        } catch (e: Throwable) {
            fpsView = null
            Toast.makeText(service, "Erro ao mostrar contador: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideFps() {
        hzMeter.stop()
        removeViewSafe(fpsView)
        fpsView = null
    }

    private fun setupVolume(seek: SeekBar, label: TextView) {
        val audio = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        seek.max = maxVol
        seek.progress = current
        label.text = "${service.getString(R.string.menu_volume)} (${current}/${maxVol})"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0) } catch (_: Throwable) {}
                label.text = "${service.getString(R.string.menu_volume)} (${progress}/${maxVol})"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun setupBrightness(seek: SeekBar, label: TextView) {
        seek.max = 255
        val current = getCurrentBrightness()
        seek.progress = current
        label.text = "${service.getString(R.string.menu_brightness)} (${brightnessPercent(current)}%)"
        if (!Settings.System.canWrite(service)) {
            label.text = "${service.getString(R.string.menu_brightness)} (sem permissão)"
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (!Settings.System.canWrite(service)) {
                    Toast.makeText(service, service.getString(R.string.write_settings_needed), Toast.LENGTH_SHORT).show()
                    openWriteSettings()
                    return
                }
                val value = max(10, progress)
                try {
                    Settings.System.putInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
                } catch (e: Throwable) {
                    Toast.makeText(service, "Falha ao ajustar brilho: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                label.text = "${service.getString(R.string.menu_brightness)} (${brightnessPercent(value)}%)"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun getCurrentBrightness(): Int = try {
        Settings.System.getInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    } catch (_: Throwable) { 128 }

    private fun brightnessPercent(value: Int): Int = ((value.coerceIn(0, 255) / 255f) * 100).roundToInt()

    private fun openDndSettings() {
        try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            service.startActivity(intent)
        } catch (_: Throwable) {}
    }

    private fun openWriteSettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                data = android.net.Uri.parse("package:${service.packageName}")
            }
            service.startActivity(intent)
        } catch (_: Throwable) {}
    }

    private fun overlayParams(width: Int, height: Int, gravity: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { this.gravity = gravity }
    }

    private fun updateViewSafe(view: View, params: WindowManager.LayoutParams) {
        try { if (view.isAttachedToWindow) wm.updateViewLayout(view, params) } catch (_: Throwable) {}
    }

    private fun removeViewSafe(view: View?) {
        if (view == null) return
        try { wm.removeView(view) } catch (_: Throwable) {}
    }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).roundToInt()
}

/**
 * Mostra a taxa de atualização da tela (Hz) em tempo real.
 * Tenta Display.refreshRate; se indisponível/0, usa Choreographer como fallback.
 */
class ScreenHzMeter(private val context: Context, private val onHz: (Int) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
    private var running = false
    private var frames = 0
    private var lastFrameMs = 0L
    private var choreographerHz = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val nowMs = frameTimeNanos / 1_000_000L
            if (lastFrameMs == 0L) lastFrameMs = nowMs
            frames++
            val elapsed = nowMs - lastFrameMs
            if (elapsed >= 500L) {
                choreographerHz = ((frames * 1000f) / elapsed).roundToInt()
                frames = 0
                lastFrameMs = nowMs
            }
            choreographer.postFrameCallback(this)
        }
    }

    private val runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val displayHz = readRefreshRate()
            val value = when {
                displayHz > 0 -> displayHz
                choreographerHz > 0 -> choreographerHz
                else -> 0
            }
            onHz(value)
            handler.postDelayed(this, 500)
        }
    }

    private fun readRefreshRate(): Int {
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val display = @Suppress("DEPRECATION") wm.defaultDisplay
            val rate = display?.refreshRate ?: 0f
            val rounded = rate.roundToInt()
            if (rounded > 0) return rounded
            // Try mode refresh rate
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val modeRate = display?.mode?.refreshRate ?: 0f
                return modeRate.roundToInt()
            }
            0
        } catch (_: Throwable) {
            0
        }
    }

    fun start() {
        if (running) return
        running = true
        frames = 0
        lastFrameMs = 0L
        choreographerHz = 0
        choreographer.postFrameCallback(frameCallback)
        handler.post(runnable)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(runnable)
        choreographer.removeFrameCallback(frameCallback)
    }
}
