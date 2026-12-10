package io.github.omegadestroyer.pairfree.protocol.edifier

import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Fed
import io.github.omegadestroyer.pairfree.protocol.Pacing
import io.github.omegadestroyer.pairfree.protocol.SessionTalk
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.Value
import io.github.omegadestroyer.pairfree.protocol.toHex2

internal fun Byte.u8(): Int = toInt() and 0xFF
internal fun ByteArray.hex(): String = joinToString("") { it.toHex2() }

/**
 * Edifier's GATT services and the brand's own serial service, from the app's product table (data/edifier/commands.json).
 * Every W820NB variant uses the same notify/write characteristics; only the service differs per model.
 */
public object EdifierServices {
    /** The classic serial service the family uses (the base W820NB's own table entry leaves it blank, so the SPP fallback is unconfirmed for that model). */
    public const val SPP_UUID: String = "EDF00000-EDFE-DFED-FEDF-EDFEDFEDFEDF"
    /** The notify characteristic every W820NB variant uses, whatever its service. */
    public const val NOTIFY_UUID: String = "48090001-1a48-11e9-ab14-d663bd873d93"
    /** The write characteristic every W820NB variant uses, whatever its service. */
    public const val WRITE_UUID: String = "48090002-1a48-11e9-ab14-d663bd873d93"
    /** The tail every Edifier command service ends with (`4809????-1a48-...`). */
    public const val SERVICE_SUFFIX: String = "-1a48-11e9-ab14-d663bd873d93"

    /** The command service of each model in the table, from the app's product table (data/edifier/commands.json `models[].service`). */
    public val SERVICES: Map<String, String> = mapOf(
        "W820NB Plus" to "4809a501-1a48-11e9-ab14-d663bd873d93",
        "W820NB" to "48093801-1a48-11e9-ab14-d663bd873d93",
        "W820NB Double Gold" to "48097901-1a48-11e9-ab14-d663bd873d93",
    )

    /** The command service of [model], or null when the model is not in the table (an unlisted model still gets the generic fallback). */
    public fun serviceOf(model: EdifierModel?): String? = model?.let { SERVICES[it.name] }

    /** True when [uuid] is a service only Edifier's devices list: a command service of the `4809????` pattern, or the brand's serial service. */
    public fun isVendorService(uuid: String): Boolean =
        uuid.lowercase().endsWith(SERVICE_SUFFIX) || uuid.equals(SPP_UUID, ignoreCase = true)
}

/** The framing a message goes out as. v1 is the legacy serial framing the capture proves for the family; v2 is the BES framing of the W860NB Pro generation, which the app negotiates from the advertisement. */
public enum class EdifierFraming { V1, V2 }

/** One Edifier message: a command and its payload, framed when it goes out (the framing is negotiated, so the same message may go out as v1 or v2). */
public class EdifierMessage(public val command: Int, public val payload: ByteArray = byteArrayOf()) {
    override fun equals(other: Any?): Boolean =
        other is EdifierMessage && other.command == command && other.payload.contentEquals(payload)

    override fun hashCode(): Int = 31 * command + payload.contentHashCode()
    override fun toString(): String = "EdifierMessage(${command.toHex2()} ${payload.hex()})"
}

/**
 * Builds one frame for [command] and [payload]: v1 `AA LEN CMD PAYLOAD CHK_H CHK_L` with the 16-bit checksum
 * `(0x2019 + sum) & 0xFFFF`, or v2 `AA EC CMD LEN_H LEN_L PAYLOAD CRC` with the 1-byte sum, the payload XOR `0xA5` when [xor] is on.
 * (docs/edifier/PROTOCOL.md sections 4 and 8; the v2 checksum is a plain sum, confirmed by the HyperEars doc's worked examples.)
 */
