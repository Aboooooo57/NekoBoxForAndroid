package io.nekohasekai.sagernet.dynamic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicEditingTest {

    @Test
    fun drivingTemplateHasAndroidAuto() {
        val mode = DynamicEditing.newMode(Template.DRIVING, "d", "Driving")
        assertEquals("d", mode.id)
        assertEquals("Driving", mode.name)
        assertTrue(mode.enabled)
        assertEquals(0L, mode.profileId)
        assertEquals(listOf(DynamicSignal.AndroidAuto), mode.signals)
    }

    @Test
    fun sleepTemplateCoversEveryDay() {
        val schedule = DynamicEditing.newMode(Template.SLEEP, "s", "Sleep")
            .signals.single() as DynamicSignal.Schedule
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), schedule.days)
        assertEquals(23 * 60, schedule.startMinute)
        assertEquals(7 * 60, schedule.endMinute)
    }

    @Test
    fun workTemplateCoversWeekdays() {
        val schedule = DynamicEditing.newMode(Template.WORK, "w", "Work")
            .signals.single() as DynamicSignal.Schedule
        assertEquals(setOf(1, 2, 3, 4, 5), schedule.days)
        assertEquals(9 * 60, schedule.startMinute)
        assertEquals(17 * 60, schedule.endMinute)
    }

    @Test
    fun customTemplateHasNoSignals() {
        assertTrue(DynamicEditing.newMode(Template.CUSTOM, "c", "Custom").signals.isEmpty())
    }

    @Test
    fun moveReordersForward() {
        val modes = mutableListOf(mode("a"), mode("b"), mode("c"), mode("d"))
        DynamicEditing.move(modes, 0, 2)
        assertEquals(listOf("b", "c", "a", "d"), modes.map { it.id })
    }

    @Test
    fun moveReordersBackward() {
        val modes = mutableListOf(mode("a"), mode("b"), mode("c"), mode("d"))
        DynamicEditing.move(modes, 3, 1)
        assertEquals(listOf("a", "d", "b", "c"), modes.map { it.id })
    }

    @Test
    fun reorderFollowsTheGivenOrder() {
        val modes = listOf(mode("a"), mode("b"), mode("c"))
        assertEquals(
            listOf("c", "a", "b"),
            DynamicEditing.reorder(modes, listOf("c", "a", "b")).map { it.id }
        )
    }

    @Test
    fun reorderKeepsUnknownModesAtTheEndAndIgnoresDeletedOnes() {
        val modes = listOf(mode("x"), mode("a"), mode("y"), mode("b"))
        assertEquals(
            listOf("b", "a", "x", "y"),
            DynamicEditing.reorder(modes, listOf("b", "gone", "a")).map { it.id }
        )
    }

    @Test
    fun learnedConflictFindsEqualMode() {
        val learned = DynamicSignal.LearnedMode(1, 2, 3, 4, 5, 6)
        val settings = DynamicSettings(modes = listOf(mode("a", listOf(learned)), mode("b")))
        assertEquals("a", DynamicEditing.learnedConflict(settings, learned, null)?.id)
    }

    @Test
    fun learnedConflictExcludesGivenMode() {
        val learned = DynamicSignal.LearnedMode(1, 2, 3, 4, 5, 6)
        val settings = DynamicSettings(modes = listOf(mode("a", listOf(learned))))
        assertNull(DynamicEditing.learnedConflict(settings, learned, "a"))
    }

    @Test
    fun learnedConflictReturnsNullWhenNone() {
        val settings = DynamicSettings(modes = listOf(mode("a")))
        assertNull(
            DynamicEditing.learnedConflict(
                settings, DynamicSignal.LearnedMode(1, 2, 3, 4, 5, 6), null
            )
        )
    }

    @Test
    fun needsRestartHintFalseForSingleSelectorGroup() {
        assertFalse(DynamicEditing.needsRestartHint(listOf(5L, 5L), setOf(5L)))
    }

    @Test
    fun needsRestartHintTrueForSingleNonSelectorGroup() {
        assertTrue(DynamicEditing.needsRestartHint(listOf(5L, 5L), setOf(6L)))
    }

    @Test
    fun needsRestartHintTrueForMultipleGroups() {
        assertTrue(DynamicEditing.needsRestartHint(listOf(5L, 5L, 6L), setOf(5L, 6L)))
    }

    @Test
    fun needsRestartHintFalseWithNothingToSwitchBetween() {
        assertFalse(DynamicEditing.needsRestartHint(emptyList(), setOf(5L)))
        assertFalse(DynamicEditing.needsRestartHint(listOf(5L), setOf(6L)))
    }

    @Test
    fun formatMinutePadsBoth() {
        assertEquals("09:05", DynamicEditing.formatMinute(9 * 60 + 5))
    }

    @Test
    fun formatMinuteHandlesMidnight() {
        assertEquals("00:00", DynamicEditing.formatMinute(0))
    }

    @Test
    fun formatMinuteHandlesEndOfDay() {
        assertEquals("23:59", DynamicEditing.formatMinute(1439))
    }

    private fun mode(id: String, signals: List<DynamicSignal> = emptyList()) =
        DynamicMode(id, id, true, 0L, signals)
}
