package com.kralnugames.filebyfile.data

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import com.kralnugames.filebyfile.core.*
import java.io.File

/** What's installed, and Android's own way of removing it. Can't reach inside any app. */
open class Apps(private val ctx: Context) {
    private val pm = ctx.packageManager

    /** "Usage access" in Android's settings. Optional: without it there are no full sizes and no "last opened". */
    open fun canMeasure(): Boolean = when (ctx.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)) {
        AppOpsManager.MODE_ALLOWED -> true
        AppOpsManager.MODE_DEFAULT -> ctx.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        else -> false
    }

    open fun list(): List<AppItem> {
        val measure = canMeasure(); val now = System.currentTimeMillis()
        val opened = if (measure) try { ctx.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 730 * DAY_MS, now) } catch (e: RuntimeException) { null } else null
        return pm.getInstalledApplications(0).map { a ->
            val stats = if (measure) try { ctx.getSystemService(StorageStatsManager::class.java).queryStatsForPackage(a.storageUuid, a.packageName, Process.myUserHandle()) } catch (e: Exception) { null } else null
            val apk = (listOfNotNull(a.sourceDir) + a.splitSourceDirs.orEmpty()).sumOf { File(it).length() }
            AppItem(a.packageName, a.loadLabel(pm).toString(), a.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0, from(a.packageName),
                try { pm.getPackageInfo(a.packageName, 0).firstInstallTime } catch (e: PackageManager.NameNotFoundException) { 0 },
                if (stats != null) stats.appBytes + stats.dataBytes else apk, stats != null, opened?.get(a.packageName)?.lastTimeUsed?.takeIf { it > DAY_MS })
        }
    }
    /** Android's totals for all apps and all shared files, or null if it won't say. [yours] is what's already been listed. */
    open fun measure(yours: List<AppItem>): Measured? = if (!canMeasure() || yours.any { !it.exact }) null else try {
        val s = ctx.getSystemService(StorageStatsManager::class.java); val main = android.os.storage.StorageManager.UUID_DEFAULT; val me = Process.myUserHandle()
        val apps = s.queryStatsForUser(main, me); val files = s.queryExternalStatsForUser(main, me)
        Measured(yours.sumOf { it.size }, apps.appBytes + apps.dataBytes, files.totalBytes - files.appBytes)   // apps' own folders in shared storage are counted with the apps
    } catch (e: Exception) { null }
    private fun from(pkg: String): String = try {
        when (val i = pm.getInstallSourceInfo(pkg).installingPackageName) { null -> "not from a shop"; "com.android.vending" -> "from the Play Store"
            else -> try { "from ${pm.getApplicationInfo(i, 0).loadLabel(pm)}" } catch (e: PackageManager.NameNotFoundException) { "not from the Play Store" } }
    } catch (e: PackageManager.NameNotFoundException) { "" }

    open fun isInstalled(pkg: String) = try { pm.getApplicationInfo(pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }
    fun icon(pkg: String) = try { pm.getApplicationIcon(pkg) } catch (e: PackageManager.NameNotFoundException) { null }

    /** Android shows its own question for each app. Nothing is removed unless the person says yes to that too. */
    fun request(plan: UninstallPlan, app: AppItem): Intent {
        check(app in plan.apps && !app.system)
        @Suppress("DEPRECATION") return Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", app.pkg, null)).putExtra(Intent.EXTRA_RETURN_RESULT, true)
    }
}
