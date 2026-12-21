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
 *
 * Android caps static plus dynamic shortcuts together per launcher activity, commonly at
 * five, and publishing past the cap throws, which used to lose every dynamic name at once:
 * four static tabs plus four dynamic names never landed. The earbuds tab therefore lives
 * here as the first dynamic shortcut, three static tabs remain, and only as many names as
 * the device's cap leaves room for are published, function name first, PairFree second.
 * Whether Samsung Finder indexes a given label is Samsung's choice; this only makes sure
 * the names are actually published for it to index.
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
        val names = listOf(
            shortcut(
                "earbuds",
                context.getString(R.string.shortcut_earbuds_short),
                context.getString(R.string.shortcut_earbuds_long),
                "earbuds", R.drawable.ic_shortcut_earbuds, 0,
            ),
            shortcut("search_pairfree", "PairFree", "PairFree, agora Sonin: Fones Bluetooth, Earbuds, Auriculares", "earbuds", R.drawable.ic_shortcut_earbuds, 1),
            shortcut("search_earbuds", "Earbuds", "Earbuds and Bluetooth in Sonin (PairFree), Fones Bluetooth, Auriculares", "earbuds", R.drawable.ic_shortcut_earbuds, 2),
            shortcut("search_auriculares", "Auriculares", "Auriculares y Bluetooth en Sonin (PairFree), Fones Bluetooth, Earbuds", "earbuds", R.drawable.ic_shortcut_earbuds, 3),
        )
        runCatching {
            val room = (manager.maxShortcutCountPerActivity - manager.manifestShortcuts.size).coerceIn(0, names.size)
            manager.dynamicShortcuts = names.take(room)
        }
    }
}
