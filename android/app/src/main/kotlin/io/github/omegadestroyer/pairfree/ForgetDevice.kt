package io.github.omegadestroyer.pairfree

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject

/**
 * Forgetting earbuds in Sonin: every local trace of the pair goes, and nothing
 * else. The Android pairing itself is Android's, so the earbuds stay paired
 * with the phone and can be connected again from the list; what goes is what
 * Sonin kept for them here: profiles, EQ, battery history and alerts, the
 * notification choice and buttons, the last reading, widget state, the
 * remembered LE side and the QCY release note.
 */
internal object ForgetDevice {
    /**
     * True when a preferences key belongs to the earbuds at [address]. Keys
     * carry the address as `AA:BB:...` or, for the QCY LE memory, as
     * `AA_BB_...`; both spellings are this pair's, whatever the prefix.
     */
    fun keyBelongsTo(key: String, address: String): Boolean {
        val upper = address.uppercase()
        return key.uppercase().contains(upper) || key.uppercase().contains(upper.replace(':', '_'))
    }

    /** Removes [address]'s local data from [prefs]; returns how many keys went. */
    fun forget(prefs: SharedPreferences, address: String): Int {
        val keys = prefs.all.keys.filter { keyBelongsTo(it, address) }
        prefs.edit {
            keys.forEach(::remove)
            // The pair stops being the one Sonin reopens or notifies for.
            if (prefs.getString(KEY_LAST, null) == address) remove(KEY_LAST)
            if (prefs.getString(KEY_STATUS_LAST, null) == address) remove(KEY_STATUS_LAST)
            // A scan placement is kept inside one JSON object, by address.
            val placed = try {
                JSONObject(prefs.getString(KEY_PLACED, "{}"))
            } catch (_: JSONException) {
                JSONObject()
            }
            if (placed.has(address.uppercase())) {
                placed.remove(address.uppercase())
                putString(KEY_PLACED, placed.toString())
            }
        }
        return keys.size
    }

    private const val KEY_LAST = "last_earbuds"
    private const val KEY_STATUS_LAST = "status_last_address"
    private const val KEY_PLACED = "placed_by_advert"
}
