package com.stepbridge.companion

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ActivityInsightsTest {
    @Test
    fun calculatesCurrentAndLongestStreak() {
        val today = LocalDate.parse("2026-12-19")
        val rows = listOf(
            DailyActivity("2026-12-14", 100L, 80.0),
            DailyActivity("2026-12-15", 0L, 0.0),
            DailyActivity("2026-12-16", 100L, 80.0),
            DailyActivity("2026-12-17", 100L, 80.0),
            DailyActivity("2026-12-18", 100L, 80.0),
            DailyActivity("2026-12-19", 100L, 80.0)
        )
        val result = ActivityInsightsCalculator.calculate(rows, today)
        assertEquals(4, result.currentStreak)
        assertEquals(4, result.longestStreak)
        assertEquals(5, result.activeDaysThisWeek)
    }

    @Test
    fun allowsTodayToBeMissingFromHealthConnect() {
        val today = LocalDate.parse("2026-12-19")
        val rows = listOf(
            DailyActivity("2026-12-17", 10L, 5.0),
            DailyActivity("2026-12-18", 20L, 10.0)
        )
        val result = ActivityInsightsCalculator.calculate(rows, today)
        assertEquals(2, result.currentStreak)
    }
}
