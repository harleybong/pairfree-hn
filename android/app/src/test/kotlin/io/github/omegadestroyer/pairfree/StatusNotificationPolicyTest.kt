package io.github.omegadestroyer.pairfree

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.Value
import io.github.omegadestroyer.pairfree.status.QcyNotificationPolicy
import io.github.omegadestroyer.pairfree.status.StatusNotificationText
import io.github.omegadestroyer.pairfree.status.StatusSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The QCY status notification after its control channel is let go behind the screens
 * (MeloBuds A30, 2026-12-16): leaving PairFree dropped the channel and the notification
 * with it, even with the notification configured on, and coming back reconnected.
 */
class StatusNotificationPolicyTest {
    @Test fun qcyNotificationStaysWithoutTheChannelWhileSoundIsConnected() {
        assertTrue(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = true, withinGrace = false))
        assertTrue(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = null, withinGrace = false))
        assertTrue(QcyNotificationPolicy.keepAfterFailure(Brand.QCY, audioConnected = true, withinGrace = false))
    }

    @Test fun qcyNotificationEndsWhenTheEarbudsAreGoneOrTheUserSwitches() {
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = false, withinGrace = false))
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = true, audioConnected = true, withinGrace = false))
        assertFalse(QcyNotificationPolicy.keepAfterFailure(Brand.QCY, audioConnected = false, withinGrace = false))
    }

    @Test fun theStartGraceCoversTheSoundProfileStillArriving() {
        assertTrue(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = false, withinGrace = true))
        assertTrue(QcyNotificationPolicy.keepAfterFailure(Brand.QCY, audioConnected = false, withinGrace = true))
    }

    @Test fun multipointSoundOnTheOtherDeviceKeepsTheNotification() {
        // v1.3.1 still dropped it: the release broadcast and the sound check both
        // treated sound on the PC as the earbuds leaving this phone for good.
        assertTrue(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = false, withinGrace = false, channelReleased = true, audioSeenConnected = false))
        assertTrue(QcyNotificationPolicy.keepAfterFailure(Brand.QCY, audioConnected = false, withinGrace = false, channelReleased = true, audioSeenConnected = false))
        assertTrue(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = false))
    }

    @Test fun soundThatWasHereAndWentEndsTheNotification() {
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = false, withinGrace = false, channelReleased = true, audioSeenConnected = true))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = true))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = false, audioSeenConnected = false))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.SOUNDPEATS, audioConnected = false, channelReleased = true, audioSeenConnected = false))
    }

    @Test fun otherBrandsKeepTheOldBehaviour() {
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.SOUNDPEATS, screensVisible = false, audioConnected = true, withinGrace = true))
        assertFalse(QcyNotificationPolicy.keepAfterFailure(Brand.SOUNDPEATS, audioConnected = true, withinGrace = true))
    }

    @Test fun theLastReadingSurvivesTheServiceRestarting() {
        // Screenshot 2026-12-17: after the process restarted, the notification was
        // only a name and Connected, with no battery, modes or buttons.
        val state = EarbudState(
            values = mapOf(
                Command.BATTERY_LEFT to Value.Number(80),
                Command.BATTERY_RIGHT to Value.Number(75),
                Command.BATTERY_CASE to Value.Number(60),
                Command.ANC_MODE to Value.Number(1),
                Command.GAME_MODE to Value.Switch(true),
                Command.MULTIPOINT to Value.Switch(true),
                Command.LDAC to Value.Switch(false),
            ),
            batteryCharging = mapOf(Command.BATTERY_CASE to true),
        )
        val groups = listOf(SettingGroup("qcy", SettingTab.DEVICE, listOf(Setting.Toggle("wind_detection", on = true))))
        val encoded = StatusSnapshot.encode(state, groups, atSeconds = 1_000)!!
        val restored = StatusSnapshot.decode(encoded, nowSeconds = 2_000)!!
        assertEquals(80, restored.first.batteryLeft)
        assertEquals(75, restored.first.batteryRight)
        assertEquals(60, restored.first.batteryCase)
        assertEquals(true, restored.first.battery(Command.BATTERY_CASE)?.charging)
        assertEquals(1, restored.first.number(Command.ANC_MODE))
        assertEquals(true, restored.first.switch(Command.GAME_MODE))
        assertEquals(true, restored.first.switch(Command.MULTIPOINT))
        assertEquals(false, restored.first.switch(Command.LDAC))
        val toggle = restored.second.single().settings.single() as Setting.Toggle
        assertEquals("wind_detection", toggle.key)
        assertTrue(toggle.on)
        assertEquals(1_000L, restored.third)
        assertTrue(StatusSnapshot.sameReading(encoded, StatusSnapshot.encode(state, groups, atSeconds = 9_999)!!))
    }

    @Test fun aStaleOrEmptyReadingIsNotShownAsCurrent() {
        assertNull(StatusSnapshot.encode(EarbudState(), emptyList(), atSeconds = 1_000))
        val encoded = StatusSnapshot.encode(
            EarbudState(values = mapOf(Command.BATTERY_LEFT to Value.Number(80))),
            emptyList(),
            atSeconds = 1_000,
        )!!
        assertNull(StatusSnapshot.decode(encoded, nowSeconds = 1_000 + 8L * 24 * 60 * 60))
        assertNull(StatusSnapshot.decode("nonsense", nowSeconds = 2_000))
        assertNull(StatusSnapshot.decode(null, nowSeconds = 2_000))
    }

    @Test fun theCleanNotificationShowsEachModeOnce() {
        // Screenshot 2026-12-17: the reading repeated in the header, the body,
        // the custom chips and the system actions. One modes line, active
        // modes only, and the buttons named for what they change.
        assertEquals(
            "Cancelamento  ·  Multipoint: ligado",
            StatusNotificationText.modes(
                noise = "Cancelamento", gameOn = false, multipointOn = true, ldacOn = false,
                gameLabel = "Modo jogo: ligado", multipointLabel = "Multipoint: ligado",
                ldacLabel = "LDAC: ligado", age = null,
            ),
        )
        assertEquals(
            "Transparência  ·  Modo jogo: ligado  ·  LDAC: ligado",
            StatusNotificationText.modes(
                noise = "Transparência", gameOn = true, multipointOn = false, ldacOn = true,
                gameLabel = "Modo jogo: ligado", multipointLabel = "Multipoint: ligado",
                ldacLabel = "LDAC: ligado", age = null,
            ),
        )
        assertFalse(StatusNotificationText.showAge(channelReleased = true, ageMinutes = 14))
        assertTrue(StatusNotificationText.showAge(channelReleased = true, ageMinutes = 15))
        assertFalse(StatusNotificationText.showAge(channelReleased = false, ageMinutes = 60))
    }

    @Test fun anUnknownSoundAnswerDoesNotKeepTheNotificationForEver() {
        val past = QcyNotificationPolicy.UNCONFIRMED_TIMEOUT_MS + 1
        // audio null, restart after restart: the age is persisted, so the
        // deadline still ends it instead of each restart starting over.
        assertTrue(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = null, channelReleased = true, audioSeenConnected = false, unconfirmedAgeMs = 60_000))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = null, channelReleased = true, audioSeenConnected = false, unconfirmedAgeMs = past))
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = null, withinGrace = false, channelReleased = true, audioSeenConnected = false, unconfirmedAgeMs = past))
        assertFalse(QcyNotificationPolicy.keepAfterFailure(Brand.QCY, audioConnected = null, withinGrace = false, channelReleased = true, audioSeenConnected = false, unconfirmedAgeMs = past))
    }

    @Test fun knownMultipointStillEndsAtTheDeadline() {
        val past = QcyNotificationPolicy.UNCONFIRMED_TIMEOUT_MS + 1
        // Sound on the other device is the released state itself: known
        // Multipoint does not make an unconfirmed notification eternal.
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = false, multipointOn = true, unconfirmedAgeMs = past))
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.QCY, screensVisible = false, audioConnected = false, withinGrace = false, channelReleased = true, audioSeenConnected = false, multipointOn = true, unconfirmedAgeMs = past))
        // Multipoint off or unknown, or sound that was here and went: deadline.
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = false, multipointOn = false, unconfirmedAgeMs = past))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = false, multipointOn = null, unconfirmedAgeMs = past))
        assertFalse(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = false, channelReleased = true, audioSeenConnected = true, multipointOn = true, unconfirmedAgeMs = past))
        // Sound confirmed here needs no exception at any age.
        assertTrue(QcyNotificationPolicy.keepAfterLinkCheck(Brand.QCY, audioConnected = true, channelReleased = true, audioSeenConnected = true, multipointOn = false, unconfirmedAgeMs = past))
    }

    @Test fun theRereadWaitsForSoundHereAndFifteenMinutesOfAge() {
        val now = 10_000_000_000L
        val fresh = now / 1000 - 14 * 60
        val old = now / 1000 - 15 * 60
        assertTrue(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = true, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        assertTrue(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = true, screensVisible = false, lastReadingAtSeconds = 0, nowMs = now, nextAttemptAtMs = 0))
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = true, screensVisible = false, lastReadingAtSeconds = fresh, nowMs = now, nextAttemptAtMs = 0))
        // Sound on the other device, or unknown: never steal the channel to read.
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = false, channelReleased = true, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = null, channelReleased = true, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        // Screens open, channel held, other brands and a persisted next
        // attempt in the future (a restart keeps the schedule) all wait.
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = true, screensVisible = true, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = false, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.SOUNDPEATS, audioConnected = true, channelReleased = true, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = 0))
        assertFalse(QcyNotificationPolicy.rereadDue(Brand.QCY, audioConnected = true, channelReleased = true, screensVisible = false, lastReadingAtSeconds = old, nowMs = now, nextAttemptAtMs = now + 60_000))
    }

    @Test fun theNotificationNeverOpensTheQcyChannelInTheBackground() {
        assertFalse(QcyNotificationPolicy.openChannelOnShow(Brand.QCY, screensVisible = false))
        assertTrue(QcyNotificationPolicy.openChannelOnShow(Brand.QCY, screensVisible = true))
        assertTrue(QcyNotificationPolicy.openChannelOnShow(Brand.SOUNDPEATS, screensVisible = false))
    }
}
