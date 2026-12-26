package io.github.omegadestroyer.pairfree.wear

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.hub
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.widget.WidgetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Sonin on the watch (docs/WEAR.md): the phone publishes the live state of the
 * earbuds it controls on the Wear OS data layer whenever it changes, and the
 * watch sends commands back ([WearListenerService]). No polling on either side.
 * The data layer passes through Google Play services; that is declared in
 * docs/WEAR.md and the privacy text, with the F-Droid impact stated honestly.
 */
object WearBridge {
    const val STATE_PATH = "/sonin/state"
    const val CMD_PATH = "/sonin/cmd"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false
    private var lastPublished = ""

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val hub = app.hub
        scope.launch {
            combine(hub.connection.status, hub.connection.state) { status, state -> status to state }
                .collect { (status, state) -> publish(app, status, state) }
        }
    }

    private fun publish(
        context: Context,
        status: LinkStatus,
        state: io.github.omegadestroyer.pairfree.protocol.EarbudState,
    ) {
        val hub = context.hub
        val device: Paired? = when (status) {
            is LinkStatus.Connected -> status.device
            is LinkStatus.Connecting -> status.device
            is LinkStatus.Reconnecting -> status.device
            else -> hub.pairedEarbuds().firstOrNull { hub.qcyControlReleased(it.address) }
        }
        val released = device != null && status !is LinkStatus.Connected &&
            status !is LinkStatus.Connecting && status !is LinkStatus.Reconnecting
        val noiseModes = device?.let {
            WidgetOptions.noiseChoicesOrNull(context, it)?.map { choice -> choice.mode }?.distinct().orEmpty()
        }.orEmpty()
        val noiseValue = state.number(Command.ANC_MODE)
        val noise = noiseModes.firstOrNull { mode ->
            io.github.omegadestroyer.pairfree.ui.numberOf(Command.ANC_MODE, mode) == noiseValue
        }.orEmpty()
        val single = if (state.batteryLeft == null && state.batteryRight == null) {
            state.battery(Command.BATTERY_CASE)?.percent ?: -1
        } else -1

        val profile = device?.let { d ->
            hub.connection.profileStore(d.address)?.let { store ->
                io.github.omegadestroyer.pairfree.bluetooth.Profiles
                    .activeProfile(state, hub.connection.settings.value, store)?.name
            }
        }.orEmpty()
        // Every published field belongs in the signature, profile included:
        // a change missing here never reaches the watch.
        val signature = listOf(
            device?.address, device?.name, state.batteryLeft, state.batteryCase, state.batteryRight,
            single, noise, noiseModes.joinToString(","), state.switch(Command.GAME_MODE),
            profile, released, status is LinkStatus.Connected,
        ).joinToString("|")
        if (signature == lastPublished) return
        lastPublished = signature

        val request = PutDataMapRequest.create(STATE_PATH).apply {
            dataMap.putString("name", device?.name.orEmpty())
            dataMap.putString("address", device?.address.orEmpty())
            dataMap.putInt("left", state.batteryLeft ?: -1)
            dataMap.putInt("case", if (single >= 0) -1 else state.batteryCase ?: -1)
            dataMap.putInt("right", state.batteryRight ?: -1)
            dataMap.putInt("single", single)
            dataMap.putString("noise", noise)
            dataMap.putString("noiseModes", noiseModes.joinToString(","))
            dataMap.putInt("game", state.switch(Command.GAME_MODE)?.let { if (it) 1 else 0 } ?: -1)
            dataMap.putString("profile", profile)
            dataMap.putString("owner", when {
                device == null -> "none"
                released -> "pc"
                else -> "phone"
            })
            dataMap.putBoolean("connected", status is LinkStatus.Connected)
            dataMap.putLong("ts", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
    }
}
