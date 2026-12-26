package org.orbo.launcher.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/** A launchable installed app, resolved from its MAIN/LAUNCHER activity. */
data class InstalledApp(
    val label: String,
    val packageName: String,
    val className: String,
)

interface LauncherAppRepository {
    val apps: Flow<List<InstalledApp>>
}

class DefaultLauncherAppRepository(context: Context) : LauncherAppRepository {
    private val appContext = context.applicationContext

    override val apps: Flow<List<InstalledApp>> =
        flow { emit(loadLauncherApps(appContext)) }.flowOn(Dispatchers.IO)
}

/**
 * Lists real installed launchable apps via PackageManager.
 *
 * Uses the narrow <queries> declaration in AndroidManifest.xml
 * (MAIN + LAUNCHER intent) — no QUERY_ALL_PACKAGES. On API 30+ that query
 * is exactly what makes these apps visible; below 30 visibility is not
 * restricted. Orbo itself is filtered out of its own home list.
 */
fun loadLauncherApps(context: Context): List<InstalledApp> {
    val packageManager = context.packageManager
    val intent =
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolveInfos =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }

    return resolveInfos
        .mapNotNull { resolveInfo ->
            val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
            val packageName = activityInfo.packageName
            if (packageName == context.packageName) return@mapNotNull null
            if (!activityInfo.enabled) return@mapNotNull null
            val label =
                resolveInfo.loadLabel(packageManager).toString().ifBlank { packageName }
            InstalledApp(
                label = label,
                packageName = packageName,
                className = activityInfo.name,
            )
        }
        .distinctBy { "${it.packageName}/${it.className}" }
        .sortedBy { it.label.lowercase(Locale.ROOT) }
}

// --- Local-only preferences: greeting name + launch counts (no permissions,
// no network; everything stays in this app's private storage on-device) ---

private const val ORBO_PREFS = "orbo_prefs"
private const val KEY_USER_NAME = "user_name"
private const val KEY_LAUNCH_COUNT_PREFIX = "launch_count_"

private fun InstalledApp.countKey(): String = "$packageName/$className"

fun loadUserName(context: Context): String =
    context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_USER_NAME, "")
        .orEmpty()

fun saveUserName(context: Context, name: String) {
    context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE).edit()
        .putString(KEY_USER_NAME, name.trim())
        .apply()
}

fun recordLaunch(context: Context, app: InstalledApp) {
    val prefs = context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE)
    val key = KEY_LAUNCH_COUNT_PREFIX + app.countKey()
    prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
}

fun loadLaunchCounts(context: Context): Map<String, Int> {
    val prefs = context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE)
    return prefs.all.entries
        .filter { it.key.startsWith(KEY_LAUNCH_COUNT_PREFIX) }
        .mapNotNull { (key, value) ->
            (value as? Int)?.let { key.removePrefix(KEY_LAUNCH_COUNT_PREFIX) to it }
        }
        .toMap()
}

/**
 * Pure search filter: blank query returns every app in its existing
 * (A–Z) order; otherwise matches label or package name, case-insensitive.
 */
fun filterApps(apps: List<InstalledApp>, query: String): List<InstalledApp> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return apps
    return apps.filter { app ->
        app.label.lowercase(Locale.ROOT).contains(q) ||
            app.packageName.lowercase(Locale.ROOT).contains(q)
    }
}

/** Pure ordering used by the Most Used row: count desc, then label A–Z. */
fun mostUsedApps(
    apps: List<InstalledApp>,
    counts: Map<String, Int>,
    limit: Int = 4,
): List<InstalledApp> =
    apps.filter { (counts[it.countKey()] ?: 0) > 0 }
        .sortedWith(
            compareByDescending<InstalledApp> { counts[it.countKey()] ?: 0 }
                .thenBy { it.label.lowercase(Locale.ROOT) },
        )
        .take(limit)

// --- Theme preference + most-used reset (same local prefs file) ---

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

private const val KEY_THEME_MODE = "theme_mode"

fun loadThemeMode(context: Context): ThemeMode {
    val stored =
        context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
    return runCatching { ThemeMode.valueOf(stored ?: ThemeMode.SYSTEM.name) }
        .getOrDefault(ThemeMode.SYSTEM)
}

fun saveThemeMode(context: Context, mode: ThemeMode) {
    context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE).edit()
        .putString(KEY_THEME_MODE, mode.name)
        .apply()
}

fun clearLaunchCounts(context: Context) {
    val prefs = context.getSharedPreferences(ORBO_PREFS, Context.MODE_PRIVATE)
    val keys = prefs.all.keys.filter { it.startsWith(KEY_LAUNCH_COUNT_PREFIX) }
    val editor = prefs.edit()
    keys.forEach { editor.remove(it) }
    editor.apply()
}
