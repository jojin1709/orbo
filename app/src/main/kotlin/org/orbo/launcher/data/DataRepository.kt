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
