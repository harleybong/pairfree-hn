package io.github.omegadestroyer.pairfree

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.status.QcyNotificationPolicy
import org.junit.jupiter.api.Assertions.assertFalse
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

    @Test fun otherBrandsKeepTheOldBehaviour() {
        assertFalse(QcyNotificationPolicy.keepAfterChannelLoss(Brand.SOUNDPEATS, screensVisible = false, audioConnected = true, withinGrace = true))
        assertFalse(QcyNotificationPolicy.keepAfterFailure(Brand.SOUNDPEATS, audioConnected = true, withinGrace = true))
    }

    @Test fun theNotificationNeverOpensTheQcyChannelInTheBackground() {
        assertFalse(QcyNotificationPolicy.openChannelOnShow(Brand.QCY, screensVisible = false))
        assertTrue(QcyNotificationPolicy.openChannelOnShow(Brand.QCY, screensVisible = true))
        assertTrue(QcyNotificationPolicy.openChannelOnShow(Brand.SOUNDPEATS, screensVisible = false))
    }
}
