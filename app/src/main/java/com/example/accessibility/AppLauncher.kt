package com.example.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class AppLaunchResult(
    val success: Boolean,
    val packageName: String? = null,
    val appLabel: String? = null,
    val message: String
)

fun interface AppLauncher {
    fun launchApplication(appQuery: String): AppLaunchResult
}

class AndroidAppLauncher(private val context: Context) : AppLauncher {
    override fun launchApplication(appQuery: String): AppLaunchResult {
        val query = appQuery.trim()
        if (query.isBlank()) {
            return AppLaunchResult(success = false, message = "Application name or package cannot be empty.")
        }

        val pm = context.packageManager
        // 1. Direct package name lookup
        val directIntent = pm.getLaunchIntentForPackage(query)
        if (directIntent != null) {
            directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(directIntent)
                AppLaunchResult(
                    success = true,
                    packageName = query,
                    message = "Launched application package '$query'."
                )
            }.getOrElse { err ->
                AppLaunchResult(success = false, message = "Failed to launch '$query': ${err.message}")
            }
        }

        // 2. Scoped query of launcher apps (declared via <queries> in AndroidManifest.xml)
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val candidates = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val matched = candidates.firstOrNull { info ->
            val label = info.loadLabel(pm).toString()
            label.equals(query, ignoreCase = true) ||
                label.contains(query, ignoreCase = true) ||
                info.activityInfo.packageName.equals(query, ignoreCase = true)
        } ?: return AppLaunchResult(
            success = false,
            message = "No launchable app found matching '$query'."
        )

        val pkg = matched.activityInfo.packageName
        val label = matched.loadLabel(pm).toString()
        val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(pkg, matched.activityInfo.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(launchIntent)
            AppLaunchResult(
                success = true,
                packageName = pkg,
                appLabel = label,
                message = "Launched '$label' ($pkg)."
            )
        }.getOrElse { err ->
            AppLaunchResult(success = false, message = "Failed to launch '$label': ${err.message}")
        }
    }
}
