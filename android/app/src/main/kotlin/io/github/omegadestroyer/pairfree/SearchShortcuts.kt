package io.github.omegadestroyer.pairfree

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * Search names for launchers and Samsung Finder. Static shortcuts carry the localized tab
 * names; these dynamic ones add the function words and the legacy PairFree name in every
 * language, without another launcher icon or a duplicate app. Each opens a real tab.
 */
object SearchShortcuts {
    fun publish(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        fun shortcut(id: String, short: String, long: String, tab: String, icon: Int, rank: Int): ShortcutInfo =
            ShortcutInfo.Builder(context, id)
                .setShortLabel(short)
                .setLongLabel(long)
                .setIcon(Icon.createWithResource(context, icon))
                .setRank(rank)
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(MainActivity.EXTRA_TAB, tab),
                )
                .build()
        runCatching {
            manager.dynamicShortcuts = listOf(
                shortcut("search_fones_bluetooth", "Fones Bluetooth", "Fones e Bluetooth no Sonin (PairFree)", "earbuds", R.drawable.ic_shortcut_earbuds, 0),
                shortcut("search_pairfree", "PairFree", "PairFree, agora Sonin: fones Bluetooth", "earbuds", R.drawable.ic_shortcut_earbuds, 1),
                shortcut("search_earbuds", "Earbuds", "Earbuds and Bluetooth in Sonin (PairFree)", "earbuds", R.drawable.ic_shortcut_earbuds, 2),
                shortcut("search_auriculares", "Auriculares", "Auriculares y Bluetooth en Sonin (PairFree)", "profiles", R.drawable.ic_shortcut_profiles, 3),
            )
        }
    }
}
