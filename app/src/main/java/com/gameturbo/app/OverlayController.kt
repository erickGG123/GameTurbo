package com.gameturbo.app

import android.animation.ValueAnimator
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class OverlayController(private val service: Context) {

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val themedContext = ContextThemeWrapper(service, R.style.Theme_GameTurbo)
    private val inflater = LayoutInflater.from(themedContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var bubbleView: View? = null
    private var menuView: View? = null
    private var fpsView: TextView? = null

    private var menuVisible = false
    private var fpsEnabled = false
    private var currentPackage: String? = null

    private val hzMeter = ScreenHzMeter { hz ->
        fpsView?.post { fpsView?.text = "$hz Hz" }
    }
    private val gfxMeter = GfxFpsMeter(service) { fps, modeLabel ->
        fpsView?.post { fpsView?.text = "$fps FPS ($modeLabel)" }
    }

    fun show() {
        if (bubbleView == null) createBubble()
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
        gfxMeter.targetPackage = pkg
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
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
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
        bubble.setOnClickListener { }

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

    private fun toggleMenu() { if (menuVisible) hideMenu() else showMenu() }

    private fun showMenu() {
        if (menuView != null) return
        val view = inflater.inflate(R.layout.overlay_menu, null)

        val btnClose = view.findViewById<TextView>(R.id.btnCloseMenu)
        val switchDnd = view.findViewById<Switch>(R.id.switchDnd)
        val btnRam = view.findViewById<Button>(R.id.btnRamClean)
        val tvRam = view.findViewById<TextView>(R.id.tvRamResult)
        val switchFps = view.findViewById<Switch>(R.id.switchFps)
        val tvFpsMode = view.findViewById<TextView>(R.id.tvFpsMode)
        val btnFpsMode = view.findViewById<Button>(R.id.btnFpsMode)
        val seekVolume = view.findViewById<SeekBar>(R.id.seekVolume)
        val tvVolumeLabel = view.findViewById<TextView>(R.id.tvVolumeLabel)
        val seekBrightness = view.findViewById<SeekBar>(R.id.seekBrightness)
        val tvBrightnessLabel = view.findViewById<TextView>(R.id.tvBrightnessLabel)

        btnClose.setOnClickListener { hideMenu() }
        setupDndSwitch(switchDnd)
        setupRamButton(btnRam, tvRam)
        setupFpsSwitch(switchFps)
        setupFpsModeButton(btnFpsMode, tvFpsMode)
        updateFpsModeLabel(tvFpsMode)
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

    private fun setupFpsModeButton(btn: Button, tvMode: TextView) {
        btn.setOnClickListener {
            val current = Prefs.getFpsMode(service)
            val next = when (current) {
                "hz" -> "shizuku"
                "shizuku" -> "root"
                else -> "hz"
            }
            Prefs.setFpsMode(service, next)
            updateFpsModeLabel(tvMode)
            if (next == "shizuku") {
                requestShizukuPermissionIfNeeded()
            }
            if (fpsEnabled) {
                // restart meter with new mode
                hideFps()
                showFps()
            }
            val msg = when (next) {
                "shizuku" -> "Modo: FPS via Shizuku (dumpsys gfxinfo). Requer Shizuku ativo e permissão concedida."
                "root" -> "Modo: FPS via Root (dumpsys gfxinfo). Requer permissão de superusuário."
                else -> "Modo: Hz da tela (sem root)."
            }
            Toast.makeText(service, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateFpsModeLabel(tv: TextView) {
        tv.text = when (Prefs.getFpsMode(service)) {
            "shizuku" -> "Modo: FPS do jogo (Shizuku/gfxinfo) - melhor esforço"
            "root" -> "Modo: FPS do jogo (Root/gfxinfo) - melhor esforço"
            else -> "Modo: Hz da tela (sem root) - confiável"
        }
    }

    private fun requestShizukuPermissionIfNeeded() {
        try {
            if (!Shizuku.pingBinder()) {
                Toast.makeText(service, "Shizuku não está ativo. Abra o Shizuku e inicie o serviço.", Toast.LENGTH_LONG).show()
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(1001)
            }
        } catch (e: Throwable) {
            Toast.makeText(service, "Shizuku indisponível: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showFps() {
        if (fpsView != null) return
        val tv = TextView(themedContext).apply {
            text = "--"
            setTextColor(0xFF00E676.toInt())
            textSize = 13f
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
            startMeterForCurrentMode()
        } catch (e: Throwable) {
            fpsView = null
            Toast.makeText(service, "Erro ao mostrar contador: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startMeterForCurrentMode() {
        val mode = Prefs.getFpsMode(service)
        gfxMeter.targetPackage = currentPackage
        when (mode) {
            "shizuku" -> {
                requestShizukuPermissionIfNeeded()
                gfxMeter.start("shizuku")
            }
            "root" -> gfxMeter.start("root")
            else -> hzMeter.start()
        }
    }

    private fun hideFps() {
        hzMeter.stop()
        gfxMeter.stop()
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

/**
 * Best-effort FPS meter using `dumpsys gfxinfo <package>`.
 * - Root mode: runs commands via `su -c`.
 * - Shizuku mode: runs commands via Shizuku.newProcess.
 *
 * This is an approximation (frames rendered over ~1s window), not a guaranteed universal game FPS.
 */
class GfxFpsMeter(
    private val context: Context,
    private val onFps: (Int, String) -> Unit
) {
    @Volatile var targetPackage: String? = null
    @Volatile private var running = false
    @Volatile private var mode: String = "root"
    private var thread: Thread? = null

    fun start(mode: String) {
        stop()
        this.mode = mode
        running = true
        thread = Thread {
            while (running) {
                val pkg = targetPackage
                if (pkg.isNullOrBlank()) {
                    post(0, modeLabel())
                    sleepQuiet(1000)
                    continue
                }
                try {
                    // reset counters then sample after 1s
                    runCommand(mode, "dumpsys gfxinfo $pkg reset")
                    sleepQuiet(1000)
                    val out = runCommand(mode, "dumpsys gfxinfo $pkg")
                    val frames = parseTotalFrames(out)
                    post(frames, modeLabel())
                } catch (_: Throwable) {
                    post(0, modeLabel())
                    sleepQuiet(1000)
                }
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun modeLabel(): String = if (mode == "shizuku") "Shizuku" else "Root"

    private fun post(fps: Int, label: String) {
        onFps(max(0, fps), label)
    }

    private fun parseTotalFrames(output: String): Int {
        // Common line: "Total frames rendered: 123"
        val regex = Regex("Total frames rendered:\\s*(\\d+)")
        val match = regex.find(output)
        if (match != null) return match.groupValues[1].toIntOrNull() ?: 0

        // Fallback: count PROFILEDATA frame lines (framestats) if present.
        var count = 0
        var inProfile = false
        output.lineSequence().forEach { line ->
            if (line.contains("Profile data in ms", ignoreCase = true)) {
                inProfile = true
            } else if (inProfile) {
                if (line.trim().isEmpty() || line.startsWith("---PROFILEDATA---")) return@forEach
                // data lines usually start with flags/intent/frame numbers
                val parts = line.split(",")
                if (parts.size >= 3 && parts[0].trim().toIntOrNull() != null) count++
            }
        }
        return count
    }

    private fun runCommand(mode: String, command: String): String {
        return if (mode == "shizuku") runShizuku(command) else runRoot(command)
    }

    private fun runRoot(command: String): String {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val out = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        val err = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText() }
        process.waitFor()
        return out + "\n" + err
    }

    private fun runShizuku(command: String): String {
        // If Shizuku not available/permission denied, throw to show 0.
        if (!Shizuku.pingBinder()) throw IllegalStateException("Shizuku não ativo")
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Sem permissão Shizuku")
        }
        // Use reflection for compatibility across Shizuku API versions.
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        val out = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
        val err = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText() }
        process.waitFor()
        return out + "\n" + err
    }

    private fun sleepQuiet(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }
}