internal fun edifierBuildFrame(framing: EdifierFraming, xor: Boolean, command: Int, payload: ByteArray): ByteArray {
    return if (framing == EdifierFraming.V1) {
        val out = ByteArray(payload.size + 5)
        out[0] = EdifierWire.FRAME_HEAD.toByte()
        out[1] = (1 + payload.size).toByte()
        out[2] = command.toByte()
        payload.copyInto(out, 3)
        var sum = EdifierWire.CHECKSUM_BASE
        for (i in 0 until payload.size + 3) sum += out[i].u8()
        val check = sum and 0xFFFF
        out[payload.size + 3] = (check shr 8).toByte()
        out[payload.size + 4] = check.toByte()
        out
    } else {
        val wire = if (xor) ByteArray(payload.size) { (payload[it].u8() xor EdifierWire.XOR_KEY).toByte() } else payload
        val out = ByteArray(wire.size + 6)
        out[0] = EdifierWire.FRAME_HEAD.toByte()
        out[1] = EdifierWire.V2_MARKER.toByte()
        out[2] = command.toByte()
        out[3] = (wire.size shr 8).toByte()
        out[4] = wire.size.toByte()
        wire.copyInto(out, 5)
        var sum = 0
        for (i in 0 until wire.size + 5) sum += out[i].u8()
        out[wire.size + 5] = sum.toByte()
        out
    }
}

/** One parsed reply: its command and its payload on the wire (still XOR-encrypted when the session uses v2 XOR), and whether it came as v2. */
internal class EdifierFrame(public val command: Int, public val payload: ByteArray, public val v2: Boolean)

/**
 * Splits a stream of bytes into Edifier replies, v1 or v2, dropping what cannot be a frame. The two framings are told apart by the
 * second byte: `0xEC` is v2, anything else is the v1 length. A frame that fails its checksum is dropped and the parser resynchronises
 * on the next byte. No Edifier frame is longer than about 40 bytes, so a claimed length over 64 is dropped at once.
 */
internal class EdifierParser {
    private val pending = mutableListOf<Byte>()

    public fun feed(bytes: ByteArray): List<EdifierFrame> {
        pending.addAll(bytes.toList())
        val frames = mutableListOf<EdifierFrame>()
        while (true) {
            val frame = take() ?: break
            frames.add(frame)
        }
        return frames
    }

    private fun take(): EdifierFrame? {
        while (pending.isNotEmpty() && pending[0].u8() != EdifierWire.REPLY_HEAD && pending[0].u8() != EdifierWire.REPLY_HEAD_ALT) pending.removeAt(0)
        if (pending.size < 2) return null
        return if (pending[1].u8() == EdifierWire.V2_MARKER) takeV2() else takeV1()
    }

    private fun takeV1(): EdifierFrame? {
        val total = pending[1].u8() + 4
        if (total > 64) {
            pending.removeAt(0)
            return take()
        }
        if (pending.size < total) return null
        var sum = EdifierWire.CHECKSUM_BASE
        for (i in 0 until total - 2) sum += pending[i].u8()
        val check = (pending[total - 2].u8() shl 8) or pending[total - 1].u8()
        if (sum and 0xFFFF != check) {
            pending.removeAt(0)
            return take()
        }
        val frame = EdifierFrame(pending[2].u8(), pending.subList(3, total - 2).toByteArray(), false)
        repeat(total) { pending.removeAt(0) }
        return frame
    }

    private fun takeV2(): EdifierFrame? {
        if (pending.size < 6) return null
        val length = (pending[3].u8() shl 8) or pending[4].u8()
        val total = length + 6
        if (total > 64) {
            pending.removeAt(0)
            return take()
        }
        if (pending.size < total) return null
        var sum = 0
        for (i in 0 until total - 1) sum += pending[i].u8()
        if (sum and 0xFF != pending[total - 1].u8()) {
            pending.removeAt(0)
            return take()
        }
        val frame = EdifierFrame(pending[2].u8(), pending.subList(5, total - 1).toByteArray(), true)
        repeat(total) { pending.removeAt(0) }
        return frame
    }
}

