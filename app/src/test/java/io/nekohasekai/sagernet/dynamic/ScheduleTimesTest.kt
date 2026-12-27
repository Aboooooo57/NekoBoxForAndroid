package io.nekohasekai.sagernet.dynamic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduleTimesTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")
    private val berlin: TimeZone = TimeZone.getTimeZone("Europe/Berlin")

    @Test
    fun fridayScheduleIsActiveFridayNight() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        val friday23 = epochMillis(utc, 2027, Calendar.MARCH, 26, 23, 0)
        assertTrue(ScheduleTimes.isActive(schedule, friday23, utc))
    }

    @Test
    fun fridayScheduleIsActiveSaturdayBeforeEnd() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        val saturday05_59 = epochMillis(utc, 2027, Calendar.MARCH, 27, 5, 59)
        assertTrue(ScheduleTimes.isActive(schedule, saturday05_59, utc))
    }

    @Test
    fun sundayMapsToSeven() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(7),
            startMinute = 0,
            endMinute = 10,
        )
        val sunday = epochMillis(utc, 2027, Calendar.MARCH, 28, 0, 5)
        val monday = epochMillis(utc, 2027, Calendar.MARCH, 29, 0, 5)
        assertTrue(ScheduleTimes.isActive(schedule, sunday, utc))
        assertFalse(ScheduleTimes.isActive(schedule, monday, utc))
    }

    @Test
    fun nextBoundaryReturnsStartWhenBeforeIt() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        val before = epochMillis(utc, 2027, Calendar.MARCH, 26, 21, 0)
        val expected = epochMillis(utc, 2027, Calendar.MARCH, 26, 22, 0)
        assertEquals(expected, ScheduleTimes.nextBoundary(listOf(schedule), before, utc))
    }

    @Test
    fun nextBoundaryReturnsEndWhenInside() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        val inside = epochMillis(utc, 2027, Calendar.MARCH, 26, 23, 0)
        val expected = epochMillis(utc, 2027, Calendar.MARCH, 27, 6, 0)
        assertEquals(expected, ScheduleTimes.nextBoundary(listOf(schedule), inside, utc))
    }

    @Test
    fun nextBoundaryReturnsNextWeeksStartWhenOnlyDayHasPassed() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 10 * 60,
            endMinute = 11 * 60,
        )
        val after = epochMillis(utc, 2027, Calendar.MARCH, 26, 12, 0)
        val expected = epochMillis(utc, 2027, Calendar.APRIL, 2, 10, 0)
        assertEquals(expected, ScheduleTimes.nextBoundary(listOf(schedule), after, utc))
    }

    @Test
    fun nextBoundaryIsNullForNoSchedules() {
        val now = epochMillis(utc, 2027, Calendar.MARCH, 26, 12, 0)
        assertNull(ScheduleTimes.nextBoundary(emptyList(), now, utc))
    }

    @Test
    fun nextBoundaryIsNullForEmptyDays() {
        val schedule = DynamicSignal.Schedule(
            days = emptySet(),
            startMinute = 0,
            endMinute = 10,
        )
        val now = epochMillis(utc, 2027, Calendar.MARCH, 26, 12, 0)
        assertNull(ScheduleTimes.nextBoundary(listOf(schedule), now, utc))
    }

    @Test
    fun nextBoundarySkipsBoundaryEqualToNow() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(5),
            startMinute = 22 * 60,
            endMinute = 6 * 60,
        )
        val exactlyStart = epochMillis(utc, 2027, Calendar.MARCH, 26, 22, 0)
        val expected = epochMillis(utc, 2027, Calendar.MARCH, 27, 6, 0)
        assertEquals(expected, ScheduleTimes.nextBoundary(listOf(schedule), exactlyStart, utc))
    }

    @Test
    fun berlinDstChangeComputesSundayEightAsSixUtc() {
        val schedule = DynamicSignal.Schedule(
            days = setOf(7),
            startMinute = 8 * 60,
            endMinute = 9 * 60,
        )
        val saturdayNoonUtc = epochMillis(utc, 2027, Calendar.MARCH, 27, 12, 0)
        val expected = epochMillis(utc, 2027, Calendar.MARCH, 28, 6, 0)
        assertEquals(expected, ScheduleTimes.nextBoundary(listOf(schedule), saturdayNoonUtc, berlin))
    }

    private fun epochMillis(
        timeZone: TimeZone,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long {
        val calendar = Calendar.getInstance(timeZone)
        calendar.clear()
        calendar.set(year, month, day, hour, minute, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }
}
