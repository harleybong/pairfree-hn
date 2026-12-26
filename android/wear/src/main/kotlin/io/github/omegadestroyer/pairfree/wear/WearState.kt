package io.github.omegadestroyer.pairfree.wear

import android.content.Context
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** State the phone publishes on /sonin/state; the watch only displays it. */
data class WearState(
    val name: String = "",
    val address: String = "",
    val left: Int = -1,
    val caseLevel: Int = -1,
    val right: Int = -1,
    val single: Int = -1,
    val noise: String = "",
    val noiseModes: List<String> = emptyList(),
    val game: Int = -1,
    val profile: String = "",
    val owner: String = "none",
    val connected: Boolean = false,
) {
    // A name and battery alone are only a stale data item. Earbuds are present
    // only when the phone confirms the control channel, or confirms sound is
    // still on the phone while control is released to the PC.
    val hasEarbuds: Boolean get() = name.isNotEmpty() && (connected || owner == "pc")
}

object WearLink {
    const val STATE_PATH = "/sonin/state"
    const val CMD_PATH = "/sonin/cmd"

    fun states(context: Context): Flow<WearState> = callbackFlow {
        val client = Wearable.getDataClient(context)
        client.dataItems.addOnSuccessListener { items ->
            for (item in items) if (item.uri.path == STATE_PATH) trySend(read(DataMapItem.fromDataItem(item).dataMap))
            items.release()
        }
        val listener = DataClient.OnDataChangedListener { events: DataEventBuffer ->
            for (event in events) {
                if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == STATE_PATH) {
                    trySend(read(DataMapItem.fromDataItem(event.dataItem).dataMap))
                }
            }
        }
        client.addListener(listener)
        awaitClose { client.removeListener(listener) }
    }

    internal fun read(map: com.google.android.gms.wearable.DataMap): WearState = WearState(
        name = map.getString("name").orEmpty(),
        address = map.getString("address").orEmpty(),
        left = map.getInt("left", -1),
        caseLevel = map.getInt("case", -1),
        right = map.getInt("right", -1),
        single = map.getInt("single", -1),
        noise = map.getString("noise").orEmpty(),
        noiseModes = map.getString("noiseModes").orEmpty().split(",").filter { it.isNotEmpty() },
        game = map.getInt("game", -1),
        profile = map.getString("profile").orEmpty(),
        owner = map.getString("owner").orEmpty().ifEmpty { "none" },
        connected = map.getBoolean("connected"),
    )

    /** Sends one command to the phone node; the phone executes it on the earbuds. */
    fun send(context: Context, command: String) {
        val messageClient = Wearable.getMessageClient(context)
        Wearable.getNodeClient(context).connectedNodes.addOnSuccessListener { nodes ->
            for (node in nodes) messageClient.sendMessage(node.id, CMD_PATH, command.toByteArray())
        }
    }
}