/**
 * One Edifier conversation (docs/edifier/PROTOCOL.md): the legacy serial protocol over BLE GATT or classic SPP, for the W820NB family.
 * Settings become writable after the matching read answers, and only where the D8 fingerprint says the model has them: the Plus's own D8 has
 * never been read, so nothing here assumes a fixed feature set. The framing is negotiated by trying v1 (the capture proves it for the family),
 * then v2 plaintext, then v2 XOR; the first valid reply locks it, and the battery reply tells v2 plaintext from v2 XOR (a percent over 100
 * that decrypts to one). Not tried on any device.
 */
public class EdifierTalk(model: EdifierModel?, private val desired: EdifierDesired? = null) : SessionTalk<EdifierMessage>() {
    private val parser = EdifierParser()
    private val outbox = mutableListOf<EdifierMessage>()
    private val values = mutableMapOf<Command, Value>()
    private val kept = linkedMapOf<String, ByteArray>()

    /** The last reply to each read, for the device report. */
    public val replies: Map<String, ByteArray> get() = kept

    private var framing = EdifierFraming.V1
    private var xor = false
    private var framingLocked = false

    private var battery: Int? = null
    private var firmware: String? = null
    private var deviceName: String? = null
    private var fingerprint: ByteArray? = null
    private var noiseMode: Int? = null
    private var ambientLevel: Int? = null
    private var gameMode: Boolean? = null
    private var ldac: Int? = null
    private var eqPreset: Int? = null
    private var promptVolume: Int? = null
    private var timerMinutes: Int? = null
    private var timerAnswered = false
    private var autoPowerOff: Boolean? = null
    private var buttonMask: Int? = null

    /** Whether the remembered name / button modes were already re-applied this connect: each goes out at most once. */
    private var reapplyNameSent = false
    private var reapplyButtonsSent = false

    override val state: EarbudState get() = EarbudState(values.toMap())
    override val pacing: Pacing = Pacing(replyMs = 500, gapMs = 150, startGapMs = 150)

    private fun cmd(id: String): EdifierCommand = EdifierCommands.ALL.first { it.id == id }
    private fun read(id: String, vararg payload: Int): EdifierMessage =
        EdifierMessage(cmd(id).get, payload.map { it.toByte() }.toByteArray())

    private fun write(id: String, vararg payload: Int): EdifierMessage =
        EdifierMessage(cmd(id).set ?: cmd(id).get, payload.map { it.toByte() }.toByteArray())

    private fun writeBytes(id: String, payload: ByteArray): EdifierMessage =
        EdifierMessage(cmd(id).set ?: cmd(id).get, payload)

    /** The opening reads, in the app's order: the battery first (its reply tells v2 plaintext from v2 XOR), then the D8 fingerprint that gates everything else. */
    override fun start(): List<EdifierMessage> = listOf(
        read(EdifierCommands.BATTERY),
        read(EdifierCommands.FINGERPRINT),
        read(EdifierCommands.MAC),
        read(EdifierCommands.FIRMWARE),
        read(EdifierCommands.NOISE_MODE),
        read(EdifierCommands.DEVICE_NAME),
        read(EdifierCommands.EQ_PRESET),
        read(EdifierCommands.GAME_MODE),
        read(EdifierCommands.BUTTON_MODES, 0x0A),
        read(EdifierCommands.LDAC),
        read(EdifierCommands.PROMPT_VOLUME),
        read(EdifierCommands.TIMER),
        read(EdifierCommands.AUTO_POWER_OFF),
        read(EdifierCommands.CUSTOM_EQ),
    )

    override fun poll(): List<EdifierMessage> = listOf(read(EdifierCommands.BATTERY))

    override fun bytes(message: EdifierMessage): ByteArray = edifierBuildFrame(framing, xor, message.command, message.payload)

    override fun replyMs(message: EdifierMessage): Long = when (message.command) {
        // No reply was captured for these two writes; their read-backs confirm them.
        cmd(EdifierCommands.PROMPT_VOLUME).set, cmd(EdifierCommands.AUTO_POWER_OFF).set -> 0
        else -> pacing.replyMs
    }

