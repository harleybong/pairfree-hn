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
 * Almost every product uses the same notify/write characteristics; only the service differs per model, and 13 old
 * Qualcomm-chip models carry their own read/write pair.
 */
public object EdifierServices {
    /** The classic serial service most of the catalogue uses; a product whose table entry leaves it blank has no SPP fallback. */
    public const val SPP_UUID: String = "EDF00000-EDFE-DFED-FEDF-EDFEDFEDFEDF"
    /** The notify characteristic almost every product uses, whatever its service. */
    public const val NOTIFY_UUID: String = "48090001-1a48-11e9-ab14-d663bd873d93"
    /** The write characteristic almost every product uses, whatever its service. */
    public const val WRITE_UUID: String = "48090002-1a48-11e9-ab14-d663bd873d93"
    /** The tail every Edifier command service ends with (`4809????-1a48-...`). */
    public const val SERVICE_SUFFIX: String = "-1a48-11e9-ab14-d663bd873d93"

    /** The command service of [model], or null when the model is unknown or USB-only. */
    public fun serviceOf(model: EdifierModel?): String? = model?.service?.takeIf { it.isNotEmpty() }

    /** True when [uuid] is a service only Edifier's devices list: a command service of the `4809????` pattern, the brand's serial service, or a catalogue search UUID. */
    public fun isVendorService(uuid: String): Boolean =
        uuid.lowercase().endsWith(SERVICE_SUFFIX) || uuid.equals(SPP_UUID, ignoreCase = true) ||
            EdifierModels.ALL.any { it.searchUuid.equals(uuid, ignoreCase = true) }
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
 * One Edifier conversation (docs/edifier/PROTOCOL.md): the Edifier Connect command stack over BLE GATT or classic SPP, for every
 * product in the app's table. Settings become writable after the matching read answers, and only where the D8 fingerprint says the
 * model has them, so nothing here assumes a fixed feature set. The framing is negotiated by trying v1, then v2 plaintext, then v2
 * XOR; the first valid reply locks it, and the battery reply tells v2 plaintext from v2 XOR (a percent over 100 that decrypts to
 * one). Only the W820NB Plus has been tried on hardware.
 */
public class EdifierTalk(private val model: EdifierModel?, private val desired: EdifierDesired? = null) : SessionTalk<EdifierMessage>() {
    private val parser = EdifierParser()
    private val outbox = mutableListOf<EdifierMessage>()
    private val values = mutableMapOf<Command, Value>()
    private val kept = linkedMapOf<String, ByteArray>()

    /** The last reply to each read, for the device report. */
    public val replies: Map<String, ByteArray> get() = kept

    // Upstream 0.45's per-model hint only chooses the first attempt; every
    // framing is still tried before giving up, and a valid reply locks it.
    private val framingAttempts: List<Pair<EdifierFraming, Boolean>> = run {
        val hint = EdifierExpansion045.firstFraming(model?.name)?.let {
            it to (it == EdifierFraming.V2 && EdifierExpansion045.expectsXor(model?.name))
        }
        listOfNotNull(hint, EdifierFraming.V1 to false, EdifierFraming.V2 to false, EdifierFraming.V2 to true).distinct()
    }
    private var framingAttempt = 0
    private var framing = framingAttempts[0].first
    private var xor = framingAttempts[0].second
    private var framingLocked = false

    private var battery: Int? = null
    private var batteryRight: Int? = null
    private var batteryCase: Int? = null
    private var ancIndex: Int? = null
    private var multipointIndex: Int? = null
    private var multipoint: Boolean? = null
    private var lhdc: Int? = null
    private var wearIndex: Int? = null
    private var wear: Boolean? = null
    private var led: Boolean? = null
    private var promptKey: Boolean? = null
    private var windNoise: Boolean? = null
    private var sceneIndex: Int? = null
    private var sceneValue: Int? = null
    private var sceneMenuBytes: List<Int> = emptyList()
    private var hdIndex: Int? = null
    private var hdValue: Int? = null
    private var hdValue2: Int? = null
    private var tapIndex: Int? = null
    private var tapValue: Int? = null
    private var tapSport: Int? = null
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
    private val controlValues = mutableMapOf<Int, Int>()
    private var controlReadsSent = false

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
    override fun start(): List<EdifierMessage> = listOfNotNull(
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
        read(EdifierCommands.PHONE_AUDIO_DECODING_QUERY),
        // The TWS state is only read where the catalogue says the product is TWS: a
        // headphone such as the W820NB Plus has one battery, read above, and no case.
        read(EdifierCommands.TWS_STATE).takeIf { model == null || model.tws },
        read(EdifierCommands.MULTIPOINT),
        read(EdifierCommands.LHDC),
        read(EdifierCommands.WEAR_DETECTION),
        read(EdifierCommands.LED),
        read(EdifierCommands.PROMPT_KEY),
        read(EdifierCommands.WIND_NOISE),
        read(EdifierCommands.HD_CODEC),
        read(EdifierCommands.TAP_SENSITIVITY),
    )

