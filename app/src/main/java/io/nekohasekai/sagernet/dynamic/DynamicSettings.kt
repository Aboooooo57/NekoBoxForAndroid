package io.nekohasekai.sagernet.dynamic

data class DynamicSettings(
    val enabled: Boolean = false,
    val defaultProfileId: Long = 0,
    val enterDelaySeconds: Int = 5,
    val exitDelaySeconds: Int = 120,
    val modes: List<DynamicMode> = emptyList(),
)

data class DynamicMode(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val profileId: Long,
    val signals: List<DynamicSignal>,
)

sealed class DynamicSignal {
    object AndroidAuto : DynamicSignal()
    data class BluetoothDevice(val address: String, val name: String) : DynamicSignal()
    object AnyDoNotDisturb : DynamicSignal()
    data class LearnedMode(
        val interruptionFilter: Int,
        val priorityCategories: Int,
        val priorityCallSenders: Int,
        val priorityMessageSenders: Int,
        val suppressedVisualEffects: Int,
        val priorityConversationSenders: Int,
    ) : DynamicSignal()

    data class Schedule(
        val days: Set<Int>,
        val startMinute: Int,
        val endMinute: Int,
    ) : DynamicSignal() {

        fun isActive(dayOfWeek: Int, minuteOfDay: Int): Boolean {
            if (days.isEmpty()) return false
            if (startMinute < endMinute) {
                return dayOfWeek in days && minuteOfDay >= startMinute && minuteOfDay < endMinute
            }
            // Window crosses midnight: it covers the start day after startMinute and
            // the following day before endMinute. When startMinute == endMinute this is
            // a 24-hour window beginning at that minute on a listed day and ending at
            // the same minute the next day.
            if (dayOfWeek in days && minuteOfDay >= startMinute) return true
            val previousDay = if (dayOfWeek == 1) 7 else dayOfWeek - 1
            return previousDay in days && minuteOfDay < endMinute
        }
    }
}
