package io.github.omegadestroyer.pairfree.brands

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.eq.BandEqTarget
import io.github.omegadestroyer.pairfree.eq.EqSource
import io.github.omegadestroyer.pairfree.eq.EqTarget
import io.github.omegadestroyer.pairfree.eq.QcyBandEq
import io.github.omegadestroyer.pairfree.protocol.CapsuleBandEq
import io.github.omegadestroyer.pairfree.protocol.CapsuleWire
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.EqLayout
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model
import io.github.omegadestroyer.pairfree.protocol.Models
import io.github.omegadestroyer.pairfree.protocol.qcy.Capsule
import io.github.omegadestroyer.pairfree.protocol.qcy.JieliWire
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvertRule
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyControl
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyItem
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyModels
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyProtocol
import io.github.omegadestroyer.pairfree.protocol.qcy.QcySession
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyTalk
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyWire
import io.github.omegadestroyer.pairfree.protocol.widget.NoiseChoice
import io.github.omegadestroyer.pairfree.protocol.widget.Sub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.io.IOException

/** QCY (docs/qcy/PROTOCOL.md), and SOUNDPEATS' QCY-built models, which come here from [SoundpeatsSpec] with `soldAs`. */
object QcySpec : BrandSpec(Brand.QCY) {
    override val officialApp = "QCY Audio"


    override val rows get() = io.github.omegadestroyer.pairfree.rows.QcyRows.data

    override val rowFormat get() = QcyRowFormat


    /** QCY's earbuds are always found by a scan (docs/qcy/PROTOCOL.md section 2). */
    override val needsScan: Boolean get() = true

    /** A renamed pair is placed by the advert that carries its address (docs/DESIGN.md, Finding the earbuds). */
    override val placeByAdvert get() = QcyAdvertRule

    override fun eqNote(device: Paired): EqNote = EqNote.QCY

    // QCY's model is known for sure from the advert's vendor id, once PairFree looks for it (docs/qcy/PROTOCOL.md).
    override fun paired(address: String, name: String, uuids: List<String>): Paired =
        Paired(address, name, Brand.QCY, model = QcyModels.fromName(name).singleOrNull()?.code)

    /** By the vendor id the advert named, which the firmware line carries; before then, the name's. */
    override fun model(device: Paired, state: EarbudState): Model? =
        if (device.soldAs == Brand.SOUNDPEATS) Models.find(device.model, device.name)
        else QcyModels.model(state.firmware?.code ?: device.model ?: device.name, if (state.supports(Command.BATTERY_RIGHT)) Form.EARBUDS else Form.HEADPHONES)

    override fun driver(device: Paired, host: DriverHost): BrandDriver = QcyDriver(host, device)

    /**
     * QCY earbuds over Bluetooth LE (docs/qcy/PROTOCOL.md section 2): a scan finds their advert, which names
     * the model and the LE side to connect to. A scan that already found them is used again on a reconnect.
     * Models on JieLi's chips take their settings through JieLi's service (section 6), the others QCY's own.
     *
     * Earbuds that have stopped advertising, as the MeloBuds A30 does after it restarts for game mode while
     * its audio keeps working, are reached the way QCY's app reaches them: the LE side remembered from the
     * last advert is tried directly, and when that does not answer either, the classic serial channel is
     * opened for a moment without writing anything (the app's "nudge", section 2) and the scan runs again.
     * A remembered LE side that does not answer is forgotten, so a stale address is never tried twice.
     */
    override suspend fun open(env: OpenEnv, device: Paired, driver: BrandDriver): ControlLink {
        driver as QcyDriver
        val transport = env.transport
        if (!transport.hasLe) throw IOException("no context for Bluetooth LE")
        // SOUNDPEATS' QCY-built models advertise under SOUNDPEATS' company id.
        val company = if (device.soldAs == Brand.SOUNDPEATS) CapsuleWire.COMPANY else QcyWire.COMPANY
        var failure: IOException? = null
        // What an earlier scan found, on a reconnect: no scan, and no scan permission, needed for it.
        driver.found?.let { cached ->
            try {
                return connectFound(env, driver, cached)
            } catch (e: IOException) {
                // The LE side's address can change, and QCY's app takes it from the latest advert: scan again below.
                driver.found = null
                if (cached.remembered) transport.forgetQcy(device.address)
                failure = e
            }
        }
        if (!transport.mayScan) throw ScanNotAllowed()
        repeat(2) { round ->
            env.note("scanning for QCY's advert")
            // Reopening after the channel was let go used to pay a short scan before the
            // remembered LE side was even tried, although that side is usually still the
            // right one. Race the two on the first round: the remembered side connects
            // directly while the scan looks for a fresher advert. First channel open
            // wins and the loser is cancelled, which closes its half-open link, so the
            // pair never sees two control channels from this side. A remembered side
            // that does not answer is forgotten exactly as before.
            val remembered = if (round == 0) transport.rememberedQcy(device.address) else null
            if (remembered != null) {
                val raced = raceRemembered(env, driver, company, device, remembered)
                if (raced.link != null) return raced.link
                failure = raced.failure ?: failure
            } else {
                val found = transport.findQcy(company, device.address, env.linkLog, cycles = if (round == 0) 2 else 1)
                if (found != null) {
                    try {
                        return connectFound(env, driver, found)
                    } catch (e: IOException) {
                        driver.found = null
                        if (found.remembered) transport.forgetQcy(device.address)
                        failure = e
                    }
                }
            }
            if (round == 0) nudge(env, device)
        }
        throw failure ?: NotFound()
    }


