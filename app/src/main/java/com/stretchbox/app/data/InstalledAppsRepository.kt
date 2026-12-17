package com.stretchbox.app.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InstalledAppsRepository(context: Context) {
    private val appContext: Context = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    suspend fun loadApps(gamesOnly: Boolean = false): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val packages = installedPackages()
        val apps = ArrayList<InstalledAppInfo>(packages.size)
        for (pkgInfo in packages) {
            val pkgName = pkgInfo.packageName
            if (pkgName.isNullOrBlank() || pkgName == appContext.packageName) continue
            val appInfo = pkgInfo.applicationInfo ?: continue
            if (packageManager.getLaunchIntentForPackage(pkgName) == null) continue

            val isGame = isGameApp(appInfo)
            if (gamesOnly && !isGame) continue

            val label = appInfo.loadLabel(packageManager).toString().ifBlank { pkgName }
            apps.add(
                InstalledAppInfo(
                    packageName = pkgName,
                    appName = label,
                    isGame = isGame,
                    versionName = pkgInfo.versionName.orEmpty(),
                ),
            )
        }
        apps.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.appName })
        apps
    }

    fun loadIcon(packageName: String): Drawable? = try {
        packageManager.getApplicationIcon(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    @Suppress("DEPRECATION")
    private fun installedPackages(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
        } else {
            packageManager.getInstalledPackages(0)
        }

    @Suppress("DEPRECATION")
    private fun isGameApp(appInfo: ApplicationInfo): Boolean =
        appInfo.category == ApplicationInfo.CATEGORY_GAME ||
            (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
}
