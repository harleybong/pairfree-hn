package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.eq.TextStore
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierDesired

/**
 * [EdifierDesired] in the app's settings, under keys of the device's address (the widget stores keep their
 * per-device texts the same way). A value that is absent or not what it should be counts as never set; without a
 * store, nothing is remembered.
 */
internal class EdifierDesiredSettings(private val store: TextStore?, private val address: String) : EdifierDesired {
    override fun name(): String? = store?.get(KEY_NAME + address)?.takeIf { it.isNotEmpty() }
    override fun buttons(): Int? = store?.get(KEY_BUTTONS + address)?.toIntOrNull()?.takeIf { it in 0..7 }
    override fun saveName(name: String) { store?.put(KEY_NAME + address, name) }
    override fun saveButtons(mask: Int) { store?.put(KEY_BUTTONS + address, mask.toString()) }

    private companion object {
        private const val KEY_NAME = "edifier_desired_name_"
        private const val KEY_BUTTONS = "edifier_desired_buttons_"
    }
}