    private class Raced(val link: ControlLink?, val failure: IOException?, val found: QcyFound? = null)

    /** The remembered LE side and a fresh scan, raced; see [open]. */
    private suspend fun raceRemembered(
        env: OpenEnv,
        driver: QcyDriver,
        company: Int,
        device: Paired,
        remembered: QcyFound,
    ): Raced = coroutineScope {
        val transport = env.transport
        suspend fun direct(): Raced = try {
            env.note("trying the remembered LE address beside the scan")
            Raced(connectFound(env, driver, remembered), null, remembered)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            transport.forgetQcy(device.address)
            Raced(null, e)
        }
        suspend fun scanned(): Raced {
            val found = transport.findQcy(company, device.address, env.linkLog, cycles = 1, includeRemembered = false)
                ?: return Raced(null, null)
            return try {
                Raced(connectFound(env, driver, found), null, found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Raced(null, e)
            }
        }
        val directJob = async { direct() }
        val scanJob = async { scanned() }
        var failure: IOException? = null
        var pending = listOf(directJob, scanJob)
        while (pending.isNotEmpty()) {
            val done = select {
                pending.forEach { job -> job.onAwait { job } }
            }
            val result = done.await()
            pending = pending - done
            if (result.link != null) {
                pending.forEach { it.cancel() }
                driver.found = result.found
                return@coroutineScope result
            }
            failure = result.failure ?: failure
        }
        driver.found = null
        Raced(null, failure)
    }

    /** Opens the LE channel to what a scan, or the memory of one, found. */
    private suspend fun connectFound(env: OpenEnv, driver: QcyDriver, found: QcyFound): ControlLink {
        driver.found = found
        // A model the table lacks is told as QCY's app tells it, by the vendor id (QcyModels.protocolOf): the C50i that advertises 0x9073 is JieLi's (issue #131).
        val jieli = QcyModels.protocolOf(found.advert.vendorId).let { it == QcyProtocol.JIELI || it == QcyProtocol.JIELI_CUSTOM }
        val service = if (jieli) JieliWire.SERVICE else QcyWire.SERVICE
        env.note("LE (GATT) service $service")
        // A remembered side gets one connection, not the official app's four: on the MeloBuds A30 the
        // four took 63 s over a side that was gone, and the scan and nudge still had to run after it.
        return env.hold(env.transport.envelopeGatt(found.target, service, env.linkLog, attempts = if (found.remembered) 1 else 4)).apply { connect() }
    }

    /**
     * QCY's app, when earbuds are classic-connected but not BLE-connected, opens the classic serial
     * channel for a few seconds and writes nothing (docs/qcy/PROTOCOL.md section 2). Earbuds that have
     * stopped advertising answer with an advert again after it, so the scan that follows finds them.
     * A nudge that cannot open is only noted: the scan still runs.
     */
    private suspend fun nudge(env: OpenEnv, device: Paired) {
        env.note("opening the classic serial channel for a moment, as QCY's app does, then scanning again")
        val link = try {
            // One secure socket, as QCY's app opens it (SppController.connect with secure true): the
            // insecure and direct-channel tries only added dead time on the A30, which refused all three.
            env.hold(env.transport.serial(device.address, SPP_UUID, env.linkLog, attempts = 1))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.note("the classic serial channel could not be made: ${e.message}")
            return
        }
        try {
            link.connect()
            delay(nudgeMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.note("the classic serial channel did not open: ${e.message}")
        } finally {
            link.close()
        }
    }

    /** How long the classic serial channel stays open in [nudge]; QCY's app holds it for 5 s. Tests shorten it. */
    internal var nudgeMs: Long = 5_000L

    /** The standard serial service QCY's app opens for its nudge (docs/qcy/PROTOCOL.md section 2). */
    private const val SPP_UUID = "00001101-0000-1000-8000-00805f9b34fb"

    override fun noiseOffline(device: Paired): List<NoiseChoice>? =
        // The Capsule3 Pro runs on QCY's protocol: all three modes.
        if (device.soldAs == Brand.SOUNDPEATS) {
            if (Capsule.of(Models.find(device.model, device.name))) three() else null
        } else {
            QcyModels.fromName(device.name).singleOrNull()?.takeIf { QcySession(it).sharedNoise }?.let { m ->
                // Several scenes: the scene row. One scene with a range: its strength slider. Transparency: its strength slider.
                val scenes = m.mode("cancelling")?.scenes.orEmpty()
                val cancelling = if (scenes.size > 1) scenes.map { Sub.Row("anc_scene", it.scene) } else {
                    scenes.singleOrNull()?.takeIf { it.to > it.from }?.let { s -> (1..s.to - s.from + 1).map { Sub.Step("anc_scene_level", it) } }.orEmpty()
                }
                val transparency = m.mode("transparency")?.takeIf { it.to > it.from }?.let { t -> (1..t.to - t.from + 1).map { Sub.Step("transparency_strength", it) } }.orEmpty()
                three(cancelling, transparency)
            }
        }

    /** The listening test of the models whose panel has one; the same table for every entry the name matches (the N70 has two vendor ids), else none. */
    override fun ownHearingTest(device: Paired): OwnHearingTest? =
        if (device.soldAs == Brand.SOUNDPEATS) null
        else QcyModels.fromName(device.name).map { it.eq?.personal }.distinct().singleOrNull()?.let { OwnHearingTest.Qcy(it) }

    override fun eqOffline(device: Paired): Pair<EqLayout, EqTarget>? =
        if (device.soldAs == Brand.SOUNDPEATS) Models.find(device.model, device.name)?.eq?.let { BandEqTarget(CapsuleBandEq(it)) }?.let { it.layout to it } else null

    override fun mayHaveEq(device: Paired): Boolean = device.soldAs == null
}

/** QCY earbuds and headphones ([QcyTalk]). */
class QcyDriver(host: DriverHost, private val device: Paired) : TalkDriver<ByteArray, QcyTalk>(host) {
    /** The session of the channel now or last open; for the device report and the EQ. */
    val session: QcyControl? get() = talk?.session

    /** What the scan found before the channel opened; used again on a reconnect. */
    internal var found: QcyFound? = null

    /** Two devices going back on after game mode, on the models whose game mode is gameModePro. */
    private val multipointRestore = QcyMultipointRestore(host.textStore, device.address)
    private var restoring = false
    private var restoreWaitScheduled = false

    // Item 22 arriving on its own publishes (QcySession.receive), and the open Sound
    // tab follows the curve the earbuds report, as QCY's own app does.
    override val followsEqReports: Boolean get() = true

    override fun set(command: Command, payload: IntArray) {
        val value = payload.singleOrNull()
        if (value != null) {
            if (command == Command.GAME_MODE && value == 1 &&
                session?.model?.item("game_mode") == QcyItem.GAME_CONFIG
            ) {
                multipointRestore.turningGameModeOn(host.state.value.switch(Command.MULTIPOINT), talk)
            } else {
                multipointRestore.userSet(command, value)
            }
        }
        super.set(command, payload)
    }

    override fun changeSetting(change: SettingChange) {
        // The game mode row of a model that has one is the same write as the shared
        // switch, so it keeps the same two-devices intention; a manual two-devices or
        // LDAC row, where a model has one, drops it like the shared switch does.
        if (change is SettingChange.Toggle) {
            when (change.key) {
                "qcy_game_mode" -> if (change.on) {
                    multipointRestore.turningGameModeOn(host.state.value.switch(Command.MULTIPOINT), talk)
                } else {
                    multipointRestore.userSet(Command.GAME_MODE, 0)
                }
                "multipoint", "dual_connection", "two_devices" ->
                    multipointRestore.userSet(Command.MULTIPOINT, if (change.on) 1 else 0)
                "ldac", "ef_ldac" ->
                    multipointRestore.userSet(Command.LDAC, if (change.on) 1 else 0)
            }
        }
        super.changeSetting(change)
    }

    override fun publish(talk: QcyTalk) {
        super.publish(talk)
        if (restoring) return
        val state = talk.state
        val restore = multipointRestore.decide(
            talk,
            state.switch(Command.GAME_MODE),
            state.switch(Command.MULTIPOINT),
            state.switch(Command.LDAC),
        )
        if (!restore) {
            // A channel the restart did not drop (Windows maintains its GATT session):
            // look again once the wait is over, as nothing else may publish meanwhile.
            val wait = multipointRestore.waitMs(talk)
            if (wait != null && !restoreWaitScheduled) {
                restoreWaitScheduled = true
                host.launch {
                    delay(wait)
                    restoreWaitScheduled = false
                    if (this@QcyDriver.talk === talk) publish(talk)
                }
            }
            return
        }
        val out = talk.set(Command.MULTIPOINT, 1) ?: return
        restoring = true
        try {
            if (send(talk, out)) super.publish(talk)
        } finally {
            restoring = false
        }
    }

    override fun talk(opened: ControlLink): QcyTalk {
        val found = found
        val capsule = Models.find(device.model, device.name)?.takeIf { device.soldAs == Brand.SOUNDPEATS && Capsule.of(it) }
        val model = capsule?.let(Capsule::qcyModel) ?: found?.let { QcyModels.of(it.advert.vendorId) }
        return QcyTalk(QcyControl.of(model, found?.advert))
    }

    /** QCY's EQ target hands over GATT messages; they go through the talk's queue. */
    override fun sendEq(frames: List<ByteArray>) {
        val talk = talk ?: return
        if (!host.connected) return
        if (send(talk, frames)) publish(talk)
    }

    /** QCY earbuds report their EQ after they connect, and it opens over the bands they report. SOUNDPEATS' QCY-built models use SOUNDPEATS' own curve. */
    override fun eqSource(device: Paired, model: Model?): EqSource? {
        if (device.soldAs == Brand.SOUNDPEATS) return model?.eq?.let { layout -> BandEqTarget(CapsuleBandEq(layout)).let { EqSource("capsule", it.layout, it) } }
        val session = session ?: return null
        val eq = session.eq ?: return null
        val band = QcyBandEq(session, eq)
        val target = BandEqTarget(band)
        return EqSource(session to eq.freqs.size, target.layout, target) { current -> this.session?.eq?.let { band.report(it) }?.let { target.reportedAs(it, current) } }
    }

    override fun report(info: ReportInfo): String? {
        val session = session ?: return null
        return buildString {
            reportHead(info)
            appendLine("Brand:           QCY")
            val model = session.model
            appendLine("Model:           ${model?.name ?: "not in PairFree's table"} (vendor id ${model?.code ?: "unknown"})")
            appendLine("Firmware:        ${session.firmware ?: "unknown"}")
            reportApp(info)
            appendLine()
            appendLine("The last value of each item and characteristic PairFree read (item or name: value as hex):")
            reportReplies(session.replies)
        }
    }
}
