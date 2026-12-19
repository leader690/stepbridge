package com.stepbridge.companion

import java.time.LocalDate

data class ActivityInsights(
    val currentStreak: Int,
    val longestStreak: Int,
    val activeDaysThisWeek: Int,
    val week: List<DailyActivity>
)

object ActivityInsightsCalculator {
    /** A day counts as active when Health Connect recorded any steps or distance. */
    fun calculate(rows: List<DailyActivity>, today: LocalDate = LocalDate.now()): ActivityInsights {
        val byDate = rows.associateBy { it.date }
        val activeDates = byDate.values
            .filter { it.steps > 0L || it.distanceMeters > 0.0 }
            .mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
            .toSet()

        var longest = 0
        var run = 0
        var previous: LocalDate? = null
        activeDates.sorted().forEach { date ->
            run = if (previous != null && previous!!.plusDays(1) == date) run + 1 else 1
            longest = maxOf(longest, run)
            previous = date
        }

        var current = 0
        var cursor = today
        // A streak remains current through today, or yesterday if today's data has not arrived yet.
        if (cursor !in activeDates) cursor = cursor.minusDays(1)
        while (cursor in activeDates) {
            current++
            cursor = cursor.minusDays(1)
        }

        val weekStart = today.minusDays(6)
        val week = (0..6).map { offset ->
            val date = weekStart.plusDays(offset.toLong())
            byDate[date.toString()] ?: DailyActivity(date.toString(), 0L, 0.0)
        }
        return ActivityInsights(current, longest, activeDates.count { !it.isBefore(weekStart) && !it.isAfter(today) }, week)
    }
}
