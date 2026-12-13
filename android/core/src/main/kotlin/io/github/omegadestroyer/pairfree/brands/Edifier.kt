package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierCommands
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierMessage
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierModel
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierModels
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierServices
import io.github.omegadestroyer.pairfree.protocol.edifier.EdifierTalk
import io.github.omegadestroyer.pairfree.protocol.widget.NoiseChoice
import kotlinx.io.IOException

/**
 * Edifier (Edifier Connect), written from the research in docs/edifier/. The 266 Bluetooth products of the app catalogue are
 * recognised by search or service UUID and by model name, and, as a fallback, by the brand word, so an unlisted product still
 * gets what its D8 fingerprint offers. The 3 USB-C products are catalogued only. Only the W820NB Plus has been tried on hardware.
 */
object EdifierSpec : BrandSpec(Brand.EDIFIER) {
    override val officialApp = "Edifier Connect"

    /** The words and confirmations of the brand's rows: data/edifier/rows.json, made into Kotlin by tools/gen_brand_rows.py (docs/ROWS_CLEANUP.md). */
    override val rows get() = io.github.omegadestroyer.pairfree.rows.EdifierRows.data

    override val offersRecording: Boolean get() = false

    /** The noise modes are decided by the D8 fingerprint the earbuds report once connected, so nothing is known offline. */
    override val mayHaveNoise: Boolean get() = true
    override fun noiseOffline(device: Paired): List<NoiseChoice>? = null

    private fun product(device: Paired): EdifierModel? =
        (EdifierModels.ALL.firstOrNull { it.name == device.model } ?: EdifierModels.fromName(device.name))?.takeIf { it.transport != listOf("usb") }

    override fun paired(address: String, name: String, uuids: List<String>): Paired? {
        val known = EdifierModels.fromUuids(uuids) ?: EdifierModels.fromName(name)
        if (known == null && !name.contains("Edifier", ignoreCase = true)) return null
        if (known != null && known.transport == listOf("usb")) return null
        // A USB-C product's name never pairs over Bluetooth, brand-word fallback included.
        if (EdifierModels.ALL.any { it.transport == listOf("usb") && it.names.any { n -> n.equals(name.trim(), ignoreCase = true) } }) return null
        val spp = known?.sppUuid?.takeIf { it.isNotEmpty() } ?: EdifierServices.SPP_UUID
        return Paired(address, name, brand, spp, known?.name)
    }

    override fun model(device: Paired, state: EarbudState): Model? =
        product(device)?.let {
            Model(it.name, it.names, "Edifier", form = when (it.kind) {
                "earbuds" -> Form.EARBUDS
                "speaker" -> Form.SPEAKER
                else -> Form.HEADPHONES
            })
        }

    override fun driver(device: Paired, host: DriverHost): BrandDriver = EdifierDriver(host, device, product(device))

    /**
     * BLE GATT first (as mEDIFIER does on Android), on the model's own command service and characteristics, then the classic serial
     * channel as a fallback where the product table lists one. Writes go out in 20-byte pieces, as the app chunks them, so a
     * long rename fits whatever MTU was agreed; the MTU asked for (64) covers the longest reply.
     */
    override suspend fun open(env: OpenEnv, device: Paired, driver: BrandDriver): ControlLink {
        val product = product(device)
        val service = EdifierServices.serviceOf(product)
        if (env.transport.hasLe && service != null) {
            val spec = GattSpec(GattUuids(
                service,
                product?.readUuid?.takeIf { it.isNotEmpty() } ?: EdifierServices.NOTIFY_UUID,
                product?.writeUuid?.takeIf { it.isNotEmpty() } ?: EdifierServices.WRITE_UUID,
                64,
            ), maxWriteBytes = 20)
            suspend fun openGatt(target: LeTarget): ControlLink? = try {
                env.hold(env.transport.gatt(target, spec, env.linkLog)).apply { connect() }
            } catch (e: IOException) {
                env.note("Edifier GATT service unavailable: ${e.message}")
                null
            }
            openGatt(env.transport.at(device.address))?.let { return it }
            if (env.transport.mayScan) {
                val found = env.transport.findNamedLe(product?.names ?: listOf(device.name), device.address, env.linkLog)
                if (found != null) openGatt(found)?.let { return it }
            }
        }
        if (product != null && product.sppUuid.isEmpty()) throw IOException("Edifier GATT service unavailable and this model has no serial link")
        return super.open(env, device, driver)
    }
}

private class EdifierDriver(host: DriverHost, device: Paired, private val product: EdifierModel?) : TalkDriver<EdifierMessage, EdifierTalk>(host) {
    /** The name and button modes to restore for this device: the earbuds forget both on power-off. */
    private val desired = EdifierDesiredSettings(host.textStore, device.address)

    /** The button modes' write number, for reading the mask a button change sets. */
    private val buttonSet: Int = EdifierCommands.ALL.firstOrNull { it.id == EdifierCommands.BUTTON_MODES }?.set ?: -1

    override fun talk(opened: ControlLink): EdifierTalk = EdifierTalk(product, desired)

    /**
     * The name and button modes the user sets are remembered for this device, so a power-off that resets them can
     * be undone on the next connect. Saved here, not in the session's [EdifierTalk.change]: the closed list calls
     * that for every option when it checks a message, so saving there would store enumerated values, not the user's.
     */
    override fun changeSetting(change: SettingChange) {
        val talk = talk ?: return
        val out = talk.change(change) ?: return
        if (change is SettingChange.Choice && change.key == "edifier_rename") desired.saveName(change.option)
        if (change is SettingChange.Toggle && change.key.startsWith("edifier_button_")) {
            out.firstOrNull { it.command == buttonSet }?.payload?.getOrNull(1)?.let { desired.saveButtons(it.toInt() and 0xFF) }
        }
        if (send(talk, out)) publish(talk)
    }

    override fun report(info: ReportInfo): String? {
        val active = talk ?: return null
        return buildString {
            reportHead(info)
            appendLine("Brand:           Edifier")
            appendLine("Model:           ${product?.name ?: "unknown"}")
            appendLine("Transport:       ${if (link is GattChannel) "BLE GATT" else "classic SPP"}")
            appendLine("Firmware:        ${active.state.firmware?.text ?: "unknown"}")
            appendLine("Battery:         ${active.state.batteryLeft ?: "unknown"}")
            for (group in active.groups) for (setting in group.settings) appendLine(setting.toString())
            val replies = active.replies
            if (replies.isNotEmpty()) {
                appendLine()
                appendLine("The last answer to each read PairFree made (command: payload as hex); the paired devices' list is left out:")
                reportReplies(replies)
            }
            reportApp(info)
        }
    }
}
