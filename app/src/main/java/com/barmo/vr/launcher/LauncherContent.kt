package com.barmo.vr.launcher

import android.content.Context
import android.content.Intent
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.widget.doAfterTextChanged
import com.barmo.vr.core.AppServices
import com.barmo.vr.core.Ui
import com.barmo.vr.data.FavoriteApp
import com.barmo.vr.data.RecentApp
import com.barmo.vr.windows.WindowContent

/**
 * Lists installed apps, with search, favorites (long-press) and recents.
 * Third-party apps are launched externally with Android intents: they are NOT embedded in BARMO.
 */
class LauncherContent(private val ctx: Context, private val services: AppServices) : WindowContent() {
    private val root = Ui.col(ctx).apply { setPadding(10, 8, 10, 8) }
    override val view: View get() = root

    private val search = Ui.edit(ctx, "Search apps")
    private val status = Ui.label(ctx, "Loading apps…", 20f, Ui.MUTED)
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private var apps: List<AppEntry> = emptyList()
    private var favorites = setOf<String>()
    private var recents = listOf<String>()
    private var tab = 0 // 0 all, 1 favorites, 2 recent

    init {
        val top = Ui.row(ctx)
        top.addView(search, Ui.lp(0, 56, 1f, 2))
        top.addView(Ui.button(ctx, "All", 22f) { tab = 0; render() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        top.addView(Ui.button(ctx, "★", 22f) { tab = 1; render() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        top.addView(Ui.button(ctx, "Recent", 22f) { tab = 2; render() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        root.addView(top, Ui.lp(Ui.MATCH, Ui.WRAP))

        val quick = Ui.row(ctx)
        for ((name, pkg) in QUICK) {
            quick.addView(Ui.button(ctx, name, 22f) { launch(pkg) }, Ui.lp(0, 52, 1f, 2))
        }
        root.addView(quick, Ui.lp(Ui.MATCH, Ui.WRAP))
        root.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP))

        val scroll = ScrollView(ctx)
        scroll.addView(list)
        root.addView(scroll, Ui.lp(Ui.MATCH, 0, 1f))

        search.doAfterTextChanged { render() }
        reload()
    }

    private fun reload() {
        services.io.execute {
            val loaded = services.apps.loadInstalled()
            val fav = services.dao.favorites().toSet()
            val rec = services.dao.recents()
            services.main.post {
                apps = loaded; favorites = fav; recents = rec
                status.text = "${apps.size} apps • long-press an app to toggle ★"
                render()
            }
        }
    }

    private fun render() {
        list.removeAllViews()
        val q = search.text.toString().trim().lowercase()
        var shown = apps.filter { q.isEmpty() || it.label.lowercase().contains(q) }
        shown = when (tab) {
            1 -> shown.filter { it.packageName in favorites }
            2 -> recents.mapNotNull { p -> shown.firstOrNull { it.packageName == p } }
            else -> shown
        }
        shown.chunked(4).forEach { rowApps ->
            val row = Ui.row(ctx)
            for (a in rowApps) row.addView(cell(a), Ui.lp(0, Ui.WRAP, 1f, 2))
            repeat(4 - rowApps.size) { row.addView(View(ctx), Ui.lp(0, 1, 1f, 2)) }
            list.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
    }

    private fun cell(a: AppEntry): View {
        val c = Ui.col(ctx).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(4, 8, 4, 8)
            background = Ui.rounded(Ui.BG_LIGHT, 10f)
            isClickable = true
            setOnClickListener { launch(a.packageName) }
            setOnLongClickListener { toggleFavorite(a.packageName); true }
        }
        c.addView(ImageView(ctx).apply { setImageDrawable(a.icon) }, Ui.lp(64, 64))
        val star = if (a.packageName in favorites) "★ " else ""
        c.addView(Ui.label(ctx, star + a.label, 18f).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }, Ui.lp(Ui.MATCH, Ui.WRAP))
        return c
    }

    private fun toggleFavorite(pkg: String) {
        val nowFav = pkg !in favorites
        favorites = if (nowFav) favorites + pkg else favorites - pkg
        services.io.execute {
            if (nowFav) services.dao.addFavorite(FavoriteApp(pkg)) else services.dao.removeFavorite(pkg)
        }
        render()
    }

    private fun launch(pkg: String) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            status.text = "Can't open $pkg (not installed or not launchable)"
            return
        }
        services.io.execute { services.dao.upsertRecent(RecentApp(pkg, System.currentTimeMillis())) }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            status.text = "Launch failed: ${e.message}"
        }
        recents = listOf(pkg) + recents.filter { it != pkg }
    }

    companion object {
        private val QUICK = listOf(
            "YouTube" to "com.google.android.youtube",
            "Gmail" to "com.google.android.gm",
            "WhatsApp" to "com.whatsapp",
            "Instagram" to "com.instagram.android",
            "Chrome" to "com.android.chrome",
        )
    }
}
