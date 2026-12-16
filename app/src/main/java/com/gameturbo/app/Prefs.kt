package com.gameturbo.app

import android.content.Context

object Prefs {
    private const val FILE = "game_turbo_prefs"
    private const val KEY_GAMES = "selected_games"
    private const val KEY_SERVICE_RUNNING = "service_running"
    private const val KEY_FPS_ENABLED = "fps_enabled"
    private const val KEY_BUBBLE_SIZE = "bubble_size_dp"
    private const val KEY_FPS_MODE = "fps_mode"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getSelectedGames(context: Context): Set<String> {
        return prefs(context).getStringSet(KEY_GAMES, emptySet())?.toSet() ?: emptySet()
    }

    fun setSelectedGames(context: Context, packages: Set<String>) {
        prefs(context).edit().putStringSet(KEY_GAMES, packages.toSet()).apply()
    }

    fun isGameSelected(context: Context, pkg: String): Boolean {
        return getSelectedGames(context).contains(pkg)
    }

    fun setServiceRunning(context: Context, running: Boolean) {
        prefs(context).edit().putBoolean(KEY_SERVICE_RUNNING, running).apply()
    }

    fun isServiceRunning(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_SERVICE_RUNNING, false)
    }

    fun setFpsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FPS_ENABLED, enabled).apply()
    }

    fun isFpsEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_FPS_ENABLED, false)
    }

    fun setBubbleSizeDp(context: Context, sizeDp: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_SIZE, sizeDp).apply()
    }

    fun getBubbleSizeDp(context: Context): Int {
        return prefs(context).getInt(KEY_BUBBLE_SIZE, 54)
    }

    fun setFpsMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_FPS_MODE, mode).apply()
    }

    fun getFpsMode(context: Context): String {
        return prefs(context).getString(KEY_FPS_MODE, "shizuku") ?: "shizuku"
    }
}
