package com.gameturbo.app

import android.content.Context

object Prefs {
    private const val FILE = "game_turbo_prefs"
    private const val KEY_GAMES = "selected_games"
    private const val KEY_SERVICE_RUNNING = "service_running"
    private const val KEY_FPS_MODE = "fps_mode" // hz | shizuku | root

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

    fun getFpsMode(context: Context): String {
        return prefs(context).getString(KEY_FPS_MODE, "hz") ?: "hz"
    }

    fun setFpsMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_FPS_MODE, mode).apply()
    }
}
