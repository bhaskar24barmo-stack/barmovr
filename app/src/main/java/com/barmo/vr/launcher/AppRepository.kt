package com.barmo.vr.launcher

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

data class AppEntry(val label: String, val packageName: String, val icon: Drawable)

/** Discovers launchable apps through PackageManager (uses the <queries> entry in the manifest). */
class AppRepository(private val ctx: Context) {
    /** Blocking; call off the main thread. */
    @Suppress("DEPRECATION")
    fun loadInstalled(): List<AppEntry> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo.packageName
                if (pkg == ctx.packageName) null else AppEntry(ri.loadLabel(pm).toString(), pkg, ri.loadIcon(pm))
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
}
