package com.awd.huaface

import com.awd.huaface.data.ble.ReconnectRecoveryPolicy
import com.awd.huaface.data.ble.ReconnectRecoveryPolicy.Action
import com.awd.huaface.data.ble.ReconnectRecoveryPolicy.Failure
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pemulihan reconnect satu sesi: op2 timeout -> retry -> pairing segar. */
class ReconnectRecoveryTest {

    @Test
    fun op2Timeout_retriesSavedKeyOnceOnNewChannel() {
        assertEquals(
            Action.RETRY_SAVED_KEY_ON_NEW_CHANNEL,
            ReconnectRecoveryPolicy.decide(Failure.TIMEOUT, true, 1, false, 0)
        )
    }

    @Test
    fun op2TimeoutAgain_discardsStaleKeyAndPairsFresh() {
        assertEquals(
            Action.FRESH_PAIRING,
            ReconnectRecoveryPolicy.decide(Failure.TIMEOUT, true, 2, false, 1)
        )
    }

    @Test
    fun keyRejected_freshPairingImmediately() {
        assertEquals(
            Action.FRESH_PAIRING,
            ReconnectRecoveryPolicy.decide(Failure.KEY_REJECTED, true, 1, false, 0)
        )
    }

    @Test
    fun connectionClosedDuringFresh_reconnectsChannel() {
        assertEquals(
            Action.RECONNECT_CHANNEL,
            ReconnectRecoveryPolicy.decide(Failure.CONNECTION_CLOSED, false, 0, true, 0)
        )
    }

    @Test
    fun freshAlreadyTriedAndFailed_givesUpToRebindDialog() {
        assertEquals(
            Action.GIVE_UP,
            ReconnectRecoveryPolicy.decide(Failure.TIMEOUT, false, 2, true, 2)
        )
        assertEquals(
            Action.GIVE_UP,
            ReconnectRecoveryPolicy.decide(Failure.OTHER, false, 0, true, 0)
        )
    }

    @Test
    fun classify_timeoutClosedRejected() {
        assertEquals(Failure.TIMEOUT, ReconnectRecoveryPolicy.classify("Timeout 8s at stage HiChain op=2 step 1", false))
        assertEquals(Failure.CONNECTION_CLOSED, ReconnectRecoveryPolicy.classify("Bluetooth connection closed", false))
        assertEquals(Failure.KEY_REJECTED, ReconnectRecoveryPolicy.classify("anything", true))
        assertEquals(Failure.OTHER, ReconnectRecoveryPolicy.classify("boom", false))
    }
}
