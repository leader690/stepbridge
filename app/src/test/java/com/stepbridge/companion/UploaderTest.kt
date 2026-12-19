package com.stepbridge.companion

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UploaderTest {
    @Test
    fun jsonMatchesBackendContract() {
        val json = Uploader.toJson(
            listOf(DailyActivity("2026-12-19", 3200, 2.0), DailyActivity("2026-12-18", 8000, 5600.56))
        )
        val template = "[{'date':'2026-12-19','steps':3200,'walking_distance_m':2.0,'source':'Health Connect'}," +
            "{'date':'2026-12-18','steps':8000,'walking_distance_m':5600.6,'source':'Health Connect'}]"
        val expected = template.replace(Char(39), Char(34))
        assertEquals(expected, json)
    }

    @Test
    fun noScientificNotationForTinyDistances() {
        assertFalse(Uploader.toJson(listOf(DailyActivity("2026-12-19", 1, 0.0001))).contains("E"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun cleartextUrlRejected() {
        runBlocking { Uploader.upload("http://example.com", "x", emptyList()) }
    }
}