    override fun poll(): List<EdifierMessage> =
        listOf(read(if (isTws) EdifierCommands.TWS_STATE else EdifierCommands.BATTERY))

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
        framingAttempt++
        if (framingAttempt >= framingAttempts.size) return false
        framing = framingAttempts[framingAttempt].first
        xor = framingAttempts[framingAttempt].second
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
            read(frame.command, payload, frame.v2)
            answers.add(frame.command)
        }
        return Fed(state != before || groups != oldGroups, answers)
    }

    /** A write echo carries the value just set, in the same layout as the read: read it as the read. */
    private fun readCommand(command: Int): Int = when (command) {
        cmd(EdifierCommands.LDAC).set -> cmd(EdifierCommands.LDAC).get
        cmd(EdifierCommands.NOISE_MODE).set -> cmd(EdifierCommands.NOISE_MODE).get
        cmd(EdifierCommands.EQ_PRESET).set -> cmd(EdifierCommands.EQ_PRESET).get
        cmd(EdifierCommands.BUTTON_MODES).set -> cmd(EdifierCommands.BUTTON_MODES).get
        cmd(EdifierCommands.MULTIPOINT).set -> cmd(EdifierCommands.MULTIPOINT).get
        cmd(EdifierCommands.LHDC).set -> cmd(EdifierCommands.LHDC).get
        cmd(EdifierCommands.WEAR_DETECTION).set -> cmd(EdifierCommands.WEAR_DETECTION).get
        cmd(EdifierCommands.LED).set -> cmd(EdifierCommands.LED).get
        cmd(EdifierCommands.PROMPT_KEY).set -> cmd(EdifierCommands.PROMPT_KEY).get
        cmd(EdifierCommands.WIND_NOISE).set -> cmd(EdifierCommands.WIND_NOISE).get
        cmd(EdifierCommands.HD_CODEC).set -> cmd(EdifierCommands.HD_CODEC).get
        cmd(EdifierCommands.TAP_SENSITIVITY).set -> cmd(EdifierCommands.TAP_SENSITIVITY).get
        else -> command
    }

    private fun read(command: Int, payload: ByteArray, v2: Boolean = false) {
        kept[command.toHex2().uppercase()] = payload.copyOf()
        // The 09 write echo is [scene, menu...], not the 08 read's [scene, supportIndex, menu...]: reading it as
        // the read would overwrite the supportIndex with the menu byte.
        if (command == (cmd(EdifierCommands.GAME_MODE).set ?: -1)) {
            if (payload.isNotEmpty()) {
                sceneValue = payload[0].u8()
                sceneMenuBytes = payload.drop(1).map { it.u8() }
                gameMode = scenePairs.firstOrNull { it.first == sceneValue }?.second == "game" ||
                    (sceneIndex == null && sceneValue == 1)
                publishShared()
            }
            return
        }
        when (readCommand(command)) {
            cmd(EdifierCommands.BATTERY).get ->
                if (payload.size == 1 && payload[0].u8() <= 100) {
                    battery = payload[0].u8()
                    publishShared()
                }
            // A known single-battery product has no TWS parts to read from this reply.
            cmd(EdifierCommands.TWS_STATE).get -> if (payload.size >= 3 && (model == null || model.tws)) {
                val peer = payload[0].u8()
                if (peer == 4 || peer == 5) {
                    if (payload.size >= 4 && payload[3].u8() <= 100) battery = payload[3].u8()
                } else {
                    if (peer != 2 && payload[1].u8() <= 100) battery = payload[1].u8()
                    if (peer != 1 && payload[2].u8() <= 100) batteryRight = payload[2].u8()
                    if (payload.size >= 4 && payload[3].u8() <= 100) batteryCase = payload[3].u8()
                }
                publishShared()
            }
            cmd(EdifierCommands.FINGERPRINT).get ->
                if (payload.size in 21..28) {
                    fingerprint = payload.copyOf()
                    publishShared()
                    maybeReapply()
                    if (!controlReadsSent && model?.name?.startsWith("W820NB") != true) {
                        controlReadsSent = true
                        for (group in EdifierControl.groups(d8(16) ?: 0)) {
                            outbox.add(read(EdifierCommands.BUTTON_MODES, group.combine))
                        }
                    }
                }
            cmd(EdifierCommands.FIRMWARE).get ->
                if (payload.size == 3) {
                    firmware = payload.joinToString(".") { it.u8().toString() }
                    publishShared()
                }
            cmd(EdifierCommands.NOISE_MODE).get -> if (payload.isNotEmpty()) {
                if (v2 && payload.size >= 2) {
                    ancIndex = payload[0].u8()
                    noiseMode = payload[1].u8()
                    if (payload.size >= 3) ambientLevel = payload[2].u8()
                } else {
                    noiseMode = payload[0].u8()
                    if (payload.size >= 2) ambientLevel = payload[1].u8()
                }
                publishShared()
            }
            cmd(EdifierCommands.DEVICE_NAME).get -> if (payload.isNotEmpty()) {
                deviceName = payload.decodeToString()
                maybeReapply()
            }
            cmd(EdifierCommands.EQ_PRESET).get ->
                if (payload.isNotEmpty() && payload[0].u8() in 0..15) eqPreset = payload[0].u8()
            cmd(EdifierCommands.GAME_MODE).get -> if (payload.isNotEmpty()) {
                sceneValue = payload[0].u8()
                if (payload.size >= 2) sceneIndex = payload[1].u8()
                sceneMenuBytes = payload.drop(2).map { it.u8() }
                gameMode = scenePairs.firstOrNull { it.first == sceneValue }?.second == "game" ||
                    (sceneIndex == null && sceneValue == 1)
                publishShared()
            }
            cmd(EdifierCommands.LDAC).get ->
                if (payload.size == 1 && payload[0].u8() in 0..2) ldac = payload[0].u8()
            cmd(EdifierCommands.PROMPT_VOLUME).get ->
                if (payload.size == 1 && payload[0].u8() in 0..15) promptVolume = payload[0].u8()
            cmd(EdifierCommands.TIMER).get -> if (payload.isNotEmpty()) {
                // Big-endian minutes; some firmwares answer in seconds, which the app's patch divides by 60
                // from 600 up. The write stays in minutes, as the app builds it.
                val raw = if (payload.size >= 2) (payload[0].u8() shl 8) or payload[1].u8() else payload[0].u8()
                timerAnswered = true
                timerMinutes = when {
                    raw == 0 -> null
                    raw >= 600 -> raw / 60
                    else -> raw
                }
            }
            cmd(EdifierCommands.AUTO_POWER_OFF).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) autoPowerOff = payload[0].u8() == 1
            cmd(EdifierCommands.BUTTON_MODES).get -> if (payload.size >= 2) {
                if (payload[0].u8() == 0x0A && model?.name?.startsWith("W820NB") == true) {
                    buttonMask = payload[1].u8() and 0x07
                    maybeReapply()
                } else {
                    controlValues[payload[0].u8()] = payload[1].u8()
                }
            }
            cmd(EdifierCommands.MULTIPOINT).get -> if (payload.size >= 2 && payload[1].u8() in 0..1) {
                multipointIndex = payload[0].u8()
                multipoint = payload[1].u8() == 1
                publishShared()
            }
            cmd(EdifierCommands.LHDC).get ->
                if (payload.size == 1 && payload[0].u8() in 0..3) lhdc = payload[0].u8()
            cmd(EdifierCommands.WEAR_DETECTION).get -> if (payload.size >= 2 && payload[1].u8() in 0..2) {
                wearIndex = payload[0].u8()
                wear = payload[1].u8() != 0
                publishShared()
            }
            cmd(EdifierCommands.LED).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) led = payload[0].u8() == 1
            cmd(EdifierCommands.PROMPT_KEY).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) promptKey = payload[0].u8() == 1
            cmd(EdifierCommands.WIND_NOISE).get ->
                if (payload.size == 1 && payload[0].u8() in 0..1) windNoise = payload[0].u8() == 1
            cmd(EdifierCommands.HD_CODEC).get -> if (payload.size >= 2) {
                hdIndex = payload[0].u8()
                hdValue = payload[1].u8()
                hdValue2 = if (payload.size >= 3) payload[2].u8() else null
            }
            cmd(EdifierCommands.TAP_SENSITIVITY).get -> if (payload.isNotEmpty()) {
                if (payload.size == 1) {
                    tapIndex = null
                    tapValue = payload[0].u8()
                    tapSport = null
                } else {
                    tapIndex = payload[0].u8()
                    tapValue = payload[1].u8()
                    tapSport = if (payload.size >= 3) payload[2].u8() else null
                }
            }
            // The MAC (C8) and phone-audio-decoding (68, decimal 104) replies are kept in `replies` for the device report; they need no row.
            // The real custom EQ (query 43, set 44, reset 45, switch 46, name 47) is not sent: its 43 reply parser is not decompiled.
            // The D1/D2/CA/06/D6 replies are bare acknowledgements; their read-backs carry the value.
            else -> Unit
        }
    }

    /**
     * Re-applies the name and button modes PairFree remembers for this device, once per connect, when the earbuds
     * report something else: they forget both on power-off, and the official app never re-applies them. Only when
     * different: renaming may reboot the earbuds, so the same name must never go out twice. The fingerprint must
     * have arrived first (it gates both), and a write that never goes out is not retried this connect: the next
     * one tries again. Called when the fingerprint, the name, or the button modes arrive, so an out-of-order reply
     * still triggers it once all three are known.
     */
    private fun maybeReapply() {
        // Only the W820NB family is known to forget name and buttons on power-off.
        if (model?.name?.startsWith("W820NB") != true) return
        val wantedName = desired?.name()
        if (!reapplyNameSent && wantedName != null && deviceName != null && wantedName != deviceName &&
            renameFits(wantedName)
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

    private val isSpeaker: Boolean get() = model?.kind == "speaker"

    /**
     * True where the product is TWS earbuds, by the catalogue or by the D8 fingerprint:
     * only then are there left, right and case batteries. Headphones and speakers have
     * the one battery the D0 read reports, so a TWS state reply never adds parts to them.
     */
    private val isTws: Boolean get() = model?.tws == true || (model == null && (d8(0) ?: 0) and 0x80 != 0)
    private fun searchIs(vararg uuids: String): Boolean = uuids.any { it.equals(model?.searchUuid, ignoreCase = true) }

    /** The name fits the D8 limit in UTF-8 bytes, not characters: a multibyte name can be short and still too long on the wire. */
    private fun renameFits(name: String): Boolean =
        name.isNotEmpty() && renameLimit > 0 && name.encodeToByteArray().size <= renameLimit

    private fun publish(command: Command, value: Value) {
        values[command] = value
    }

    /** The shared settings, republished whenever a read or the fingerprint arrives: only where the D8 flags allow them. */
    private fun publishShared() {
        // PatchManager hides the S3000MKII's battery and rounds the Atom Lace's on firmware 1.0.0.
        if (!searchIs("00006c00-0000-1000-8000-00805f9b34fb")) {
            battery?.let {
                val shown = if (searchIs("00004e01-0000-1000-8000-00805f9b34fb") && firmware == "1.0.0") ((it + 5) / 10) * 10 else it
                publish(Command.BATTERY_LEFT, Value.Number(shown.coerceAtMost(100)))
            }
        }
        // Right and case only where the product is TWS (see isTws): they may have been
        // stored before the fingerprint arrived, and publishShared runs again then.
        if (isTws) {
            batteryRight?.let { publish(Command.BATTERY_RIGHT, Value.Number(it)) }
            batteryCase?.let { publish(Command.BATTERY_CASE, Value.Number(it)) }
        }
        firmware?.let { publish(Command.FIRMWARE_VERSION, Value.Text(it)) }
        if (gameMode != null && hasGameMode) publish(Command.GAME_MODE, Value.Switch(gameMode!!))
        if (multipoint != null && hasMultipoint) publish(Command.MULTIPOINT, Value.Switch(multipoint!!))
        if (wear != null && hasWear) publish(Command.IN_EAR_DETECTION, Value.Switch(wear!!))
        ancCategory?.let { publish(Command.ANC_MODE, Value.Number(when (it) { "off" -> 0; "ambient" -> 2; else -> 1 })) }
    }

    // The D8 fingerprint (docs/edifier/PROTOCOL.md section 5.1): every feature is gated on its flags, and nothing is offered before it arrives.
    private fun d8(index: Int): Int? = fingerprint?.getOrNull(index)?.u8()
    private val hasAnc: Boolean get() = !isSpeaker && ((d8(0) ?: 0) and 0x0F > 0 || ancIndex != null)
    private val hasPromptVolume: Boolean get() = (d8(17) ?: 0) and 0x10 != 0
    private val hasGameMode: Boolean get() = !isSpeaker && (d8(17) ?: 0) and 0x40 != 0
    private val hasLdac: Boolean get() = (d8(18) ?: 0) and 0x04 != 0
    private val hasLhdc: Boolean get() = (d8(18) ?: 0) and 0x02 != 0
    private val hasMultipoint: Boolean get() = (d8(20) ?: 0) and 0x80 != 0
    private val hasWear: Boolean get() = !isSpeaker && (d8(17) ?: 0) and 0x04 != 0
    // The app's patch hides the LED (and find, which PairFree does not offer) on speakers.
    private val hasLed: Boolean get() = !isSpeaker && (d8(17) ?: 0) and 0x01 != 0
    private val hasWindNoise: Boolean get() = !isSpeaker && (d8(18) ?: 0) and 0x10 != 0
    private val hasPromptKey: Boolean get() = (d8(17) ?: 0) and 0x02 != 0
    private val hasHdCodec: Boolean get() = (d8(22) ?: 0) and 0x01 != 0
    private val hasTap: Boolean get() = !isSpeaker && (d8(17) ?: 0) and 0x08 != 0
    private val hasAutoPowerOff: Boolean get() = (d8(8) ?: 0) > 0
    private val timerIndex: Int get() = d8(9) ?: 0
    private val timerMinuteOptions: List<Int> get() = when (timerIndex) {
        1 -> listOf(10, 20, 30, 60, 90)
        2 -> listOf(5, 15, 30, 60, 180)
        else -> emptyList()
    }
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

    /** The EQ presets the D8 EQ index offers, as wire value to row option (getEQBean in the app; all 65 indexes from getEQBean). */
    private val eqPresetPairs: List<Pair<Int, String>> get() = eqPresetPairsA() ?: eqPresetPairsB() ?: eqPresetPairsC() ?: emptyList()

    private fun eqPresetPairsA(): List<Pair<Int, String>>? = when (eqType) {
        1 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock")
        2 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "dance", 5 to "blues")
        3 -> listOf(0 to "classic", 1 to "pop", 2 to "rock")
        4 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "custom")
        6 -> listOf(0 to "standard", 1 to "surround", 2 to "game")
        7 -> listOf(0 to "classic", 1 to "dynamic", 2 to "custom")
        8 -> listOf(0 to "classic", 1 to "dynamic", 2 to "surround", 3 to "custom")
        9 -> listOf(0 to "classic", 1 to "hifi", 2 to "stax")
        10 -> listOf(0 to "classic", 1 to "monitor", 2 to "dynamic", 3 to "vocal", 4 to "custom")
        12 -> listOf(0 to "music", 1 to "game", 2 to "movie", 3 to "custom")
        14 -> listOf(0 to "music", 1 to "game", 2 to "movie")
        15 -> listOf(0 to "music", 1 to "movie", 2 to "game", 3 to "custom")
        16 -> listOf(0 to "classic", 1 to "monitor", 2 to "dynamic", 3 to "vocal", 4 to "custom")
        17 -> listOf(0 to "classic", 1 to "bass_boost")
        18 -> listOf(0 to "classic", 1 to "monitor", 2 to "game", 3 to "vocal", 4 to "custom")
        19 -> listOf(0 to "music", 1 to "monitor", 2 to "game", 3 to "movie", 4 to "custom")
        20 -> listOf(0 to "classic", 1 to "pop", 2 to "bass_boost")
        else -> null
    }

    private fun eqPresetPairsB(): List<Pair<Int, String>>? = when (eqType) {
        21 -> listOf(0 to "movie", 1 to "music", 2 to "news", 3 to "game", 4 to "custom")
        22 -> listOf(0 to "original", 1 to "dynamic", 2 to "monitor", 3 to "custom")
        23 -> listOf(0 to "original", 1 to "dynamic", 2 to "electrostatic", 3 to "custom")
        24 -> listOf(0 to "classic", 1 to "dynamic", 2 to "custom")
        25 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "custom")
        26 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "movie")
        27 -> listOf(0 to "classic", 1 to "classical", 2 to "bass_boost", 3 to "rock", 4 to "custom")
        28 -> listOf(0 to "music", 1 to "game", 2 to "movie", 3 to "outdoor")
        29 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost")
        30 -> listOf(0 to "monitor", 1 to "music", 2 to "custom")
        31 -> listOf(0 to "classic", 1 to "dynamic", 2 to "vocal", 3 to "heavy_bass")
        32 -> listOf(0 to "classic", 1 to "dynamic", 2 to "vocal", 3 to "custom")
        33 -> listOf(0 to "pop", 1 to "classical", 2 to "rock", 3 to "custom")
        34 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "custom")
        35 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "movie", 5 to "custom")
        36 -> listOf(0 to "classic", 1 to "dynamic", 2 to "vocal", 3 to "bass_boost", 4 to "treble_boost")
        37 -> listOf(0 to "classic", 1 to "dynamic", 2 to "vocal", 3 to "bass_boost", 4 to "treble_boost", 5 to "custom")
        else -> null
    }

    private fun eqPresetPairsC(): List<Pair<Int, String>>? = when (eqType) {
        38 -> listOf(0 to "concert", 1 to "theatre", 2 to "hifi_live")
        39 -> listOf(0 to "movie", 1 to "music", 2 to "news", 3 to "game")
        40 -> listOf(0 to "music", 1 to "party", 2 to "vocal", 3 to "movie", 4 to "game", 5 to "custom")
        42 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost")
        43 -> listOf(0 to "standard", 1 to "dynamic", 2 to "electrostatic", 3 to "custom")
        44 -> listOf(0 to "music", 1 to "movie", 2 to "game", 3 to "karaoke", 4 to "custom")
        46 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost", 4 to "spatial_sound")
        48 -> listOf(0 to "music", 1 to "game", 2 to "movie", 3 to "outdoor", 4 to "custom")
        50 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost", 4 to "movie")
        54 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost", 4 to "spatial_sound", 5 to "custom")
        56 -> listOf(0 to "classic", 1 to "dynamic", 2 to "vocal", 3 to "heavy_bass", 4 to "custom")
        57 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost", 4 to "spatial_sound", 5 to "privacy_protection")
        58 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "spatial_sound")
        59 -> listOf(0 to "classic", 1 to "bass_boost", 2 to "vocal", 3 to "treble_boost", 4 to "custom")
        61 -> listOf(0 to "classic", 1 to "pop", 2 to "classical", 3 to "rock", 4 to "movie", 5 to "custom")
        63 -> listOf(0 to "music", 1 to "party", 2 to "vocal", 3 to "game", 4 to "custom")
        65 -> listOf(0 to "music", 1 to "game", 2 to "movie", 3 to "virtual_surround")
        else -> null
    }
    // patchEqWithoutDiy omits the DIY preset on the M25, ZX3 and MG250 speakers, by search UUID.
    private val eqPresetOptions: List<String> get() = eqPresetPairs.map { it.second }
        .filterNot { it == "custom" && searchIs("00008e00-0000-1000-8000-00805f9b34fb", "0000bf00-0000-1000-8000-00805f9b34fb", "00002a00-0000-1000-8000-00805f9b34fb") }
    private val eqPresetName: String? get() = eqPresetPairs.firstOrNull { it.first == eqPreset }?.second

    /** The noise options the ancIndex offers, as wire value to category (getANCBean in the app; 4, 30, 36 and 43 have none). */
    /** The ancIndex in force: the app patches TWS1 Pro 2 and WH950NB to 26 whatever they report, by search UUID. */
    private val effectiveAncIndex: Int get() =
        if (searchIs("0000cb00-0000-1000-8000-00805f9b34fb", "00009200-0000-1000-8000-00805f9b34fb")) 26 else ancIndex ?: (d8(0) ?: 0) and 0x0F
    private val ancPairs: List<Pair<Int, String>> get() = ANC_TABLE[effectiveAncIndex] ?: LEGACY_ANC
    /** The gain slider range for the current category, as display level to raw gain offset; discrete sliders carry the raw value. */
    private val ancSlider: IntRange? get() = when {
        ancCategory == "ambient" && ancIndex == null -> -3..3
        ancCategory == "ambient" && effectiveAncIndex == 19 -> 1..3
        ancCategory == "ambient" && effectiveAncIndex in listOf(29, 41) -> 1..4
        ancCategory == "ambient" && effectiveAncIndex !in listOf(1, 2, 8, 10, 33, 34, 35, 40, 44) -> -3..3
        ancCategory == "voice" && effectiveAncIndex in listOf(8, 14) -> -3..3
        else -> null
    }
    private val ancLevel: Int? get() = ambientLevel?.let { raw ->
        val range = ancSlider ?: return@let null
        if (range.first >= 0) raw else raw - 6
    }
    private val ancCategory: String? get() = if (hasAnc) ancPairs.firstOrNull { it.first == noiseMode }?.second else null
    private val ancOptions: List<String> get() = ancPairs.map { it.second }.distinct()

    private fun ancWrite(value: Int): EdifierMessage {
        val category = ancPairs.firstOrNull { it.first == value }?.second
        val slider = (category == "ambient" && (ancIndex == null || effectiveAncIndex !in listOf(1, 2, 8, 10, 33, 34, 35, 40, 44))) ||
            (category == "voice" && effectiveAncIndex in listOf(8, 14))
        val gain = ambientLevel ?: if (effectiveAncIndex in listOf(19, 29, 41)) 2 else 6
        return if (framing == EdifierFraming.V2) {
            if (slider) write(EdifierCommands.NOISE_MODE, effectiveAncIndex, value, gain)
            else write(EdifierCommands.NOISE_MODE, effectiveAncIndex, value)
        } else {
            if (slider) write(EdifierCommands.NOISE_MODE, value, gain) else write(EdifierCommands.NOISE_MODE, value)
        }
    }

    /** The scene options the supportIndex offers, as wire value to row option (getSceneModeBean in the app). */
    private val scenePairs: List<Pair<Int, String>> get() = when (sceneIndex) {
        0 -> listOf(0 to "game_off", 1 to "game")
        1 -> listOf(0 to "music", 1 to "game")
        2 -> listOf(0 to "music", 1 to "game", 2 to "theatre")
        3, 9, 10 -> listOf(0 to "music", 1 to "game", 2 to "spatial_audio")
        4 -> listOf(0 to "music", 1 to "spatial_audio")
        5 -> listOf(0 to "bluetooth", 1 to "fm")
        6, 12 -> listOf(0 to "music", 1 to "game", 2 to "spatial_sound")
        7 -> listOf(0 to "music", 1 to "game", 2 to "sports", 3 to "vocal", 4 to "theatre")
        8 -> listOf(0 to "music", 1 to "spatial_sound")
        11 -> listOf(0 to "music", 1 to "game", 2 to "sports", 3 to "vocal", 4 to "spatial_sound")
        13 -> listOf(0 to "music", 1 to "game", 2 to "movie")
        else -> emptyList()
    }
    private val sceneName: String? get() = scenePairs.firstOrNull { it.first == sceneValue }?.second

    /**
     * The scene menu of the current scene, where the app proves one: Classic/Bass boost under Music on
     * supportIndex 7 and 11, head-tracking lock/follow under Spatial on 9 and 12. supportIndex 10's MENU1
     * stays read-only: its bytes are preserved on a scene write, never offered as a row.
     */
    private val sceneMenuPairs: List<Pair<Int, String>> get() = when {
        (sceneIndex == 7 || sceneIndex == 11) && sceneValue == 0 -> listOf(0 to "classic", 1 to "bass_boost")
        (sceneIndex == 9 || sceneIndex == 12) && sceneValue == 2 ->
            listOf(0 to "head_tracking_lock", 1 to "head_tracking_follow")
        else -> emptyList()
    }
    private val sceneMenuName: String? get() = sceneMenuPairs.firstOrNull { it.first == sceneMenuBytes.firstOrNull() }?.second

    /** A scene write: the scene value, then the menu bytes as last read, so a menu PairFree does not offer is kept. */
    private fun sceneWrite(value: Int, menuBytes: List<Int> = sceneMenuBytes): EdifierMessage =
        writeBytes(EdifierCommands.GAME_MODE, (listOf(value) + menuBytes).map { it.toByte() }.toByteArray())

    /** The HD codec options the index offers; only the LHDC indexes are decompiled, the LDAC ones stay read-only. */
    private val hdPairs: List<Pair<Int, String>> get() = when (hdIndex) {
        1, 5, 6, 7 -> listOf(0 to "off", 1 to "48k", 2 to "96k", 3 to "192k")
        2 -> listOf(0 to "off", 1 to "400k", 2 to "500k", 3 to "900k")
        3 -> listOf(0 to "off", 1 to "44_1_48k", 2 to "96k")
        10 -> listOf(0 to "off", 1 to "48k", 2 to "96k")
        11, 13 -> listOf(0 to "off", 1 to "44_1_48k", 2 to "96k", 3 to "192k")
        else -> emptyList()
    }
    private val hdName: String? get() = hdPairs.firstOrNull { it.first == hdValue }?.second

    /**
     * The HD row is writable only where LHDC is the only HD codec: the 91/92 wire is proven and the LHDC
     * options by index are decompiled, but the LDAC HD options are not, and payload[1] may be the LDAC value
     * when a model has both. With both, the reply stays in the device report and no row is offered.
     */
    private val hdWritable: Boolean get() = hasHdCodec && hasLhdc && !hasLdac
    private val tapMax: Int get() = if (tapIndex == 2) 15 else 31

    private val ldacOptions: List<String> get() = listOf("off", "48", "96")
    private val lhdcOptions: List<String> get() = listOf("off", "400", "560", "900")
    private val timerOptions: List<String> get() = listOf("off") + timerMinuteOptions.map(Int::toString)

    override val groups: List<SettingGroup> get() = buildList {
        val noise = mutableListOf<Setting>()
        if (ancCategory != null) noise.add(Setting.Choice("edifier_anc", ancCategory, ancOptions))
        val slider = ancSlider
        val level = ancLevel
        if (slider != null && level != null && level in slider) {
            noise.add(Setting.Level("edifier_ambient_level", level, slider.first, slider.last))
        }
        if (noise.isNotEmpty()) add(SettingGroup("noise", SettingTab.HOME, noise))
        val sound = mutableListOf<Setting>()
        if (eqPreset != null && eqType > 0) sound.add(Setting.Choice("edifier_eq_preset", eqPresetName, eqPresetOptions))
        if (ldac != null && hasLdac) sound.add(Setting.Choice("edifier_ldac", ldacOptions[ldac!!], ldacOptions))
        if (lhdc != null && hasLhdc) sound.add(Setting.Choice("edifier_lhdc", lhdcOptions[lhdc!!], lhdcOptions))
        if (sceneName != null && hasGameMode) sound.add(Setting.Choice("edifier_scene", sceneName, scenePairs.map { it.second }))
        if (sceneMenuName != null && hasGameMode) sound.add(Setting.Choice("edifier_scene_menu", sceneMenuName, sceneMenuPairs.map { it.second }))
        if (hdName != null && hdWritable) sound.add(Setting.Choice("edifier_hd_codec", hdName, hdPairs.map { it.second }))
        if (sound.isNotEmpty()) add(SettingGroup("sound_effects", SettingTab.SOUND, sound))
        val device = mutableListOf<Setting>()
        if (promptVolume != null && hasPromptVolume) device.add(Setting.Level("edifier_prompt_volume", promptVolume!!, 0, 15))
        if (timerAnswered && timerIndex > 0) {
            device.add(Setting.Choice("edifier_timer", if (timerMinutes == null) "off" else timerMinutes.toString(), timerOptions))
        }
        if (autoPowerOff != null && hasAutoPowerOff) device.add(Setting.Toggle("edifier_auto_power_off", autoPowerOff!!))
        if (deviceName != null && renameLimit > 0) device.add(Setting.Text("edifier_rename", deviceName!!, renameLimit))
        if (led != null && hasLed) device.add(Setting.Toggle("edifier_led", led!!))
        if (promptKey != null && hasPromptKey) device.add(Setting.Toggle("edifier_prompt_key", promptKey!!))
        if (windNoise != null && hasWindNoise) device.add(Setting.Toggle("edifier_wind_noise", windNoise!!))
        if (tapValue != null && hasTap && tapValue!! in 0..tapMax) device.add(Setting.Level("edifier_tap_sensitivity", tapValue!!, 0, tapMax))
        if (device.isNotEmpty()) add(SettingGroup("connection", SettingTab.DEVICE, device))
        if (model?.name?.startsWith("W820NB") != true) {
            val controls = EdifierControl.groups(d8(16) ?: 0).mapNotNull { group ->
                val value = controlValues[group.combine] ?: return@mapNotNull null
                val option = group.options.firstOrNull { it.first == value }?.second ?: return@mapNotNull null
                Setting.Choice("edifier_ctl_${group.combine}_${group.side}", option, group.options.map { it.second }.distinct())
            }
            if (controls.isNotEmpty()) add(SettingGroup("function_buttons", SettingTab.CONTROLS, controls))
        }
        buttonMask?.let { mask ->
            if (hasButtons && model?.name?.startsWith("W820NB") == true) add(SettingGroup("function_buttons", SettingTab.CONTROLS, listOf(
                Setting.Toggle("edifier_button_normal", mask and 0x01 != 0),
                Setting.Toggle("edifier_button_anc", mask and 0x02 != 0),
                Setting.Toggle("edifier_button_ambient", mask and 0x04 != 0),
            )))
        }
    }

    override fun set(command: Command, value: Int): List<EdifierMessage>? {
        if (command == Command.GAME_MODE && gameMode != null && hasGameMode && value in 0..1) {
            val pair = if (value == 1) scenePairs.firstOrNull { it.second == "game" }
                else scenePairs.firstOrNull { it.second == "music" || it.second == "game_off" }
            val target = pair?.first ?: value
            return listOf(sceneWrite(target), read(EdifierCommands.GAME_MODE))
        }
        if (command == Command.ANC_MODE && ancCategory != null && value in 0..2) {
            val wanted = listOf("off", "anc", "ambient")[value]
            val pair = ancPairs.firstOrNull { it.second == wanted }
                ?: (if (value == 1) ancPairs.firstOrNull { it.second.startsWith("anc") } else null)
                ?: return null
            return listOf(ancWrite(pair.first), read(EdifierCommands.NOISE_MODE))
        }
        if (command == Command.MULTIPOINT && multipoint != null && multipointIndex != null && hasMultipoint && value in 0..1) {
            return listOf(write(EdifierCommands.MULTIPOINT, multipointIndex!!, value), read(EdifierCommands.MULTIPOINT))
        }
        if (command == Command.IN_EAR_DETECTION && wear != null && wearIndex != null && hasWear && value in 0..1) {
            return listOf(write(EdifierCommands.WEAR_DETECTION, wearIndex!!, value), read(EdifierCommands.WEAR_DETECTION))
        }
        return null
    }

    override fun change(change: SettingChange): List<EdifierMessage>? {
        if (change is SettingChange.Level && change.key == "edifier_prompt_volume" && promptVolume != null && hasPromptVolume && change.value in 0..15) {
            return listOf(write(EdifierCommands.PROMPT_VOLUME, change.value), read(EdifierCommands.PROMPT_VOLUME))
        }
        if (change is SettingChange.Choice && change.key == "edifier_anc") {
            val pair = ancPairs.firstOrNull { it.second == change.option } ?: return null
            if (ancCategory == null) return null
            return listOf(ancWrite(pair.first), read(EdifierCommands.NOISE_MODE))
        }
        if (change is SettingChange.Level && change.key == "edifier_ambient_level" && ancSlider != null && change.value in ancSlider!!) {
            val value = noiseMode ?: return null
            val gain = if (ancSlider!!.first >= 0) change.value else change.value + 6
            val write = if (framing == EdifierFraming.V2) {
                write(EdifierCommands.NOISE_MODE, effectiveAncIndex, value, gain)
            } else write(EdifierCommands.NOISE_MODE, value, gain)
            return listOf(write, read(EdifierCommands.NOISE_MODE))
        }
        if (change is SettingChange.Choice && change.key == "edifier_eq_preset") {
            // "custom" is shown when the earbuds hold it, but picking it needs the custom EQ write (44), whose 43 reply parser is not decompiled.
            val pair = eqPresetPairs.firstOrNull { it.second == change.option }
            if (pair == null || change.option == "custom" || eqPreset == null || eqType <= 0) return null
            return listOf(write(EdifierCommands.EQ_PRESET, pair.first), read(EdifierCommands.EQ_PRESET))
        }
        if (change is SettingChange.Choice && change.key == "edifier_ldac") {
            val index = ldacOptions.indexOf(change.option)
            if (index < 0 || ldac == null || !hasLdac) return null
            return listOf(write(EdifierCommands.LDAC, index), read(EdifierCommands.LDAC))
        }
        if (change is SettingChange.Choice && change.key == "edifier_lhdc") {
            val index = lhdcOptions.indexOf(change.option)
            if (index < 0 || lhdc == null || !hasLhdc) return null
            return listOf(write(EdifierCommands.LHDC, index), read(EdifierCommands.LHDC))
        }
        if (change is SettingChange.Choice && change.key == "edifier_scene") {
            val pair = scenePairs.firstOrNull { it.second == change.option } ?: return null
            if (sceneName == null || !hasGameMode) return null
            return listOf(sceneWrite(pair.first), read(EdifierCommands.GAME_MODE))
        }
        if (change is SettingChange.Choice && change.key == "edifier_scene_menu") {
            val pair = sceneMenuPairs.firstOrNull { it.second == change.option } ?: return null
            val scene = sceneValue ?: return null
            if (sceneMenuName == null || !hasGameMode) return null
            return listOf(sceneWrite(scene, listOf(pair.first) + sceneMenuBytes.drop(1)), read(EdifierCommands.GAME_MODE))
        }
        if (change is SettingChange.Choice && change.key == "edifier_hd_codec") {
            val pair = hdPairs.firstOrNull { it.second == change.option } ?: return null
            val index = hdIndex ?: return null
            if (hdName == null || !hdWritable) return null
            val write = if (hdValue2 != null) write(EdifierCommands.HD_CODEC, index, pair.first, hdValue2!!)
                else write(EdifierCommands.HD_CODEC, index, pair.first)
            return listOf(write, read(EdifierCommands.HD_CODEC))
        }
        if (change is SettingChange.Level && change.key == "edifier_tap_sensitivity" && tapValue != null && hasTap && change.value in 0..tapMax) {
            val write = when {
                tapIndex == null -> write(EdifierCommands.TAP_SENSITIVITY, change.value)
                tapSport != null -> write(EdifierCommands.TAP_SENSITIVITY, tapIndex!!, change.value, tapSport!!)
                else -> write(EdifierCommands.TAP_SENSITIVITY, tapIndex!!, change.value)
            }
            return listOf(write, read(EdifierCommands.TAP_SENSITIVITY))
        }
        if (change is SettingChange.Toggle && change.key == "edifier_led" && led != null && hasLed) {
            return listOf(write(EdifierCommands.LED, if (change.on) 1 else 0), read(EdifierCommands.LED))
        }
        if (change is SettingChange.Toggle && change.key == "edifier_prompt_key" && promptKey != null && hasPromptKey) {
            return listOf(write(EdifierCommands.PROMPT_KEY, if (change.on) 1 else 0), read(EdifierCommands.PROMPT_KEY))
        }
        if (change is SettingChange.Toggle && change.key == "edifier_wind_noise" && windNoise != null && hasWindNoise) {
            return listOf(write(EdifierCommands.WIND_NOISE, if (change.on) 1 else 0), read(EdifierCommands.WIND_NOISE))
        }
        if (change is SettingChange.Choice && change.key == "edifier_timer") {
            if (!timerAnswered || timerIndex <= 0) return null
            if (change.option == "off") return listOf(write(EdifierCommands.TIMER_OFF), read(EdifierCommands.TIMER))
            val minutes = change.option.toIntOrNull() ?: return null
            if (minutes !in timerMinuteOptions) return null
            return listOf(write(EdifierCommands.TIMER, minutes shr 8, minutes and 0xFF), read(EdifierCommands.TIMER))
        }
        if (change is SettingChange.Toggle && change.key == "edifier_auto_power_off" && autoPowerOff != null && hasAutoPowerOff) {
            return listOf(write(EdifierCommands.AUTO_POWER_OFF, if (change.on) 1 else 0), read(EdifierCommands.AUTO_POWER_OFF))
        }
        if (change is SettingChange.Choice && change.key == "edifier_rename") {
            val name = change.option
            if (deviceName == null || !renameFits(name)) return null
            return listOf(writeBytes(EdifierCommands.DEVICE_NAME, name.encodeToByteArray()), read(EdifierCommands.DEVICE_NAME))
        }
        if (change is SettingChange.Choice && change.key.startsWith("edifier_ctl_")) {
            val parts = change.key.removePrefix("edifier_ctl_").split("_")
            val combine = parts.getOrNull(0)?.toIntOrNull() ?: return null
            val group = EdifierControl.groups(d8(16) ?: 0).firstOrNull { it.combine == combine && it.side == parts.getOrNull(1) } ?: return null
            val pair = group.options.firstOrNull { it.second == change.option } ?: return null
            if (controlValues[combine] == null) return null
            return listOf(write(EdifierCommands.BUTTON_MODES, combine, pair.first), read(EdifierCommands.BUTTON_MODES, combine))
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
            if (message.payload.isNotEmpty() && message.payload.size <= renameLimit) return true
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
        cmd(EdifierCommands.BUTTON_MODES).get -> message.payload.size == 1
        cmd(EdifierCommands.BUTTON_MODES).set -> message.payload.size == 2
        cmd(EdifierCommands.NOISE_MODE).set -> message.payload.size in 1..3 &&
            message.payload.all { it.u8() in 0..44 }
        cmd(EdifierCommands.TIMER).set -> message.payload.size == 2 &&
            ((message.payload[0].u8() shl 8) or message.payload[1].u8()) in TIMER_MINUTES
        cmd(EdifierCommands.DEVICE_NAME).set -> message.payload.isNotEmpty()
        cmd(EdifierCommands.PROMPT_VOLUME).set -> message.payload.size == 1 && message.payload[0].u8() in 0..15
        cmd(EdifierCommands.AUTO_POWER_OFF).set -> message.payload.size == 1 && message.payload[0].u8() in 0..1
        cmd(EdifierCommands.LDAC).set, cmd(EdifierCommands.EQ_PRESET).set,
        cmd(EdifierCommands.LHDC).set, cmd(EdifierCommands.LED).set, cmd(EdifierCommands.PROMPT_KEY).set,
        cmd(EdifierCommands.WIND_NOISE).set ->
            message.payload.size == 1
        cmd(EdifierCommands.MULTIPOINT).set, cmd(EdifierCommands.WEAR_DETECTION).set ->
            message.payload.size == 2
        cmd(EdifierCommands.GAME_MODE).set -> message.payload.size in 1..3
        cmd(EdifierCommands.HD_CODEC).set, cmd(EdifierCommands.TAP_SENSITIVITY).set ->
            message.payload.size in 1..3
        else -> message.payload.isEmpty()
    }

    private fun sharedWrites(): List<EdifierMessage> = listOf(
        set(Command.GAME_MODE, 0), set(Command.GAME_MODE, 1),
        set(Command.ANC_MODE, 0), set(Command.ANC_MODE, 1), set(Command.ANC_MODE, 2),
        set(Command.MULTIPOINT, 0), set(Command.MULTIPOINT, 1),
        set(Command.IN_EAR_DETECTION, 0), set(Command.IN_EAR_DETECTION, 1),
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
        /** The shutdown timer's minutes over both option indexes, as the D1 big-endian write takes them. */
        val TIMER_MINUTES: List<Int> = listOf(5, 10, 15, 20, 30, 60, 90, 180)

        /** The W820NB legacy noise values, when no ancIndex table applies. */
        val LEGACY_ANC: List<Pair<Int, String>> = listOf(1 to "off", 2 to "anc", 3 to "ambient")

        /** ancIndex to wire value and category, from getANCBean in Edifier Connect. Ambient carries a gain byte of 3..9. */
        val ANC_TABLE: Map<Int, List<Pair<Int, String>>> = ancTableA() + ancTableB()

        private fun ancTableA(): Map<Int, List<Pair<Int, String>>> = mapOf(
            1 to listOf(2 to "anc", 3 to "ambient"),
            2 to listOf(1 to "off", 2 to "ambient"),
            3 to listOf(2 to "anc", 3 to "ambient"),
            5 to listOf(2 to "anc_high", 3 to "anc_medium", 4 to "ambient"),
            6 to listOf(1 to "off", 2 to "anc_high", 3 to "anc_medium", 4 to "ambient"),
            7 to listOf(1 to "off", 2 to "anc"),
            8 to listOf(2 to "anc_high", 3 to "anc_medium", 4 to "ambient", 5 to "voice", 6 to "wind"),
            9 to listOf(1 to "off", 2 to "anc"),
            10 to listOf(1 to "off", 2 to "anc_high", 3 to "anc_medium", 4 to "ambient", 5 to "wind"),
            11 to listOf(1 to "off", 2 to "anc_medium"),
            12 to listOf(1 to "off", 2 to "anc", 3 to "ambient"),
            13 to listOf(1 to "off", 2 to "anc", 3 to "ambient"),
            14 to listOf(1 to "off", 2 to "voice", 3 to "anc_medium", 4 to "anc_high", 5 to "anc_adaptive"),
            15 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "ambient", 4 to "off", 5 to "wind"),
            16 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "wind", 4 to "ambient", 5 to "off"),
            17 to listOf(1 to "anc_adaptive", 2 to "ambient", 3 to "off"),
            18 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "ambient", 4 to "off"),
            19 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "anc_low", 4 to "ambient", 5 to "wind", 6 to "off"),
            20 to listOf(1 to "anc_high", 2 to "anc", 3 to "ambient", 4 to "off"),
            21 to listOf(1 to "anc_medium", 2 to "ambient", 3 to "wind"),
        )

        private fun ancTableB(): Map<Int, List<Pair<Int, String>>> = mapOf(
            22 to listOf(1 to "anc_high", 2 to "anc", 3 to "wind", 4 to "ambient", 5 to "off"),
            23 to listOf(1 to "anc", 2 to "ambient", 3 to "off"),
            24 to listOf(1 to "anc", 2 to "ambient", 3 to "wind"),
            25 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "anc_adaptive", 4 to "wind", 5 to "ambient", 6 to "off"),
            26 to listOf(1 to "anc_high", 2 to "anc_low", 3 to "wind", 4 to "ambient", 5 to "off"),
            27 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "anc", 4 to "wind", 5 to "ambient", 6 to "off"),
            28 to listOf(1 to "anc", 2 to "ambient", 3 to "off"),
            29 to listOf(1 to "anc_adaptive", 2 to "anc_high", 3 to "anc_medium", 4 to "ambient", 5 to "wind", 6 to "off"),
            31 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "anc_low", 4 to "ambient", 5 to "wind", 6 to "off"),
            32 to listOf(1 to "anc_adaptive", 2 to "anc_high", 3 to "anc_medium", 4 to "ambient", 5 to "wind", 6 to "off"),
            33 to listOf(1 to "anc_low", 2 to "ambient"),
            34 to listOf(1 to "anc_high", 2 to "anc_medium", 3 to "wind", 4 to "ambient", 5 to "off"),
            35 to listOf(1 to "anc", 2 to "ambient"),
            37 to listOf(1 to "anc_low", 2 to "off"),
            38 to listOf(1 to "anc", 2 to "off"),
            39 to listOf(1 to "anc_adaptive", 2 to "off"),
            40 to listOf(1 to "anc", 2 to "ambient", 3 to "off"),
            41 to listOf(1 to "anc_adaptive", 2 to "anc_medium", 3 to "ambient", 4 to "wind", 5 to "off"),
            42 to listOf(1 to "anc", 2 to "off"),
            44 to listOf(6 to "anc_high", 2 to "anc_medium", 3 to "wind", 1 to "ambient", 5 to "off"),
        )
    }
}
