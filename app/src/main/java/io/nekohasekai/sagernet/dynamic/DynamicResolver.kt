package io.nekohasekai.sagernet.dynamic

object DynamicResolver {

    data class State(
        val appliedModeId: String? = null,
        val pendingModeId: String? = null,
        val pendingSinceMillis: Long? = null,
        val manualOverride: Boolean = false,
    )

    data class Input(
        val settings: DynamicSettings,
        val activeSignals: Set<DynamicSignal>,
        val existingProfileIds: Set<Long>,
        val selectedProfileId: Long,
        val state: State,
        val nowMillis: Long,
    )

    sealed class Decision {
        object Keep : Decision()
        data class SwitchTo(val profileId: Long) : Decision()
        data class WaitUntil(val timeMillis: Long) : Decision()
    }

    data class Result(val decision: Decision, val state: State)

    fun resolve(input: Input): Result {
        val settings = input.settings
        if (!settings.enabled) return Result(Decision.Keep, State())

        val state = input.state
        val wanted = wantedModeId(settings, input.activeSignals)

        if (wanted == state.appliedModeId) {
            val cleared = state.copy(pendingModeId = null, pendingSinceMillis = null)
            return if (state.manualOverride) {
                Result(Decision.Keep, cleared)
            } else {
                Result(targetDecision(input, wanted), cleared)
            }
        }

        val pendingMode: String?
        val startedAt: Long
        if (state.pendingModeId != wanted || state.pendingSinceMillis == null) {
            pendingMode = wanted
            startedAt = input.nowMillis
        } else {
            pendingMode = state.pendingModeId
            startedAt = state.pendingSinceMillis!!
        }
        val since = if (input.nowMillis < startedAt) input.nowMillis else startedAt

        val appliedId = state.appliedModeId
        val exit = appliedId != null && !isModeActive(settings, appliedId, input.activeSignals)
        val delaySeconds = if (exit) settings.exitDelaySeconds else settings.enterDelaySeconds

        val elapsedAt = since + delaySeconds * 1000L
        if (input.nowMillis < elapsedAt) {
            return Result(
                Decision.WaitUntil(elapsedAt),
                state.copy(pendingModeId = pendingMode, pendingSinceMillis = since),
            )
        }

        val next = State(appliedModeId = wanted, manualOverride = false)
        return Result(targetDecision(input, wanted), next)
    }

    fun onManualSelection(state: State): State = state.copy(manualOverride = true)

    private fun wantedModeId(settings: DynamicSettings, activeSignals: Set<DynamicSignal>): String? {
        for (mode in settings.modes) {
            if (mode.enabled && mode.signals.any { signalActive(it, activeSignals) }) return mode.id
        }
        return null
    }

    private fun isModeActive(settings: DynamicSettings, modeId: String, activeSignals: Set<DynamicSignal>): Boolean {
        val mode = settings.modes.firstOrNull { it.id == modeId } ?: return false
        return mode.enabled && mode.signals.any { signalActive(it, activeSignals) }
    }

    private fun signalActive(signal: DynamicSignal, activeSignals: Set<DynamicSignal>): Boolean = when (signal) {
        is DynamicSignal.BluetoothDevice ->
            activeSignals.filterIsInstance<DynamicSignal.BluetoothDevice>()
                .any { it.address.equals(signal.address, ignoreCase = true) }
        else -> activeSignals.contains(signal)
    }

    private fun targetDecision(input: Input, wantedModeId: String?): Decision {
        val mode = input.settings.modes.firstOrNull { it.id == wantedModeId }
        val target = mode?.profileId ?: input.settings.defaultProfileId
        if (target == 0L || target !in input.existingProfileIds) return Decision.Keep
        if (target == input.selectedProfileId) return Decision.Keep
        return Decision.SwitchTo(target)
    }
}