    override fun answers(sent: EdifierMessage, got: Any): Boolean = sent.command == got

    override fun describe(message: EdifierMessage): String? = "${message.command.toHex2()} ${message.payload.hex()}"

    /**
     * A message that went unanswered: the framing may be wrong, so the next one is tried and the opening reads go out again under it
     * (v1, then v2 plaintext, then v2 XOR). A valid reply locks the framing, so a later silence is just a lost reply.
     */
    override fun unanswered(sent: EdifierMessage): Boolean {
        if (framingLocked) return false
        when {
            framing == EdifierFraming.V1 -> framing = EdifierFraming.V2
            framing == EdifierFraming.V2 && !xor -> xor = true
            else -> return false
        }
        log?.invoke("Edifier: no answer as ${if (framing == EdifierFraming.V2 && xor) "v2 XOR" else if (framing == EdifierFraming.V2) "v2" else "v1"}; trying the next framing")
        outbox.addAll(start())
        return false
    }

    override fun takeOutbox(): List<EdifierMessage> = outbox.toList().also { outbox.clear() }

    override fun feed(bytes: ByteArray): Fed {
        val before = state
        val oldGroups = groups
        val answers = mutableListOf<Any>()
        for (frame in parser.feed(bytes)) {
            var payload = if (frame.v2 && xor) frame.payload.map { (it.u8() xor EdifierWire.XOR_KEY).toByte() }.toByteArray() else frame.payload
            if (!framingLocked) {
                framing = if (frame.v2) EdifierFraming.V2 else EdifierFraming.V1
                framingLocked = true
            }
            // The battery reply tells v2 plaintext from v2 XOR: a percent over 100 that decrypts to one.
            if (frame.v2 && !xor && frame.command == cmd(EdifierCommands.BATTERY).get && payload.size == 1 && payload[0].u8() > 100) {
                val decrypted = payload[0].u8() xor EdifierWire.XOR_KEY
                if (decrypted <= 100) {
                    xor = true
                    payload = payload.map { (it.u8() xor EdifierWire.XOR_KEY).toByte() }.toByteArray()
                }
            }
            read(frame.command, payload)
            answers.add(frame.command)
        }
        return Fed(state != before || groups != oldGroups, answers)
    }

    /** A write echo carries the value just set, in the same layout as the read: read it as the read. */
    private fun readCommand(command: Int): Int = when (command) {
        cmd(EdifierCommands.GAME_MODE).set -> cmd(EdifierCommands.GAME_MODE).get
        cmd(EdifierCommands.LDAC).set -> cmd(EdifierCommands.LDAC).get
        cmd(EdifierCommands.NOISE_MODE).set -> cmd(EdifierCommands.NOISE_MODE).get
        cmd(EdifierCommands.EQ_PRESET).set -> cmd(EdifierCommands.EQ_PRESET).get
        cmd(EdifierCommands.BUTTON_MODES).set -> cmd(EdifierCommands.BUTTON_MODES).get
        else -> command
    }

