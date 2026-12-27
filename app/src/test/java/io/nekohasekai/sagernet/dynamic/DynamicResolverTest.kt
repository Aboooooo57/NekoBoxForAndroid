package io.nekohasekai.sagernet.dynamic

import io.nekohasekai.sagernet.dynamic.DynamicResolver.Decision
import io.nekohasekai.sagernet.dynamic.DynamicResolver.Input
import io.nekohasekai.sagernet.dynamic.DynamicResolver.Result
import io.nekohasekai.sagernet.dynamic.DynamicResolver.State
import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicResolverTest {

    private val car = DynamicSignal.AndroidAuto
    private val dnd = DynamicSignal.AnyDoNotDisturb
    private val modeA = DynamicMode("a", "Car", true, 10, listOf(car, DynamicSignal.BluetoothDevice("AA:BB", "x")))
    private val modeB = DynamicMode("b", "DND", true, 20, listOf(dnd))
    private val baseSettings = DynamicSettings(true, 1, 5, 120, listOf(modeA, modeB))
    private val existingIds = setOf(1L, 10L, 20L)

    private fun resolve(
        state: State,
        now: Long,
        signals: Set<DynamicSignal>,
        selected: Long = 1,
        settings: DynamicSettings = baseSettings,
        existing: Set<Long> = existingIds,
    ): Result = DynamicResolver.resolve(Input(settings, signals, existing, selected, state, now))

    @Test
    fun disabledSettingsReturnKeepWithEmptyState() {
        val result = resolve(State("a", "b", 3, true), 0, setOf(car), settings = baseSettings.copy(enabled = false))
        assertEquals(Result(Decision.Keep, State()), result)
    }

    @Test
    fun idleWithNoSignalsReturnsKeepWithEmptyState() {
        assertEquals(Result(Decision.Keep, State()), resolve(State(), 0, emptySet()))
    }

    @Test
    fun enteringModeWaitsForEnterDelay() {
        val result = resolve(State(), 1000, setOf(car))
        assertEquals(Result(Decision.WaitUntil(6000), State(null, "a", 1000)), result)
    }

    @Test
    fun stillWaitingBeforeEnterDelayElapses() {
        val pending = resolve(State(), 1000, setOf(car))
        assertEquals(Decision.WaitUntil(6000), resolve(pending.state, 5999, setOf(car)).decision)
    }

    @Test
    fun entersModeAfterEnterDelayElapses() {
        val pending = resolve(State(), 1000, setOf(car))
        assertEquals(Result(Decision.SwitchTo(10), State("a")), resolve(pending.state, 6000, setOf(car)))
    }

    @Test
    fun signalClearedWhilePendingFlapsBackToKeep() {
        val pending = resolve(State(), 1000, setOf(car))
        assertEquals(Result(Decision.Keep, State()), resolve(pending.state, 3000, emptySet()))
    }

    @Test
    fun bluetoothAddressMatchingIsCaseInsensitive() {
        val signals = setOf(DynamicSignal.BluetoothDevice("aa:bb", "other"))
        assertEquals(Decision.WaitUntil(6000), resolve(State(), 1000, signals).decision)
    }

    @Test
    fun firstMatchingModeHasPriority() {
        assertEquals("a", resolve(State(), 0, setOf(car, dnd)).state.pendingModeId)
    }

    @Test
    fun disabledModeIsSkippedWhenChoosingPendingMode() {
        val result = resolve(
            State(),
            0,
            setOf(car, dnd),
            settings = baseSettings.copy(modes = listOf(modeA.copy(enabled = false), modeB)),
        )
        assertEquals("b", result.state.pendingModeId)
    }

    @Test
    fun exitingModeWaitsForExitDelay() {
        val result = resolve(State("a"), 0, emptySet(), selected = 10)
        assertEquals(Decision.WaitUntil(120000), result.decision)
    }

    @Test
    fun exitingModeRecordsPendingSinceAtStart() {
        val result = resolve(State("a"), 0, emptySet(), selected = 10)
        assertEquals(0L, result.state.pendingSinceMillis)
    }

    @Test
    fun stillWaitingBeforeExitDelayElapses() {
        val exiting = resolve(State("a"), 0, emptySet(), selected = 10)
        assertEquals(Decision.WaitUntil(120000), resolve(exiting.state, 119999, emptySet(), selected = 10).decision)
    }

    @Test
    fun exitsModeAfterExitDelayElapses() {
        val exiting = resolve(State("a"), 0, emptySet(), selected = 10)
        assertEquals(Result(Decision.SwitchTo(1), State()), resolve(exiting.state, 120000, emptySet(), selected = 10))
    }

    @Test
    fun preemptingActiveModeUsesEnterDelay() {
        assertEquals(Decision.WaitUntil(5000), resolve(State("b"), 0, setOf(car, dnd), selected = 20).decision)
    }

    @Test
    fun exitingInactiveModeUsesExitDelay() {
        assertEquals(Decision.WaitUntil(120000), resolve(State("a"), 0, setOf(dnd), selected = 10).decision)
    }

    @Test
    fun deletedAppliedModeUsesExitDelay() {
        assertEquals(Decision.WaitUntil(120000), resolve(State("gone"), 0, emptySet(), selected = 10).decision)
    }

    @Test
    fun pendingModeChangeRestartsDelayFromNow() {
        val result = resolve(State(null, "a", 0), 4000, setOf(dnd))
        assertEquals(Result(Decision.WaitUntil(9000), State(null, "b", 4000)), result)
    }

    @Test
    fun clockGoingBackwardsRestartsDelayFromEarlierTime() {
        val result = resolve(State(null, "a", 9000), 1000, setOf(car))
        assertEquals(Result(Decision.WaitUntil(6000), State(null, "a", 1000)), result)
    }

    @Test
    fun manualOverrideKeepsAppliedMode() {
        val result = resolve(State("a", manualOverride = true), 0, setOf(car), selected = 1)
        assertEquals(Result(Decision.Keep, State("a", manualOverride = true)), result)
    }

    @Test
    fun manualOverridePersistsWhilePending() {
        val result = resolve(State("a", manualOverride = true), 0, emptySet(), selected = 20)
        assertEquals(true, result.state.manualOverride)
    }

    @Test
    fun manualOverrideEndsWhenModeChanges() {
        val result = resolve(State("a", null, 0, true), 120000, emptySet(), selected = 20)
        assertEquals(Result(Decision.SwitchTo(1), State()), result)
    }

    @Test
    fun reappliesModeWithoutManualOverride() {
        assertEquals(Decision.SwitchTo(10), resolve(State("a"), 0, setOf(car), selected = 1).decision)
    }

    @Test
    fun alreadySelectedTargetKeepsCurrentMode() {
        assertEquals(Decision.Keep, resolve(State("a"), 0, setOf(car), selected = 10).decision)
    }

    @Test
    fun zeroDelaySwitchesImmediately() {
        val zero = baseSettings.copy(enterDelaySeconds = 0, exitDelaySeconds = 0)
        assertEquals(Result(Decision.SwitchTo(10), State("a")), resolve(State(), 7, setOf(car), settings = zero))
    }

    @Test
    fun deletedTargetKeepsAppliedMode() {
        val zero = baseSettings.copy(enterDelaySeconds = 0, exitDelaySeconds = 0)
        assertEquals(Result(Decision.Keep, State("a")), resolve(State(), 7, setOf(car), settings = zero, existing = setOf(1L)))
    }

    @Test
    fun zeroProfileTargetKeepsCurrentMode() {
        val zero = baseSettings.copy(defaultProfileId = 0, enterDelaySeconds = 0, exitDelaySeconds = 0)
        val result = resolve(State("a"), 7, emptySet(), selected = 10, settings = zero, existing = setOf(0L, 10L))
        assertEquals(Decision.Keep, result.decision)
    }

    @Test
    fun onManualSelectionSetsManualOverride() {
        assertEquals(State("a", manualOverride = true), DynamicResolver.onManualSelection(State("a")))
    }

    @Test
    fun noOverflowWithLargeExitDelay() {
        val big = DynamicSettings(true, 1, 5, 2_000_000_000, listOf(modeA))
        val result = resolve(State("a"), 0, emptySet(), selected = 10, settings = big)
        assertEquals(Decision.WaitUntil(2_000_000_000_000), result.decision)
    }
}
