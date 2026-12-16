package com.gameturbo.app

import android.animation.ValueAnimator
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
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
    private var fpsEnabled = false
    private var currentPackage: String? = null

    private val fpsMeter = ScreenHzMeter { hz ->
        fpsView?.post {
            fpsView?.text = "${hz} Hz"
        }
    }

    fun show() {
        if (bubbleView == null) {
            createBubble()
        }
    }

    fun hide() {
        hideMenu()
        hideFps()
        removeViewSafe(bubbleView)
        bubbleView = null
        menuVisible = false
    }

    fun destroy() {
        hide()
    }

    fun setCurrentGame(pkg: String) {
        currentPackage = pkg
    }

    private fun createBubble() {
        val size = dp(58)
        val bubble = FrameLayout(themedContext).apply {
            background = themedContext.getDrawable(R.drawable.bg_fab_game)
            elevation = dp(8).toFloat()
        }
        val icon = ImageView(themedContext).apply {
            setImageResource(R.drawable.ic_rocket)
            setColorFilter(0xFF0B0F14.toInt())
            val pad = dp(14)
            setPadding(pad, pad, pad, pad)
        }
        bubble.addView(icon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val params = overlayParams(
            width = size,
            height = size,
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
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val dm = service.resources.displayMetrics
                        params.x = min(max(0, startX + dx), dm.widthPixels - size)
                        params.y = min(max(0, startY + dy), dm.heightPixels - size)
                        updateViewSafe(v, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        v.performClick()
                        toggleMenu()
                    } else {
                        snapToEdge(v, params, size)
                    }
                    true
                }
                else -> false
            }
        }

        bubble.setOnClickListener { /* handled in touch */ }

        try {
            wm.addView(bubble, params)
            bubbleView = bubble
        } catch (e: Throwable) {
            bubbleView = null
            Toast.makeText(service, "Erro ao criar overlay: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams, size: Int) {
        val dm = service.resources.displayMetrics
        val middle = dm.widthPixels / 2
        val targetX = if (params.x + size / 2 < middle) dp(8) else dm.widthPixels - size - dp(8)
        val animator = ValueAnimator.ofInt(params.x, targetX)
        animator.duration = 180
        animator.addUpdateListener {
            params.x = it.animatedValue as Int
            updateViewSafe(view, params)
        }
        animator.start()
    }

    private fun toggleMenu() {
        if (menuVisible) hideMenu() else showMenu()
    }

    private fun showMenu() {
        if (menuView != null) return
        val view = inflater.inflate(R.layout.overlay_menu, null)

        val btnClose = view.findViewById<TextView>(R.id.btnCloseMenu)
        val switchDnd = view.findViewById<Switch>(R.id.switchDnd)
        val btnRam = view.findViewById<Button>(R.id.btnRamClean)
        val tvRam = view.findViewById<TextView>(R.id.tvRamResult)
        val switchFps = view.findViewById<Switch>(R.id.switchFps)
        val seekVolume = view.findViewById<SeekBar>(R.id.seekVolume)
        val tvVolumeLabel = view.findViewById<TextView>(R.id.tvVolumeLabel)
        val seekBrightness = view.findViewById<SeekBar>(R.id.seekBrightness)
        val tvBrightnessLabel = view.findViewById<TextView>(R.id.tvBrightnessLabel)

        btnClose.setOnClickListener { hideMenu() }

        setupDndSwitch(switchDnd)
        setupRamButton(btnRam, tvRam)
        setupFpsSwitch(switchFps)
        setupVolume(seekVolume, tvVolumeLabel)
        setupBrightness(seekBrightness, tvBrightnessLabel)

        val params = overlayParams(
            width = dp(320),
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.CENTER
        )
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        try {
            wm.addView(view, params)
            menuView = view
            menuVisible = true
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
        switchDnd.isChecked = granted && isDndEnabled(nm)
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
                Toast.makeText(
                    service,
                    if (isChecked) service.getString(R.string.dnd_on) else service.getString(R.string.dnd_off),
                    Toast.LENGTH_SHORT
                ).show()
            } catch (e: Throwable) {
                Toast.makeText(service, "Falha ao alterar DND: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun isDndEnabled(nm: NotificationManager): Boolean {
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    private fun setupRamButton(btn: Button, tv: TextView) {
        btn.setOnClickListener {
            val before = RamUtils.snapshot(service)
            RamUtils.performBestEffortCleanup(service)
            // Measure after a short delay to let system update memory info.
            btn.postDelayed({
                val after = RamUtils.snapshot(service)
                val beforeText = RamUtils.formatBytes(before.availBytes)
                val afterText = RamUtils.formatBytes(after.availBytes)
                val deltaMb = ((after.availBytes - before.availBytes) / (1024.0 * 1024.0)).roundToInt()
                val deltaText = when {
                    deltaMb > 0 -> "+${deltaMb} MB livres"
                    deltaMb < 0 -> "${deltaMb} MB (variação normal)"
                    else -> "sem mudança imediata"
                }
                tv.text = "Antes: $beforeText livre\nDepois: $afterText livre ($deltaText)\n\n${service.getString(R.string.ram_note)}"
            }, 600)
            tv.text = "Limpando cache do Game Turbo e solicitando otimização..."
        }
    }

    private fun setupFpsSwitch(switchFps: Switch) {
        switchFps.isChecked = fpsEnabled
        switchFps.setOnCheckedChangeListener { _, isChecked ->
            fpsEnabled = isChecked
            if (isChecked) showFps() else hideFps()
        }
    }

    private fun showFps() {
        if (fpsView != null) return
        val tv = TextView(themedContext).apply {
            text = "-- Hz"
            setTextColor(0xFF00E676.toInt())
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = themedContext.getDrawable(R.drawable.bg_overlay_panel)
        }
        val params = overlayParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            gravity = Gravity.TOP or Gravity.END
        ).apply {
            x = dp(12)
            y = dp(24)
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        try {
            wm.addView(tv, params)
            fpsView = tv
            fpsMeter.start()
        } catch (e: Throwable) {
            fpsView = null
            Toast.makeText(service, "Erro ao mostrar Hz: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideFps() {
        fpsMeter.stop()
        removeViewSafe(fpsView)
        fpsView = null
    }

    private fun setupVolume(seek: SeekBar, label: TextView) {
        val audio = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        seek.max = max
        seek.progress = current
        label.text = "${service.getString(R.string.menu_volume)} (${current}/${max})"

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                try {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                } catch (_: Throwable) {
                }
                label.text = "${service.getString(R.string.menu_volume)} (${progress}/${max})"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun setupBrightness(seek: SeekBar, label: TextView) {
        val canWrite = Settings.System.canWrite(service)
        seek.max = 255
        val current = getCurrentBrightness()
        seek.progress = current
        label.text = "${service.getString(R.string.menu_brightness)} (${brightnessPercent(current)}%)"

        if (!canWrite) {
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
                val value = max(10, progress) // avoid 0 which can make screen too dark
                try {
                    // Set manual mode if needed.
                    Settings.System.putInt(
                        service.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                    )
                    Settings.System.putInt(
                        service.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        value
                    )
                } catch (e: Throwable) {
                    Toast.makeText(service, "Falha ao ajustar brilho: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                label.text = "${service.getString(R.string.menu_brightness)} (${brightnessPercent(value)}%)"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun getCurrentBrightness(): Int {
        return try {
            Settings.System.getInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        } catch (_: Throwable) {
            128
        }
    }

    private fun brightnessPercent(value: Int): Int {
        return ((value.coerceIn(0, 255) / 255f) * 100).roundToInt()
    }

    private fun openDndSettings() {
        try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            service.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    private fun openWriteSettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                data = android.net.Uri.parse("package:${service.packageName}")
            }
            service.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    private fun overlayParams(width: Int, height: Int, gravity: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
        }
    }

    private fun updateViewSafe(view: View, params: WindowManager.LayoutParams) {
        try {
            if (view.isAttachedToWindow) wm.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
    }

    private fun removeViewSafe(view: View?) {
        if (view == null) return
        try {
            if (view.isAttachedToWindow) {
                wm.removeView(view)
            } else {
                wm.removeView(view)
            }
        } catch (_: Throwable) {
        }
    }

    private fun dp(value: Int): Int {
        val density = service.resources.displayMetrics.density
        return (value * density).roundToInt()
    }
}

class ScreenHzMeter(private val onHz: (Int) -> Unit) {
    private val choreographer = Choreographer.getInstance()
    private var running = false
    private var frames = 0
    private var lastSecond = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val nowMs = frameTimeNanos / 1_000_000L
            if (lastSecond == 0L) lastSecond = nowMs
            frames++
            val elapsed = nowMs - lastSecond
            if (elapsed >= 1000L) {
                val hz = ((frames * 1000f) / elapsed).roundToInt()
                onHz(hz)
                frames = 0
                lastSecond = nowMs
            }
            choreographer.postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        frames = 0
        lastSecond = 0L
        choreographer.postFrameCallback(frameCallback)
    }

    fun stop() {
        running = false
        choreographer.removeFrameCallback(frameCallback)
    }
}
