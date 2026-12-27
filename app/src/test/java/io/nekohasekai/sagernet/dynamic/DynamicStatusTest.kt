package io.nekohasekai.sagernet.dynamic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DynamicStatusTest {

    private val status = DynamicStatus(
        activeModeId = "m",
        manualOverride = true,
        activeSignals = listOf("androidAuto", "schedule"),
        lastSwitchMillis = 1234L,
    )

    @Test
    fun roundTripPreservesStatus() {
        assertEquals(status, DynamicStatusJson.fromJson(DynamicStatusJson.toJson(status)))
    }

    @Test
    fun roundTripWithNullModeId() {
        val s = DynamicStatus(null, false, listOf("anyDoNotDisturb"), 0L)
        assertEquals(s, DynamicStatusJson.fromJson(DynamicStatusJson.toJson(s)))
    }

    @Test
    fun absentModeIdParsesAsNull() {
        val s = DynamicStatusJson.fromJson(
            """{"manualOverride":false,"activeSignals":[],"lastSwitchMillis":0}"""
        )
        assertEquals(null, s?.activeModeId)
    }

    @Test
    fun nullJsonReturnsNull() {
        assertNull(DynamicStatusJson.fromJson(null))
    }

    @Test
    fun blankJsonReturnsNull() {
        assertNull(DynamicStatusJson.fromJson(""))
    }

    @Test
    fun nonObjectReturnsNull() {
        assertNull(DynamicStatusJson.fromJson("[]"))
        assertNull(DynamicStatusJson.fromJson("5"))
    }

    @Test
    fun missingManualOverrideReturnsNull() {
        assertNull(
            DynamicStatusJson.fromJson(
                """{"activeSignals":[],"lastSwitchMillis":0}"""
            )
        )
    }

    @Test
    fun unknownSignalTagReturnsNull() {
        assertNull(
            DynamicStatusJson.fromJson(
                """{"manualOverride":false,"activeSignals":["nope"],"lastSwitchMillis":0}"""
            )
        )
    }

    @Test
    fun negativeLastSwitchReturnsNull() {
        assertNull(
            DynamicStatusJson.fromJson(
                """{"manualOverride":false,"activeSignals":[],"lastSwitchMillis":-1}"""
            )
        )
    }

    @Test
    fun nonStringActiveModeIdReturnsNull() {
        assertNull(
            DynamicStatusJson.fromJson(
                """{"activeModeId":5,"manualOverride":false,"activeSignals":[],"lastSwitchMillis":0}"""
            )
        )
    }
}
