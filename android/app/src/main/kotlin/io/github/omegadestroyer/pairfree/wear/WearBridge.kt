package io.github.omegadestroyer.pairfree.wear

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.Hub
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.widget.WidgetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    private var audioRetry: Job? = null
    private var audioRetryCount = 0

    /**
     * Starts publishing for [hub]. Called from the Hub's own construction,
     * never from Application.onCreate: starting the bridge must not be what
     * creates the Hub in a process that needs nothing else. A watch command
     * reaches the Hub through WearListenerService first, so the bridge is
     * running before any tile command is applied.
     */
    fun start(context: Context, hub: Hub) {
        if (started) return
        started = true
        val app = context.applicationContext
        // The control status alone cannot say when earbuds whose QCY channel
        // was released leave the phone for sound: that status is already Idle
        // and the last EarbudState is kept. Android's link broadcasts are the
        // event that makes us publish the empty state instead of stale battery.
        val links = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                publish(app, hub, hub.connection.status.value, hub.connection.state.value)
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED).apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(app, links, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            combine(hub.connection.status, hub.connection.state) { status, state -> status to state }
                .collect { (status, state) -> publish(app, hub, status, state) }
        }
    }

    /** Republishes after a local change such as forgetting the shown earbuds. */
    fun publishNow(context: Context, hub: Hub) {
        lastPublished = ""
        publish(context, hub, hub.connection.status.value, hub.connection.state.value)
    }

    private fun publish(
        context: Context,
        hub: Hub,
        status: LinkStatus,
        state: io.github.omegadestroyer.pairfree.protocol.EarbudState,
    ) {
        val connectedDevice = (status as? LinkStatus.Connected)?.device
        // A persisted QCY release only means control was let go once. It is
        // the PC state only while those earbuds are still connected to this
        // phone for sound; in their case or on another device they are gone.
        val releasedCandidate = if (connectedDevice == null) {
            hub.pairedEarbuds().firstOrNull { hub.qcyControlReleased(it.address) }
        } else null
        val releasedAudio = releasedCandidate?.let { hub.audio.connected(it.address) }
        if (releasedCandidate != null && releasedAudio == null) {
            scheduleAudioRetry(context, hub)
        } else {
            audioRetryCount = 0
        }
        val releasedDevice = releasedCandidate?.takeIf { releasedAudio == true }
        val device: Paired? = connectedDevice ?: releasedDevice
        val released = releasedDevice != null
        val present = device != null

        // Connecting, reconnecting, failed and idle publish no earbuds. The
        // kept EarbudState is a last reading, never proof of presence.
        val noiseModes = device?.let {
            WidgetOptions.noiseChoicesOrNull(context, it)?.map { choice -> choice.mode }?.distinct().orEmpty()
        }.orEmpty()
        val noiseValue = if (present) state.number(Command.ANC_MODE) else null
        val noise = noiseModes.firstOrNull { mode ->
            io.github.omegadestroyer.pairfree.ui.numberOf(Command.ANC_MODE, mode) == noiseValue
        }.orEmpty()
        val single = if (present && state.batteryLeft == null && state.batteryRight == null) {
            state.battery(Command.BATTERY_CASE)?.percent ?: -1
        } else -1
        val left = if (present) state.batteryLeft ?: -1 else -1
        val caseLevel = if (!present || single >= 0) -1 else state.batteryCase ?: -1
        val right = if (present) state.batteryRight ?: -1 else -1
        val game = if (present) state.switch(Command.GAME_MODE)?.let { if (it) 1 else 0 } ?: -1 else -1

        val profile = device?.let { d ->
            hub.connection.profileStore(d.address)?.let { store ->
                io.github.omegadestroyer.pairfree.bluetooth.Profiles
                    .activeProfile(state, hub.connection.settings.value, store)?.name
            }
        }.orEmpty()
        val owner = when {
            device == null -> "none"
            released -> "pc"
            else -> "phone"
        }
        // Every published field belongs in the signature, profile included:
        // a change missing here never reaches the watch.
        val signature = listOf(
            device?.address, device?.name, left, caseLevel, right,
            single, noise, noiseModes.joinToString(","), game,
            profile, owner, connectedDevice != null,
        ).joinToString("|")
        if (signature == lastPublished) return
        lastPublished = signature

        val request = PutDataMapRequest.create(STATE_PATH).apply {
            dataMap.putString("name", device?.name.orEmpty())
            dataMap.putString("address", device?.address.orEmpty())
            dataMap.putInt("left", left)
            dataMap.putInt("case", caseLevel)
            dataMap.putInt("right", right)
            dataMap.putInt("single", single)
            dataMap.putString("noise", noise)
            dataMap.putString("noiseModes", noiseModes.joinToString(","))
            dataMap.putInt("game", game)
            dataMap.putString("profile", profile)
            dataMap.putString("owner", owner)
            dataMap.putBoolean("connected", connectedDevice != null)
            dataMap.putLong("ts", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
    }

    /**
     * Audio profile proxies arrive asynchronously after process start, so a
     * released candidate can briefly be unknown. Publish disconnected first,
     * then recheck a few times; this is bounded startup settling, not polling.
     */
    private fun scheduleAudioRetry(context: Context, hub: Hub) {
        if (audioRetry?.isActive == true || audioRetryCount >= AUDIO_RETRY_LIMIT) return
        audioRetryCount++
        audioRetry = scope.launch {
            delay(AUDIO_RETRY_MS)
            publish(context, hub, hub.connection.status.value, hub.connection.state.value)
        }
    }

    private const val AUDIO_RETRY_MS = 1_500L
    private const val AUDIO_RETRY_LIMIT = 5
}
