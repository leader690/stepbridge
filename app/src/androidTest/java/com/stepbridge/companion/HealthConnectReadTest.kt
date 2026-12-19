package com.stepbridge.companion

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Length
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class HealthConnectReadTest {
    @get:Rule
    val grant: GrantPermissionRule = GrantPermissionRule.grant(
        "android.permission.health.READ_STEPS",
        "android.permission.health.READ_DISTANCE",
        "android.permission.health.WRITE_STEPS",
        "android.permission.health.WRITE_DISTANCE"
    )

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun healthConnectIsAvailable() {
        assertEquals(HealthConnectClient.SDK_AVAILABLE, HealthConnectClient.getSdkStatus(ctx))
    }

    @Test
    fun readerRequestsOnlyStepsAndDistanceRead() {
        assertEquals(
            setOf("android.permission.health.READ_STEPS", "android.permission.health.READ_DISTANCE"),
            ActivityReader.permissions
        )
    }

    @Test
    fun readsSeededStepsAndDistancePerDay() = runBlocking {
        val client = HealthConnectClient.getOrCreate(ctx)
        val granted = client.permissionController.getGrantedPermissions()
        assertTrue("read perms not granted: $granted", granted.containsAll(ActivityReader.permissions))

        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone).minusDays(2)
        val noon = day.atTime(12, 0).atZone(zone)
        val start = noon.toInstant()
        val end = noon.plusMinutes(30).toInstant()
        val off = zone.rules.getOffset(start)
        client.insertRecords(
            listOf(
                StepsRecord(start, off, end, off, 1234L, Metadata.manualEntry()),
                DistanceRecord(start, off, end, off, Length.meters(987.6), Metadata.manualEntry())
            )
        )
        try {
            val rows = ActivityReader.readLastDays(client, 30, zone)
            assertEquals(30, rows.size)
            val row = rows.first { it.date == day.toString() }
            assertEquals(1234L, row.steps)
            assertEquals(987.6, row.distanceMeters, 0.5)
            assertEquals(0L, rows.last().steps)
        } finally {
            client.deleteRecords(StepsRecord::class, TimeRangeFilter.between(start.minusSeconds(60), end.plusSeconds(60)))
            client.deleteRecords(DistanceRecord::class, TimeRangeFilter.between(start.minusSeconds(60), end.plusSeconds(60)))
        }
    }
}
