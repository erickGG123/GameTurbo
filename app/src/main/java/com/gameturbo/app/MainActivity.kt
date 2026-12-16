package com.gameturbo.app

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.gameturbo.app.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Regardless of result, try starting; service will still run as foreground but notification may be hidden on 13+.
        startDetectorService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        maybeAskFpsMode()

        binding.btnPermOverlay.setOnClickListener { openOverlaySettings() }
        binding.btnPermUsage.setOnClickListener { openUsageSettings() }
        binding.btnPermWriteSettings.setOnClickListener { openWriteSettings() }
        binding.btnPermDnd.setOnClickListener { openDndSettings() }

        binding.btnChooseGames.setOnClickListener {
            startActivity(Intent(this, GamePickerActivity::class.java))
        }

        binding.btnStart.setOnClickListener { onStartClicked() }
        binding.btnStop.setOnClickListener { stopDetectorService() }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        updatePermissionStatus(binding.tvStatusOverlay, PermissionUtils.hasOverlay(this))
        updatePermissionStatus(binding.tvStatusUsage, PermissionUtils.hasUsageAccess(this))
        updatePermissionStatus(binding.tvStatusWriteSettings, PermissionUtils.hasWriteSettings(this))
        updatePermissionStatus(binding.tvStatusDnd, PermissionUtils.hasDndAccess(this))

        val running = Prefs.isServiceRunning(this)
        binding.tvServiceStatus.text = if (running) {
            getString(R.string.service_running)
        } else {
            getString(R.string.service_stopped)
        }
        binding.tvServiceStatus.setTextColor(
            ContextCompat.getColor(this, if (running) R.color.status_ok else R.color.text_secondary)
        )

        val count = Prefs.getSelectedGames(this).size
        binding.tvGamesCount.text = if (count == 0) {
            getString(R.string.no_games_selected)
        } else {
            getString(R.string.games_selected_count, count)
        }
    }

    private fun updatePermissionStatus(view: android.widget.TextView, granted: Boolean) {
        view.text = getString(if (granted) R.string.status_granted else R.string.status_denied)
        view.setTextColor(
            ContextCompat.getColor(this, if (granted) R.color.status_ok else R.color.status_bad)
        )
    }

    private fun onStartClicked() {
        if (!PermissionUtils.hasUsageAccess(this)) {
            Toast.makeText(this, R.string.usage_permission_needed, Toast.LENGTH_LONG).show()
            openUsageSettings()
            return
        }
        if (!PermissionUtils.hasOverlay(this)) {
            Toast.makeText(this, R.string.overlay_permission_needed, Toast.LENGTH_LONG).show()
            openOverlaySettings()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startDetectorService()
    }

    private fun startDetectorService() {
        val intent = Intent(this, GameDetectorService::class.java).apply {
            action = GameDetectorService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
        Prefs.setServiceRunning(this, true)
        refreshUi()
        Toast.makeText(this, "Game Turbo iniciado.", Toast.LENGTH_SHORT).show()
    }

    private fun stopDetectorService() {
        val intent = Intent(this, GameDetectorService::class.java).apply {
            action = GameDetectorService.ACTION_STOP
        }
        startService(intent)
        Prefs.setServiceRunning(this, false)
        refreshUi()
        Toast.makeText(this, "Game Turbo parado.", Toast.LENGTH_SHORT).show()
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun openUsageSettings() {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    private fun openWriteSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun maybeAskFpsMode() {
        val prefs = getSharedPreferences("game_turbo_prefs", MODE_PRIVATE)
        if (prefs.getBoolean("fps_mode_chosen", false)) return
        val options = arrayOf(
            "Hz da tela (sem root/Shizuku) - recomendado",
            "FPS do jogo via Shizuku (ADB)",
            "FPS do jogo via Root"
        )
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Modo do contador")
            .setMessage("Escolha como o contador será medido. Você pode mudar depois no menu flutuante.\n\n• Hz da tela: confiável, sem root.\n• Shizuku/Root: tentativa de FPS real por dumpsys gfxinfo (melhor esforço, depende do jogo/dispositivo).")
            .setItems(options) { _, which ->
                val mode = when (which) {
                    1 -> "shizuku"
                    2 -> "root"
                    else -> "hz"
                }
                Prefs.setFpsMode(this, mode)
                prefs.edit().putBoolean("fps_mode_chosen", true).apply()
                Toast.makeText(this, "Modo salvo. Você pode trocar depois no menu.", Toast.LENGTH_SHORT).show()
            }
            .setCancelable(true)
            .setOnCancelListener {
                Prefs.setFpsMode(this, "hz")
                prefs.edit().putBoolean("fps_mode_chosen", true).apply()
                Toast.makeText(this, "Modo padrão (Hz da tela) selecionado.", Toast.LENGTH_SHORT).show()
            }
            .create()
        dialog.show()
    }

    private fun openDndSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        } catch (_: Exception) {
            // Fallback to app notification settings
            try {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Não foi possível abrir as configurações.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
