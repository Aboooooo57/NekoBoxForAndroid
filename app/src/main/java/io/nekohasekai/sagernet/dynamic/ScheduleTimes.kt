package io.nekohasekai.sagernet.dynamic

import java.util.Calendar
import java.util.TimeZone

object ScheduleTimes {

    fun isActive(schedule: DynamicSignal.Schedule, nowMillis: Long, timeZone: TimeZone): Boolean {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        val isoDay = if (dayOfWeek == Calendar.SUNDAY) 7 else dayOfWeek - 1
        val minuteOfDay = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        return schedule.isActive(isoDay, minuteOfDay)
    }

    fun nextBoundary(
        schedules: List<DynamicSignal.Schedule>,
        nowMillis: Long,
        timeZone: TimeZone,
    ): Long? {
        if (schedules.none { it.days.isNotEmpty() }) return null

        val candidates = mutableListOf<Long>()
        for (dayOffset in 0..7) {
            val day = dayCalendar(nowMillis, timeZone, dayOffset)
            val isoDay = isoDayOf(day)
            val previousIsoDay = isoDayOf(dayCalendar(nowMillis, timeZone, dayOffset - 1))

            for (schedule in schedules) {
                if (schedule.days.isEmpty()) continue
                if (isoDay in schedule.days) {
                    candidates.add(boundaryMillis(day, schedule.startMinute))
                }
                val endsToday = if (schedule.startMinute < schedule.endMinute) {
                    isoDay in schedule.days
                } else {
                    previousIsoDay in schedule.days
                }
                if (endsToday) {
                    candidates.add(boundaryMillis(day, schedule.endMinute))
                }
            }
        }

        return candidates.filter { it > nowMillis }.minOrNull()
    }

    private fun dayCalendar(nowMillis: Long, timeZone: TimeZone, dayOffset: Int): Calendar {
        val calendar = Calendar.getInstance(timeZone)
        calendar.timeInMillis = nowMillis
        calendar.add(Calendar.DAY_OF_YEAR, dayOffset)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar
    }

    private fun isoDayOf(calendar: Calendar): Int {
        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        return if (dayOfWeek == Calendar.SUNDAY) 7 else dayOfWeek - 1
    }

    private fun boundaryMillis(day: Calendar, minuteOfDay: Int): Long {
        val calendar = day.clone() as Calendar
        calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        calendar.set(Calendar.MINUTE, minuteOfDay % 60)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }
}
