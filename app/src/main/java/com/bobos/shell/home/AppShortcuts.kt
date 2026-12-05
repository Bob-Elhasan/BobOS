package com.bobos.shell.home

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Process

/**
 * The quick actions apps publish (New chat, Compose, Scan...), shown in the hold
 * menu. Android only hands these to the default home app, so they appear once
 * Bob OS is set as Home.
 */
object AppShortcuts {
    private fun launcherApps(c: Context) = c.getSystemService(LauncherApps::class.java)

    fun available(c: Context): Boolean = runCatching { launcherApps(c)?.hasShortcutHostPermission() == true }.getOrDefault(false)

    fun forApp(c: Context, pkg: String, limit: Int = 5): List<ShortcutInfo> {
        if (Shortcuts.isShortcut(pkg) || !available(c)) return emptyList()
        return runCatching {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                )
            launcherApps(c)!!.getShortcuts(q, Process.myUserHandle()).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
                .take(limit)
        }.getOrDefault(emptyList())
    }

    fun label(s: ShortcutInfo): String = (s.shortLabel ?: s.longLabel ?: s.id).toString()

    fun start(c: Context, s: ShortcutInfo): Boolean = runCatching {
        launcherApps(c)!!.startShortcut(s.`package`, s.id, null, null, Process.myUserHandle())
    }.isSuccess
}