    private fun read(command: Int, payload: ByteArray) {
        kept[command.toHex2().uppercase()] = payload.copyOf()
        when (readCommand(command)) {
            cmd(EdifierCommands.BATTERY).get ->
                if (payload.size == 1 && payload[0].u8() <= 100) {
                    battery = payload[0].u8()
                    publishShared()
                }
            cmd(EdifierCommands.FINGERPRINT).get ->
                if (payload.size in 21..28) {
                    fingerprint = payload.copyOf()
                    publishShared()
                    maybeReapply()
                }
            cmd(EdifierCommands.FIRMWARE).get ->
                if (payload.size == 3) {
                    firmware = payload.joinToString(".") { it.u8().toString() }
                    publishShared()
                }
            cmd(EdifierCommands.NOISE_MODE).get ->
                if (payload.size >= 1 && payload[0].u8() in 1..3) {
                    noiseMode = payload[0].u8()
                    if (payload.size >= 2) ambientLevel = payload[1].u8() - 6
                    publishShared()
                }
            cmd(EdifierCommands.DEVICE_NAME).get -> if (payload.isNotEmpty()) {
                deviceName = payload.decodeToString()
                maybeReapply()
            }
            cmd(EdifierCommands.EQ_PRESET).get ->
                if (payload.size == 1 && payload[0].u8() in 0..6) eqPreset = payload[0].u8()
            cmd(EdifierCommands.GAME_MODE).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) {
                    gameMode = payload[0].u8() == 1
                    publishShared()
                }
            cmd(EdifierCommands.LDAC).get ->
                if (payload.size == 1 && payload[0].u8() in 0..2) ldac = payload[0].u8()
            cmd(EdifierCommands.PROMPT_VOLUME).get ->
                if (payload.size == 1 && payload[0].u8() in 0..15) promptVolume = payload[0].u8()
            cmd(EdifierCommands.TIMER).get ->
                if (payload.size >= 1 && payload[0].u8() == 0) {
                    timerAnswered = true
                    timerMinutes = if (payload.size >= 2) payload[1].u8() else null
                }
            cmd(EdifierCommands.AUTO_POWER_OFF).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) autoPowerOff = payload[0].u8() == 1
            cmd(EdifierCommands.BUTTON_MODES).get ->
                if (payload.size == 2 && payload[0].u8() == 0x0A) {
                    buttonMask = payload[1].u8() and 0x07
                    maybeReapply()
                }
            // The MAC (C8) and custom-EQ (68) replies are kept in `replies` for the device report; they need no row.
            // The D1/D2/CA/06/D6 replies are bare acknowledgements; their read-backs carry the value.
            else -> Unit
        }
    }

    /**
     * Re-applies the name and button modes PairFree remembers for this device, once per connect, when the earbuds
     * report something else: they forget both on power-off, and the official app never re-applies them. Only when
     * different: renaming may reboot the earbuds, so the same name must never go out twice. The fingerprint must
     * have arrived first (it gates both), and a write that never goes out is not retried this connect — the next
     * one tries again. Called when the fingerprint, the name, or the button modes arrive, so an out-of-order reply
     * still triggers it once all three are known.
     */
    private fun maybeReapply() {
        val wantedName = desired?.name()
        if (!reapplyNameSent && wantedName != null && deviceName != null && wantedName != deviceName &&
            wantedName.isNotEmpty() && renameLimit > 0 && wantedName.length <= renameLimit
        ) {
            reapplyNameSent = true
            outbox.add(writeBytes(EdifierCommands.DEVICE_NAME, wantedName.encodeToByteArray()))
            outbox.add(read(EdifierCommands.DEVICE_NAME))
            log?.invoke("Edifier: re-applying the remembered name")
        }
        val wantedButtons = desired?.buttons()
        if (!reapplyButtonsSent && wantedButtons != null && buttonMask != null && wantedButtons != buttonMask &&
            wantedButtons in 0..7 && hasButtons
        ) {
            reapplyButtonsSent = true
            outbox.add(write(EdifierCommands.BUTTON_MODES, 0x0A, wantedButtons))
            outbox.add(read(EdifierCommands.BUTTON_MODES, 0x0A))
            log?.invoke("Edifier: re-applying the remembered button modes")
        }
    }

    private fun publish(command: Command, value: Value) {
        values[command] = value
    }

    /** The shared settings, republished whenever a read or the fingerprint arrives: only where the D8 flags allow them. */
    private fun publishShared() {
        battery?.let { publish(Command.BATTERY_LEFT, Value.Number(it)) }
        firmware?.let { publish(Command.FIRMWARE_VERSION, Value.Text(it)) }
        if (gameMode != null && hasGameMode) publish(Command.GAME_MODE, Value.Switch(gameMode!!))
        if (noiseMode != null && hasAnc) publish(Command.ANC_MODE, Value.Number(noiseMode!! - 1))
    }

    // The D8 fingerprint (docs/edifier/PROTOCOL.md section 5.1): every feature is gated on its flags, and nothing is offered before it arrives.
    private fun d8(index: Int): Int? = fingerprint?.getOrNull(index)?.u8()
    private val hasAnc: Boolean get() = (d8(0) ?: 0) and 0x0F > 0
    private val hasPromptVolume: Boolean get() = (d8(17) ?: 0) and 0x10 != 0
    private val hasGameMode: Boolean get() = (d8(17) ?: 0) and 0x40 != 0
    private val hasLdac: Boolean get() = (d8(18) ?: 0) and 0x04 != 0
    private val hasAutoPowerOff: Boolean get() = (d8(8) ?: 0) > 0
    private val timerMaxMinutes: Int? get() = d8(9)?.takeIf { it > 0 }
    private val eqType: Int get() = d8(13) ?: 0
    private val hasButtons: Boolean get() = (d8(16) ?: 0) > 0 || (d8(20) ?: 0) and 0x08 != 0
    private val renameLimit: Int get() = when (d8(3)) {
        1 -> 24
        2 -> 30
        3 -> 29
        4 -> 35
        5 -> 30
        6 -> 24
        else -> 0
    }

    /** The EQ presets the D8 EQ type offers, in the order the D5/C4 index counts them (only type 1 is proven by the capture; the rest are the app's decoding). */
    private val eqPresetOptions: List<String> get() = when (eqType) {
        1 -> listOf("classic", "pop", "classical", "rock")
        2 -> listOf("classic", "pop", "classical", "rock", "dance", "blues")
        3 -> listOf("classic", "pop", "rock")
        4 -> listOf("classic", "pop", "classical", "rock", "custom")
        5, 6 -> listOf("surround", "game")
        else -> emptyList()
    }
    private val eqPresetName: String? get() = eqPresetOptions.getOrNull(eqPreset ?: -1)

    private val ldacOptions: List<String> get() = listOf("off", "48", "96")
    private val timerOptions: List<String> get() =
        listOf("off") + TIMER_MINUTES.filter { timerMaxMinutes == null || it <= timerMaxMinutes!! }.map(Int::toString)

    override val groups: List<SettingGroup> get() = buildList {
        if (noiseMode == 3 && ambientLevel != null) {
            add(SettingGroup("noise", SettingTab.HOME, listOf(Setting.Level("edifier_ambient_level", ambientLevel!!, -3, 3))))
        }
        val sound = mutableListOf<Setting>()
        if (eqPreset != null && eqType > 0) sound.add(Setting.Choice("edifier_eq_preset", eqPresetName, eqPresetOptions))
        if (ldac != null && hasLdac) sound.add(Setting.Choice("edifier_ldac", ldacOptions[ldac!!], ldacOptions))
        if (sound.isNotEmpty()) add(SettingGroup("sound_effects", SettingTab.SOUND, sound))
        val device = mutableListOf<Setting>()
        if (promptVolume != null && hasPromptVolume) device.add(Setting.Level("edifier_prompt_volume", promptVolume!!, 0, 15))
        if (timerAnswered && timerMaxMinutes != null) {
            device.add(Setting.Choice("edifier_timer", if (timerMinutes == null) "off" else timerMinutes.toString(), timerOptions))
        }
        if (autoPowerOff != null && hasAutoPowerOff) device.add(Setting.Toggle("edifier_auto_power_off", autoPowerOff!!))
        if (deviceName != null && renameLimit > 0) device.add(Setting.Text("edifier_rename", deviceName!!, renameLimit))
        if (device.isNotEmpty()) add(SettingGroup("connection", SettingTab.DEVICE, device))
        buttonMask?.let { mask ->
            if (hasButtons) add(SettingGroup("function_buttons", SettingTab.CONTROLS, listOf(
                Setting.Toggle("edifier_button_normal", mask and 0x01 != 0),
                Setting.Toggle("edifier_button_anc", mask and 0x02 != 0),
                Setting.Toggle("edifier_button_ambient", mask and 0x04 != 0),
            )))
        }
    }

    override fun set(command: Command, value: Int): List<EdifierMessage>? {
        if (command == Command.GAME_MODE && gameMode != null && hasGameMode && value in 0..1) {
            return listOf(write(EdifierCommands.GAME_MODE, value), read(EdifierCommands.GAME_MODE))
        }
        if (command == Command.ANC_MODE && noiseMode != null && hasAnc && value in 0..2) {
            val mode = value + 1
            val write = if (mode == 3) write(EdifierCommands.NOISE_MODE, mode, (ambientLevel ?: 0) + 6)
            else write(EdifierCommands.NOISE_MODE, mode)
            return listOf(write, read(EdifierCommands.NOISE_MODE))
        }
        return null
    }

    override fun change(change: SettingChange): List<EdifierMessage>? {
        if (change is SettingChange.Level && change.key == "edifier_prompt_volume" && promptVolume != null && hasPromptVolume && change.value in 0..15) {
            return listOf(write(EdifierCommands.PROMPT_VOLUME, change.value), read(EdifierCommands.PROMPT_VOLUME))
        }
        if (change is SettingChange.Level && change.key == "edifier_ambient_level" && noiseMode == 3 && ambientLevel != null && change.value in -3..3) {
            return listOf(write(EdifierCommands.NOISE_MODE, 3, change.value + 6), read(EdifierCommands.NOISE_MODE))
        }
        if (change is SettingChange.Choice && change.key == "edifier_eq_preset") {
            // "custom" is shown when the earbuds hold it, but its write (68, 6 bytes per band) is not known, so it cannot be picked.
            val index = eqPresetOptions.indexOf(change.option)
            if (index < 0 || change.option == "custom" || eqPreset == null || eqType <= 0) return null
            return listOf(write(EdifierCommands.EQ_PRESET, index), read(EdifierCommands.EQ_PRESET))
        }
        if (change is SettingChange.Choice && change.key == "edifier_ldac") {
            val index = ldacOptions.indexOf(change.option)
            if (index < 0 || ldac == null || !hasLdac) return null
            return listOf(write(EdifierCommands.LDAC, index), read(EdifierCommands.LDAC))
        }
        if (change is SettingChange.Choice && change.key == "edifier_timer") {
            if (!timerAnswered || timerMaxMinutes == null) return null
            if (change.option == "off") return listOf(write(EdifierCommands.TIMER_OFF), read(EdifierCommands.TIMER))
            val minutes = change.option.toIntOrNull() ?: return null
            if (minutes !in TIMER_MINUTES || minutes > timerMaxMinutes!!) return null
            return listOf(write(EdifierCommands.TIMER, 0x00, minutes), read(EdifierCommands.TIMER))
        }
        if (change is SettingChange.Toggle && change.key == "edifier_auto_power_off" && autoPowerOff != null && hasAutoPowerOff) {
            return listOf(write(EdifierCommands.AUTO_POWER_OFF, if (change.on) 1 else 0), read(EdifierCommands.AUTO_POWER_OFF))
        }
        if (change is SettingChange.Choice && change.key == "edifier_rename") {
            val name = change.option
            if (deviceName == null || renameLimit <= 0 || name.isEmpty() || name.length > renameLimit) return null
            return listOf(writeBytes(EdifierCommands.DEVICE_NAME, name.encodeToByteArray()), read(EdifierCommands.DEVICE_NAME))
        }
        if (change is SettingChange.Toggle && change.key.startsWith("edifier_button_")) {
            val bit = when (change.key) {
                "edifier_button_normal" -> 0x01
                "edifier_button_anc" -> 0x02
                "edifier_button_ambient" -> 0x04
                else -> return null
            }
            val mask = buttonMask ?: return null
            if (!hasButtons) return null
            val next = if (change.on) mask or bit else mask and bit.inv()
            return listOf(write(EdifierCommands.BUTTON_MODES, 0x0A, next), read(EdifierCommands.BUTTON_MODES, 0x0A))
        }
        return null
    }

    /**
     * The closed list: a message goes out only when it is one of the table's numbers, its payload fits the command, and it is
     * an opening read, the battery poll, or a write the current rows offer. 07 (reset), CE (power off), CF (re-pair), CD
     * (disconnect) and C2 (playback) are not in the table at all, so no message can name them.
     */
    override fun allowed(message: EdifierMessage): Boolean {
        val known = EdifierCommands.ALL.flatMap { listOfNotNull(it.get, it.set) }
        if (message.command !in known) return false
        if (!payloadFits(message)) return false
        if (start().any { it == message } || poll().any { it == message }) return true
        if (sharedWrites().any { it == message }) return true
        if (rowWrites().any { it == message }) return true
        // The rename is free text, so it cannot be enumerated from the rows: check it directly.
        if (message.command == (cmd(EdifierCommands.DEVICE_NAME).set ?: -1) && deviceName != null && renameLimit > 0) {
            val text = message.payload.decodeToString()
            if (text.isNotEmpty() && text.length <= renameLimit) return true
        }
        // The re-applied button modes: the stored desired mask, which the rows enumerate only one bit at a time,
        // so a mask that differs in two or three bits is not among them.
        if (message.command == (cmd(EdifierCommands.BUTTON_MODES).set ?: -1) && message.payload.size == 2 &&
            message.payload[0].u8() == 0x0A && buttonMask != null && hasButtons &&
            message.payload[1].u8() and 0x07 == (desired?.buttons() ?: -1)
        ) return true
        return false
    }

    private fun payloadFits(message: EdifierMessage): Boolean = when (message.command) {
        cmd(EdifierCommands.BUTTON_MODES).get -> message.payload.size == 1 && message.payload[0].u8() == 0x0A
        cmd(EdifierCommands.BUTTON_MODES).set -> message.payload.size == 2 && message.payload[0].u8() == 0x0A
        cmd(EdifierCommands.NOISE_MODE).set -> message.payload.size in 1..2 && message.payload[0].u8() in 1..3 &&
            (message.payload.size == 1 || message.payload[1].u8() in 3..9)
        cmd(EdifierCommands.TIMER).set -> message.payload.size == 2 && message.payload[0].u8() == 0x00 && message.payload[1].u8() in TIMER_MINUTES
        cmd(EdifierCommands.DEVICE_NAME).set -> message.payload.isNotEmpty()
        cmd(EdifierCommands.PROMPT_VOLUME).set -> message.payload.size == 1 && message.payload[0].u8() in 0..15
        cmd(EdifierCommands.AUTO_POWER_OFF).set -> message.payload.size == 1 && message.payload[0].u8() in 0..1
        cmd(EdifierCommands.GAME_MODE).set, cmd(EdifierCommands.LDAC).set, cmd(EdifierCommands.EQ_PRESET).set ->
            message.payload.size == 1
        else -> message.payload.isEmpty()
    }

    private fun sharedWrites(): List<EdifierMessage> = listOf(
        set(Command.GAME_MODE, 0), set(Command.GAME_MODE, 1),
        set(Command.ANC_MODE, 0), set(Command.ANC_MODE, 1), set(Command.ANC_MODE, 2),
    ).filterNotNull().flatten()

    private fun rowWrites(): List<EdifierMessage> = groups.flatMap { group ->
        group.settings.flatMap { setting ->
            when (setting) {
                is Setting.Toggle -> listOf(true, false).mapNotNull { change(SettingChange.Toggle(setting.key, it)) }.flatten()
                is Setting.Choice -> setting.options.mapNotNull { change(SettingChange.Choice(setting.key, it)) }.flatten()
                is Setting.Level -> (setting.min..setting.max).mapNotNull { change(SettingChange.Level(setting.key, it)) }.flatten()
                else -> emptyList()
            }
        }
    }

    private companion object {
        /** The shutdown timer's minutes, as the D1 write takes them. */
        val TIMER_MINUTES: List<Int> = listOf(5, 15, 30, 60, 180)
    }
}
