package io.nekohasekai.sagernet.dynamic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DynamicSettingsJsonTest {

    private val car = DynamicSignal.AndroidAuto
    private val dnd = DynamicSignal.AnyDoNotDisturb
    private val schedule = DynamicSignal.Schedule(setOf(5), 22 * 60, 6 * 60)
    private val modeB = DynamicMode("b", "DND", true, 20, listOf(dnd))
    private val allSettings = DynamicSettings(
        enabled = true,
        defaultProfileId = 1,
        enterDelaySeconds = 5,
        exitDelaySeconds = 120,
        modes = listOf(
            DynamicMode(
                "m",
                "نام \"q\"",
                false,
                9_000_000_000,
                listOf(
                    car,
                    dnd,
                    DynamicSignal.BluetoothDevice("AA", "n"),
                    DynamicSignal.LearnedMode(1, 2, 3, 4, 5, 6),
                    schedule,
                ),
            ),
            modeB,
        ),
    )
    private val allJson = DynamicSettingsJson.toJson(allSettings)

    private fun assertDamagedJsonReturnsDefault(damaged: String?) {
        assertEquals(DynamicSettings(), DynamicSettingsJson.fromJson(damaged))
    }

    @Test
    fun roundTripThroughJsonPreservesSettings() {
        assertEquals(allSettings, DynamicSettingsJson.fromJson(allJson))
    }

    @Test
    fun nullJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(null)
    }

    @Test
    fun emptyJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("")
    }

    @Test
    fun blankJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(" ")
    }

    @Test
    fun jsonNullLiteralReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("null")
    }

    @Test
    fun emptyArrayReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("[]")
    }

    @Test
    fun numberJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("5")
    }

    @Test
    fun quotedStringJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("\"x\"")
    }

    @Test
    fun loneOpeningBraceReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("{")
    }

    @Test
    fun emptyObjectReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("{}")
    }

    @Test
    fun unsupportedVersionTwoReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("{\"version\":2}")
    }

    @Test
    fun nonNumericVersionReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault("{\"version\":\"a\"}")
    }

    @Test
    fun futureVersionReturnsDefaultSettings() {
        val damaged = allJson.replace("\"version\":1", "\"version\":99")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun truncatedJsonReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(allJson.dropLast(4))
    }

    @Test
    fun nonBooleanEnabledReturnsDefaultSettings() {
        val damaged = allJson.replace("\"enabled\":true", "\"enabled\":\"yes\"")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun negativeDelayReturnsDefaultSettings() {
        val damaged = allJson.replace(":120", ":-1")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun nonNumericDelayReturnsDefaultSettings() {
        val damaged = allJson.replace(":120", ":\"q\"")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun overflowingDelayReturnsDefaultSettings() {
        val damaged = allJson.replace(":120", ":99999999999")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun fractionalDelayReturnsDefaultSettings() {
        val damaged = allJson.replace(":120", ":1.5")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun unknownSignalTypeReturnsDefaultSettings() {
        val damaged = allJson.replace("AndroidAuto", "Nope").replace("android_auto", "nope").replace("androidAuto", "nope")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun scheduleStartMinuteOutOfRangeReturnsDefaultSettings() {
        val damaged = allJson.replace("1320", "5000")
        assertNotEquals(allJson, damaged)
        assertDamagedJsonReturnsDefault(damaged)
    }

    @Test
    fun deeplyNestedArraysReturnDefaultSettings() {
        assertDamagedJsonReturnsDefault("[".repeat(20000))
    }

    @Test
    fun scheduleDayZeroReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(
            "{\"version\":1,\"enabled\":true,\"defaultProfileId\":1,\"enterDelaySeconds\":5,\"exitDelaySeconds\":120," +
                "\"modes\":[{\"id\":\"m\",\"name\":\"s\",\"enabled\":true,\"profileId\":10," +
                "\"signals\":[{\"type\":\"schedule\",\"days\":[0],\"startMinute\":1320,\"endMinute\":360}]}]}",
        )
    }

    @Test
    fun scheduleDayEightReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(
            "{\"version\":1,\"enabled\":true,\"defaultProfileId\":1,\"enterDelaySeconds\":5,\"exitDelaySeconds\":120," +
                "\"modes\":[{\"id\":\"m\",\"name\":\"s\",\"enabled\":true,\"profileId\":10," +
                "\"signals\":[{\"type\":\"schedule\",\"days\":[8],\"startMinute\":1320,\"endMinute\":360}]}]}",
        )
    }

    @Test
    fun scheduleStartMinute1440ReturnsDefaultSettings() {
        assertDamagedJsonReturnsDefault(
            "{\"version\":1,\"enabled\":true,\"defaultProfileId\":1,\"enterDelaySeconds\":5,\"exitDelaySeconds\":120," +
                "\"modes\":[{\"id\":\"m\",\"name\":\"s\",\"enabled\":true,\"profileId\":10," +
                "\"signals\":[{\"type\":\"schedule\",\"days\":[5],\"startMinute\":1440,\"endMinute\":360}]}]}",
        )
    }
}
