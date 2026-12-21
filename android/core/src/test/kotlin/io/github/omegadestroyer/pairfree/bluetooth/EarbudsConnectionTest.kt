package io.github.omegadestroyer.pairfree.bluetooth

import io.github.omegadestroyer.pairfree.brands.GattChannel
import io.github.omegadestroyer.pairfree.brands.GattSpec
import io.github.omegadestroyer.pairfree.brands.LeTarget
import io.github.omegadestroyer.pairfree.brands.PlatformInfo
import io.github.omegadestroyer.pairfree.brands.QcyFound
import io.github.omegadestroyer.pairfree.brands.QcySpec
import io.github.omegadestroyer.pairfree.brands.Transport
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModel
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvert
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The screens and the status notification share one [EarbudsConnection]. On the MeloBuds A30
 * (2026-12-15) the notification holding the QCY channel, and openings cancelling each other,
 * left the earbuds unreachable on the next open, while turning the notification off made them
 * connect again. One opening at a time for the same earbuds, and releasing the channel must
 * not hide the failure it ended with.
 */
class EarbudsConnectionTest {
    private class FakeLink(val opens: Boolean = true) : ControlLink {
        override suspend fun connect() {
            if (!opens) throw IOException("refused")
        }
        override suspend fun send(frame: ByteArray) = Unit
        override fun reads(): Flow<ByteArray> = MutableSharedFlow()
        override fun close() = Unit
    }

    private class Target(override val address: String) : LeTarget

    private class FakeTransport : Transport {
        var finds = 0
        var envelopes = 0
        var gate: CompletableDeferred<QcyFound?>? = null
        var found: QcyFound? = null

        override val isOn = true
        override fun notPermitted(failure: Throwable) = false
        override fun hiddenBySystem(failure: Throwable) = false
        override fun deviceFacts(address: String): List<Pair<String, String>> = emptyList()
        override val hasLe = true
        override val mayScan = true
        override val opensAppleChannel = false
        override fun isLeOnly(address: String) = false
        override fun hostName(): String? = null
        override fun at(address: String): LeTarget = Target(address)
        override fun serial(address: String, uuid: String, log: (String) -> Unit, attempts: Int): ControlLink = FakeLink(opens = false)
        override fun gatt(target: LeTarget, spec: GattSpec, log: (String) -> Unit): GattChannel = throw IOException("no")
        override fun envelopeGatt(target: LeTarget, service: String, log: (String) -> Unit, attempts: Int): ControlLink {
            envelopes++
            return FakeLink()
        }
        override fun appleChannel(address: String, log: (String) -> Unit): ControlLink = throw IOException("no")
        override suspend fun findJbl(model: JblModel, address: String, log: (String) -> Unit): LeTarget? = null
        override suspend fun findQcy(company: Int, address: String, log: (String) -> Unit, cycles: Int, includeRemembered: Boolean): QcyFound? {
            finds++
            return gate?.await() ?: found
        }
        override suspend fun findSennheiser(names: List<String>, address: String, log: (String) -> Unit): LeTarget? = null
        override suspend fun findNamedLe(names: List<String>, address: String, log: (String) -> Unit): LeTarget? = null
    }

    private val device = Paired("AA:BB:CC:DD:EE:01", "QCY MeloBuds A30", Brand.QCY)
    private val platform = PlatformInfo("Android", "Android 17", false, 37, "Phone", "test")

    private fun connection(t: FakeTransport, scope: CoroutineScope) = EarbudsConnection(scope, t, platform)

    @Test
    fun aSecondConnectForTheSameEarbudsDoesNotCancelTheOpeningUnderWay() {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val t = FakeTransport()
            val gate = CompletableDeferred<QcyFound?>()
            t.gate = gate
            val c = connection(t, scope)
            c.connect(device)
            assertTrue(c.status.value is LinkStatus.Connecting)
            // The status notification starting while the screens are opening the channel.
            c.connect(device)
            assertEquals(1, t.finds)
            gate.complete(QcyFound(Target("AA:BB:CC:DD:EE:02"), QcyAdvert(0x8076, device.address, device.address, 70, 30, 65)))
            assertTrue(c.status.value is LinkStatus.Connected)
            c.connect(device)
            assertEquals(1, t.finds)
            assertEquals(1, t.envelopes)
            c.disconnect()
            assertTrue(c.status.value is LinkStatus.Idle)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun releasingTheChannelKeepsTheFailureOnShowAndConnectingAgainStillWorks() {
        QcySpec.nudgeMs = 0
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        try {
            val t = FakeTransport()
            val c = connection(t, scope)
            c.connect(device)
            assertTrue(c.status.value is LinkStatus.Failed)
            val findsAfterFailure = t.finds
            // Nobody needs the channel any more: the error and its report stay.
            c.disconnect(keepFailure = true)
            assertTrue(c.status.value is LinkStatus.Failed)
            // A failed attempt does not block a fresh opening.
            c.connect(device)
            assertTrue(t.finds > findsAfterFailure)
            assertTrue(c.status.value is LinkStatus.Failed)
            c.disconnect()
            assertTrue(c.status.value is LinkStatus.Idle)
        } finally {
            scope.cancel()
        }
    }
}
