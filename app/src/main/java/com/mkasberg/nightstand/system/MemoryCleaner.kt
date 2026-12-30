package com.mkasberg.nightstand.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent

/** Summary returned by [clearBackgroundApps]. */
data class ClearRamResult(
    val appsTargeted: Int,
    val freedBytes: Long,
)

/**
 * Collects candidate package names to stop, strictly excluding [selfPackage] and core system
 * packages so the launcher and system UI are never killed.
 */
fun filterKillablePackages(packages: Iterable<String>, selfPackage: String): Set<String> =
    packages.filterTo(LinkedHashSet()) {
        it.isNotBlank() &&
            it != selfPackage &&
            it != "android" &&
            it != "com.android.systemui" &&
            !it.startsWith("com.android.providers.")
    }

/** Formats a short human-readable status message for the user after clearing RAM. */
fun formatClearRamMessage(result: ClearRamResult): String {
    val freedMb = result.freedBytes / (1024L * 1024L)
    return when {
        freedMb > 0 -> "Freed ${freedMb} MB"
        result.appsTargeted > 0 -> "Cleared ${result.appsTargeted} apps"
        else -> "Memory clear"
    }
}

/**
 * Stops background processes for all other launchable and running apps while leaving this
 * launcher running. Uses `KILL_BACKGROUND_PROCESSES` and, when available on rooted/LineageOS
 * devices, `am force-stop` via `su` to actually close stopped apps.
 */
fun clearBackgroundApps(context: Context): ClearRamResult {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        ?: return ClearRamResult(appsTargeted = 0, freedBytes = 0L)
    val before = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }

    val pm = context.packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val launchablePackages = runCatching {
        pm.queryIntentActivities(query, 0).map { it.activityInfo.packageName }
    }.getOrDefault(emptyList())

    val runningPackages = runCatching {
        am.runningAppProcesses?.map { it.processName.substringBefore(':') }.orEmpty()
    }.getOrDefault(emptyList())

    val targets = filterKillablePackages(launchablePackages + runningPackages, context.packageName)
    var actuallyStopped = 0
    for (pkg in targets) {
        val killed = runCatching {
            am.killBackgroundProcesses(pkg)
            true
        }.getOrDefault(false)
        if (killed) actuallyStopped++
    }

    // Try force-stopping via su if available (LineageOS / rooted devices).
    if (targets.isNotEmpty()) {
        runCatching {
            val cmd = targets.joinToString("; ") { "am force-stop $it" }
            val proc = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            proc.waitFor()
        }
    }

    System.gc()
    val after = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val freed = (after.availMem - before.availMem).coerceAtLeast(0L)
    return ClearRamResult(appsTargeted = actuallyStopped, freedBytes = freed)
}
