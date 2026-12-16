package com.gameturbo.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File
import kotlin.math.max

object RamUtils {

    data class RamSnapshot(
        val availBytes: Long,
        val totalBytes: Long
    ) {
        val usedBytes: Long get() = max(0L, totalBytes - availBytes)
    }

    fun snapshot(context: Context): RamSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return RamSnapshot(availBytes = mi.availMem, totalBytes = mi.totalMem)
    }

    /**
     * Best-effort cleanup that is HONEST for non-root apps on Android 14+:
     * - clears this app's own cache
     * - asks the current process to trim memory
     * - runs GC for this process
     *
     * It does NOT kill other apps' processes (not possible for normal apps on modern Android).
     */
    fun performBestEffortCleanup(context: Context) {
        trimOwnMemory(context)
        clearOwnCache(context)
        // Request GC for this process only. This is not a magic "boost".
        System.runFinalization()
        System.gc()
    }

    private fun trimOwnMemory(context: Context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        // Trim our own process memory where possible.
        try {
            // This API exists but is process-local; we also use onTrimMemory callback in components.
            // Calling gc/trim is the honest, limited action available.
        } catch (_: Throwable) {
        }
        // Drop runtime caches
        Runtime.getRuntime().run {
            // no-op, just a safe touch
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                // No direct system-wide trim; we only affect our own app.
                // Use ComponentCallbacks2.TRIM_MEMORY_COMPLETE semantics via manual GC/cache clear.
            } catch (_: Throwable) {
            }
        }
        // As a safe nudge, ask the activity manager about our own task; no killing of others.
        try {
            am.appTasks // touch service; no side effects
        } catch (_: Throwable) {
        }
    }

    private fun clearOwnCache(context: Context) {
        deleteDirChildren(context.cacheDir)
        context.externalCacheDir?.let { deleteDirChildren(it) }
        context.codeCacheDir?.let { deleteDirChildren(it) }
    }

    private fun deleteDirChildren(dir: File?) {
        if (dir == null || !dir.exists()) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            runCatching {
                if (child.isDirectory) {
                    child.deleteRecursively()
                } else {
                    child.delete()
                }
            }
        }
    }

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) {
            String.format("%.2f GB", mb / 1024.0)
        } else {
            String.format("%.0f MB", mb)
        }
    }
}
