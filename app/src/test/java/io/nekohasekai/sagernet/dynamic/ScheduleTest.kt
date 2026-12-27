package io.nekohasekai.sagernet.dynamic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {

    private val fridayEveningToSaturdayMorning = DynamicSignal.Schedule(setOf(5), 22 * 60, 6 * 60)
    private val sundayWraparound = DynamicSignal.Schedule(setOf(7), 1320, 60)
    private val sameDayWindow = DynamicSignal.Schedule(setOf(1), 540, 1020)
    private val fullDayWindow = DynamicSignal.Schedule(setOf(1), 600, 600)
    private val fullDayFromMidnight = DynamicSignal.Schedule(setOf(1), 0, 0)

    @Test
    fun crossingMidnightIsActiveOnStartDayAfterStartMinute() {
        assertTrue(fridayEveningToSaturdayMorning.isActive(5, 23 * 60))
    }

    @Test
    fun crossingMidnightIsActiveNextDayBeforeEndMinute() {
        assertTrue(fridayEveningToSaturdayMorning.isActive(6, 359))
    }

    @Test
    fun crossingMidnightIsNotActiveAtEndMinuteNextDay() {
        assertFalse(fridayEveningToSaturdayMorning.isActive(6, 360))
    }

    @Test
    fun crossingMidnightIsNotActiveBeforeStartMinuteSameDay() {
        assertFalse(fridayEveningToSaturdayMorning.isActive(5, 300))
    }

    @Test
    fun crossingMidnightIsNotActiveLateNextDay() {
        assertFalse(fridayEveningToSaturdayMorning.isActive(6, 1380))
    }

    @Test
    fun sundayScheduleWrapsToMondayBeforeEndMinute() {
        assertTrue(sundayWraparound.isActive(1, 30))
    }

    @Test
    fun sameDayWindowIsActiveAtStartMinute() {
        assertTrue(sameDayWindow.isActive(1, 540))
    }

    @Test
    fun sameDayWindowIsNotActiveAtEndMinute() {
        assertFalse(sameDayWindow.isActive(1, 1020))
    }

    @Test
    fun fullDayWindowIsNotActiveBeforeStartMinuteOnListedDay() {
        assertFalse(fullDayWindow.isActive(1, 599))
    }

    @Test
    fun fullDayWindowIsActiveAtStartMinuteOnListedDay() {
        assertTrue(fullDayWindow.isActive(1, 600))
    }

    @Test
    fun fullDayWindowIsActiveNextDayBeforeStartMinute() {
        assertTrue(fullDayWindow.isActive(2, 599))
    }

    @Test
    fun fullDayWindowIsNotActiveNextDayAtStartMinute() {
        assertFalse(fullDayWindow.isActive(2, 600))
    }

    @Test
    fun midnightToMidnightWindowIsActiveAtEndOfListedDay() {
        assertTrue(fullDayFromMidnight.isActive(1, 1439))
    }

    @Test
    fun midnightToMidnightWindowIsNotActiveAtStartOfNextDay() {
        assertFalse(fullDayFromMidnight.isActive(2, 0))
    }
}
