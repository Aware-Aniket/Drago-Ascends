package com.skydive.mobileuse.accessibility

import android.content.Context
import android.content.Intent
import android.util.Log

data class LaunchableApp(
    val label: String,
    val packageName: String,
)

/**
 * Resolves natural-language app names (e.g. "YouTube", "Settings") to installed launchable
 * package names on Android 12–16 (requires ACTION_MAIN / CATEGORY_LAUNCHER in <queries>).
 */
object AppLaunchResolver {

    private const val TAG = "AccessibilityCore"

    private val COMMON_ALIASES: Map<String, List<String>> = mapOf(
        "settings" to listOf("com.android.settings"),
        "youtube" to listOf("com.google.android.youtube"),
        "yt" to listOf("com.google.android.youtube"),
        "chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome", "com.android.browser", "com.mi.globalbrowser"),
        "camera" to listOf("com.android.camera", "com.google.android.GoogleCamera"),
        "play store" to listOf("com.android.vending"),
        "playstore" to listOf("com.android.vending"),
        "calculator" to listOf("com.miui.calculator", "com.google.android.calculator", "com.android.calculator2"),
        "clock" to listOf("com.android.deskclock", "com.google.android.deskclock"),
        "calendar" to listOf("com.google.android.calendar", "com.xiaomi.calendar", "com.android.calendar"),
        "gallery" to listOf("com.miui.gallery", "com.google.android.apps.photos"),
        "photos" to listOf("com.google.android.apps.photos", "com.miui.gallery"),
        "files" to listOf("com.google.android.apps.nbu.files", "com.mi.android.globalFileexplorer", "com.android.fileexplorer"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer", "com.android.contacts"),
        "dialer" to listOf("com.google.android.dialer", "com.android.dialer"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms"),
        "maps" to listOf("com.google.android.apps.maps"),
        "gmail" to listOf("com.google.android.gm"),
        "whatsapp" to listOf("com.whatsapp"),
        "telegram" to listOf("org.telegram.messenger"),
    )

    /**
     * Pure-Kotlin matcher suitable for JVM unit testing.
     */
    fun resolvePackage(
        query: String,
        installedApps: List<LaunchableApp>,
    ): String? {
        val clean = query.trim().lowercase()
        if (clean.isEmpty() || installedApps.isEmpty()) return null

        val sorted = installedApps.sortedWith(compareBy({ it.label.length }, { it.packageName }))

        // 1. Direct package name match.
        sorted.firstOrNull { it.packageName.equals(clean, ignoreCase = true) }
            ?.let { return it.packageName }

        // 2. Common alias match (must actually be installed).
        val aliasPkgs = COMMON_ALIASES[clean]
        if (aliasPkgs != null) {
            for (pkg in aliasPkgs) {
                sorted.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }
                    ?.let { return it.packageName }
            }
        }

        // 3. Exact case-insensitive label match.
        sorted.firstOrNull { it.label.trim().equals(clean, ignoreCase = true) }
            ?.let { return it.packageName }

        // 4. Label prefix match.
        sorted.firstOrNull { it.label.trim().lowercase().startsWith(clean) }
            ?.let { return it.packageName }

        // 5. Label substring match.
        sorted.firstOrNull { it.label.trim().lowercase().contains(clean) }
            ?.let { return it.packageName }

        // 6. Package name segment substring match (e.g. "youtube" in com.google.android.youtube).
        val compact = clean.replace(" ", "")
        sorted.firstOrNull { app ->
            app.packageName.lowercase().split('.').any { segment -> segment.contains(compact) }
        }?.let { return it.packageName }

        return null
    }

    fun listLaunchableApps(context: Context): List<LaunchableApp> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(launcherIntent, 0)
        return matches.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
            if (label.isEmpty()) null else LaunchableApp(label = label, packageName = pkg)
        }.distinctBy { it.packageName to it.label.lowercase() }
    }

    fun findLaunchablePackage(context: Context, appName: String): String? {
        val installed = listLaunchableApps(context)
        val resolved = resolvePackage(appName, installed)
        Log.d(TAG, "AppLaunchResolver query=\"$appName\" installed=${installed.size} -> ${resolved ?: "NOT_FOUND"}")
        return resolved
    }

    fun launchPackage(context: Context, packageName: String): GestureResult {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return GestureResult.Failure("OPEN_APP", "No launcher intent for $packageName")
        return try {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            Log.d(TAG, "OPEN_APP launched $packageName")
            GestureResult.Success("OPEN_APP", "Launched $packageName")
        } catch (e: Exception) {
            Log.w(TAG, "OPEN_APP failed for $packageName: ${e.message}")
            GestureResult.Failure("OPEN_APP", "Failed to launch $packageName: ${e.message}")
        }
    }
}
