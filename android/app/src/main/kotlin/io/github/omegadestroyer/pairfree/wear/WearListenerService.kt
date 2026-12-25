package io.github.omegadestroyer.pairfree.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.Profiles
import io.github.omegadestroyer.pairfree.bluetooth.UseProfile
import io.github.omegadestroyer.pairfree.hub
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.widget.ToggleKeys
import io.github.omegadestroyer.pairfree.widget.WidgetService
import io.github.omegadestroyer.pairfree.widget.WidgetTargets

/**
 * Commands from the watch, executed on the phone through the same short channel
 * as the widget and notification buttons (WidgetService). A profile that would
 * restart the earbuds is left pending for confirmation on the phone, exactly as
 * a notification button does; the watch reverts its optimistic state.
 */
class WearListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearBridge.CMD_PATH) return
        val command = event.data.decodeToString()
        val hub = hub
        val device = when (val status = hub.connection.status.value) {
            is LinkStatus.Connected -> status.device
            is LinkStatus.Connecting -> status.device
            is LinkStatus.Reconnecting -> status.device
            else -> WidgetTargets.forTile(this)
        } ?: return
        when {
            command == "cycle" -> WidgetService.cycleNoise(this, device.address)
            command.startsWith("noise:") -> WidgetService.setNoise(this, device.address, command.removePrefix("noise:"))
            command == "game" -> WidgetService.flipToggle(this, device.address, ToggleKeys.keyOf(Command.GAME_MODE))
            command.startsWith("profile:") -> {
                val profile = runCatching { UseProfile.valueOf(command.removePrefix("profile:")) }.getOrNull() ?: return
                val status = hub.connection.status.value
                if (status is LinkStatus.Connected && status.device.address == device.address) {
                    val settings = hub.connection.profileStore(device.address)?.load(profile) ?: Profiles.defaults(profile)
                    if (!Profiles.needsRestart(settings, hub.connection.state.value, hub.connection.settings.value)) {
                        hub.connection.applyProfile(profile, device.address)
                        return
                    }
                }
                hub.askProfile(device.address, profile)
            }
            command == "resume" -> {
                hub.clearQcyControlReleased(device.address)
                hub.connection.connect(device)
            }
        }
    }
}
