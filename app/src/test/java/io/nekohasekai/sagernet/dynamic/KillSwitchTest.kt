package io.nekohasekai.sagernet.dynamic

import io.nekohasekai.sagernet.dynamic.KillSwitch.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class KillSwitchTest {

    private fun onStop(
        enabled: Boolean = true,
        hasTunnel: Boolean = true,
        restart: Boolean = false,
        failure: Boolean = false,
        wasProtected: Boolean = true,
    ) = KillSwitch.onStop(enabled, hasTunnel, restart, failure, wasProtected)

    @Test
    fun switchKeepsTheTunnel() = assertEquals(Action.HOLD, onStop(restart = true))

    @Test
    fun failedSwitchStaysBlocked() = assertEquals(Action.BLOCK, onStop(failure = true))

    @Test
    fun retryWhileBlockedKeepsTheTunnel() =
        assertEquals(Action.HOLD, onStop(restart = true, wasProtected = true))

    @Test
    fun deliberateStopAlwaysReleases() {
        for (enabled in listOf(true, false)) for (tunnel in listOf(true, false)) for (was in listOf(true, false)) {
            assertEquals(
                Action.RELEASE,
                onStop(enabled = enabled, hasTunnel = tunnel, wasProtected = was)
            )
        }
    }

    @Test
    fun failedFirstConnectionReleases() =
        assertEquals(Action.RELEASE, onStop(failure = true, wasProtected = false))

    @Test
    fun offNeverKeepsTheTunnel() {
        assertEquals(Action.RELEASE, onStop(enabled = false, restart = true))
        assertEquals(Action.RELEASE, onStop(enabled = false, failure = true))
    }

    @Test
    fun withoutATunnelThereIsNothingToKeep() {
        assertEquals(Action.RELEASE, onStop(hasTunnel = false, restart = true))
        assertEquals(Action.RELEASE, onStop(hasTunnel = false, failure = true))
    }
}
