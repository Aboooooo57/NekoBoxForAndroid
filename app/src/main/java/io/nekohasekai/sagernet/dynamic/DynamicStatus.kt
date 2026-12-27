package io.nekohasekai.sagernet.dynamic

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser

data class DynamicStatus(
    val activeModeId: String?,
    val manualOverride: Boolean,
    val activeSignals: List<String>,
    val lastSwitchMillis: Long,
)

fun DynamicSignal.typeTag(): String = when (this) {
    DynamicSignal.AndroidAuto -> "androidAuto"
    DynamicSignal.AnyDoNotDisturb -> "anyDoNotDisturb"
    is DynamicSignal.BluetoothDevice -> "bluetoothDevice"
    is DynamicSignal.LearnedMode -> "learnedMode"
    is DynamicSignal.Schedule -> "schedule"
}

object DynamicStatusJson {

    private val allowedTags = setOf(
        "androidAuto",
        "bluetoothDevice",
        "anyDoNotDisturb",
        "learnedMode",
        "schedule",
    )

    fun toJson(status: DynamicStatus): String {
        val root = JsonObject()
        if (status.activeModeId == null) {
            root.add("activeModeId", JsonNull.INSTANCE)
        } else {
            root.addProperty("activeModeId", status.activeModeId)
        }
        root.addProperty("manualOverride", status.manualOverride)
        val signals = JsonArray()
        for (tag in status.activeSignals) {
            signals.add(tag)
        }
        root.add("activeSignals", signals)
        root.addProperty("lastSwitchMillis", status.lastSwitchMillis)
        return root.toString()
    }

    fun fromJson(json: String?): DynamicStatus? {
        if (json.isNullOrBlank()) return null
        return try {
            val element = JsonParser.parseString(json)
            if (!element.isJsonObject) return null
            parse(element.asJsonObject)
        } catch (e: Exception) {
            null
        }
    }

    private fun parse(root: JsonObject): DynamicStatus? {
        val manualOverride = root.optionalBoolean("manualOverride") ?: return null
        val lastSwitchMillis = root.optionalLong("lastSwitchMillis") ?: return null
        if (lastSwitchMillis < 0L) return null

        val activeModeId = when (val element = root.get("activeModeId")) {
            null, is JsonNull -> null
            else -> {
                if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
                    element.asString
                } else {
                    return null
                }
            }
        }

        val signalsElement = root.get("activeSignals") ?: return null
        if (!signalsElement.isJsonArray) return null
        val signals = mutableListOf<String>()
        for (element in signalsElement.asJsonArray) {
            if (!element.isJsonPrimitive || !element.asJsonPrimitive.isString) return null
            val tag = element.asString
            if (tag !in allowedTags) return null
            signals.add(tag)
        }

        return DynamicStatus(
            activeModeId = activeModeId,
            manualOverride = manualOverride,
            activeSignals = signals,
            lastSwitchMillis = lastSwitchMillis,
        )
    }

    private fun JsonObject.optionalBoolean(key: String): Boolean? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isBoolean) element.asBoolean
        else throw IllegalArgumentException()
    }

    private fun JsonObject.optionalLong(key: String): Long? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isNumber) element.asBigDecimal.longValueExact()
        else throw IllegalArgumentException()
    }
}
