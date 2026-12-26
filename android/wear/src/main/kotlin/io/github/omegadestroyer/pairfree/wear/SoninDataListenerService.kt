package io.github.omegadestroyer.pairfree.wear

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService

/**
 * Keeps the tile honest: when the phone publishes a new state on the data
 * layer, ask the system to re-render the tile at once. Without this the tile
 * kept showing the first state it was drawn with, because nothing told the
 * system the data behind it had changed. Event driven, no polling: this only
 * runs when the phone actually publishes a change.
 */
class SoninDataListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearLink.STATE_PATH) {
                TileService.getUpdater(this).requestUpdate(SoninTileService::class.java)
                return
            }
        }
    }
}
