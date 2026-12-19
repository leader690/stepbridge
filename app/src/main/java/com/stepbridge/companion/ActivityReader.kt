package com.stepbridge.companion

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DailyActivity(val date: String, val steps: Long, val distanceMeters: Double)

/** Reads ONLY steps and distance. These are the only two permissions the app requests. */
object ActivityReader {
    val permissions: Set<String> = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class)
    )

    /** Oldest-first list of daily totals for [days] days ending on [today]. */
    suspend fun readLastDays(
        client: HealthConnectClient,
        days: Int = 30,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone)
    ): List<DailyActivity> {
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE
        return (0 until days).map { offset ->
            val day = today.minusDays(offset.toLong())
            val aggregate = client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL, DistanceRecord.DISTANCE_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(
                        day.atStartOfDay(zone).toInstant(),
                        day.plusDays(1).atStartOfDay(zone).toInstant()
                    )
                )
            )
            DailyActivity(
                date = day.format(fmt),
                steps = aggregate[StepsRecord.COUNT_TOTAL] ?: 0L,
                distanceMeters = aggregate[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0
            )
        }.reversed()
    }
}
