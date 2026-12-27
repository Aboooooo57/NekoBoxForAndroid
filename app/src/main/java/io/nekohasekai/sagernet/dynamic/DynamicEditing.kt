package io.nekohasekai.sagernet.dynamic

enum class Template { DRIVING, SLEEP, WORK, CUSTOM }

object DynamicEditing {

    fun newMode(template: Template, id: String, name: String): DynamicMode {
        val signals: List<DynamicSignal> = when (template) {
            Template.DRIVING -> listOf(DynamicSignal.AndroidAuto)
            Template.SLEEP -> listOf(
                DynamicSignal.Schedule(setOf(1, 2, 3, 4, 5, 6, 7), 23 * 60, 7 * 60)
            )
            Template.WORK -> listOf(
                DynamicSignal.Schedule(setOf(1, 2, 3, 4, 5), 9 * 60, 17 * 60)
            )
            Template.CUSTOM -> emptyList()
        }
        return DynamicMode(id = id, name = name, enabled = true, profileId = 0L, signals = signals)
    }

    fun move(modes: MutableList<DynamicMode>, from: Int, to: Int) {
        if (from < 0 || from >= modes.size || to < 0 || to >= modes.size) return
        val item = modes.removeAt(from)
        modes.add(to, item)
    }

    /** Sorts [modes] by [order]; modes missing from [order] keep their order at the end. */
    fun reorder(modes: List<DynamicMode>, order: List<String>): List<DynamicMode> =
        modes.sortedBy { mode ->
            order.indexOf(mode.id).let { if (it == -1) Int.MAX_VALUE else it }
        }

    fun learnedConflict(
        settings: DynamicSettings,
        reading: DynamicSignal.LearnedMode,
        exceptModeId: String?,
    ): DynamicMode? {
        return settings.modes.firstOrNull { mode ->
            mode.id != exceptModeId && mode.signals.any { it == reading }
        }
    }

    /** [groupIdsOfTargets] has one entry per distinct config. */
    fun needsRestartHint(groupIdsOfTargets: List<Long>, selectorGroupIds: Set<Long>): Boolean {
        if (groupIdsOfTargets.size < 2) return false
        val distinct = groupIdsOfTargets.toSet()
        return !(distinct.size == 1 && distinct.first() in selectorGroupIds)
    }

    fun formatMinute(minute: Int): String {
        val h = minute / 60
        val m = minute % 60
        return "%02d:%02d".format(h, m)
    }
}
