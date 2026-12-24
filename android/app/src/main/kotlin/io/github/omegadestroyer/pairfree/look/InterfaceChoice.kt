package io.github.omegadestroyer.pairfree.look

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Which interface the Android app draws (Sonin 3.0): [NEW] is the approved
 * graphite-and-orange preview, [CURRENT] is the interface as it was before it.
 * The choice lives in Settings and reaches the screens and the notifications;
 * nothing about the earbuds, the protocol or the desktop changes with it.
 */
enum class InterfaceChoice { NEW, CURRENT }

object InterfaceChoices {
    private const val PREFS = "pairfree"
    private const val KEY = "interface_choice_3_0"

    private var state: MutableStateFlow<InterfaceChoice>? = null

    private fun stored(context: Context): InterfaceChoice {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        // A phone that never chose gets the new interface; choosing the current
        // one afterwards sticks, because the choice is then stored.
        return InterfaceChoice.entries.firstOrNull { it.name == id } ?: InterfaceChoice.NEW
    }

    /** The chosen interface, and every later choice. */
    fun flow(context: Context): MutableStateFlow<InterfaceChoice> =
        state ?: MutableStateFlow(stored(context.applicationContext)).also { state = it }

    fun chosen(context: Context): InterfaceChoice = flow(context).value

    fun choose(context: Context, choice: InterfaceChoice) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, choice.name) }
        flow(context).value = choice
    }
}
