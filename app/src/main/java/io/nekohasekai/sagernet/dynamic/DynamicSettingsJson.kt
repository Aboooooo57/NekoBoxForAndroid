package io.nekohasekai.sagernet.dynamic

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

object DynamicSettingsJson {

    private const val VERSION = 1

    fun toJson(settings: DynamicSettings): String {
        val root = JsonObject()
        root.addProperty("version", VERSION)
        root.addProperty("enabled", settings.enabled)
        root.addProperty("defaultProfileId", settings.defaultProfileId)
        root.addProperty("enterDelaySeconds", settings.enterDelaySeconds)
        root.addProperty("exitDelaySeconds", settings.exitDelaySeconds)
        val modes = JsonArray()
        for (mode in settings.modes) {
            val m = JsonObject()
            m.addProperty("id", mode.id)
            m.addProperty("name", mode.name)
            m.addProperty("enabled", mode.enabled)
            m.addProperty("profileId", mode.profileId)
            val signals = JsonArray()
            for (signal in mode.signals) {
                signals.add(signalToJson(signal))
            }
            m.add("signals", signals)
            modes.add(m)
        }
        root.add("modes", modes)
        return root.toString()
    }

    private fun signalToJson(signal: DynamicSignal): JsonObject = when (signal) {
        DynamicSignal.AndroidAuto -> JsonObject().apply { addProperty("type", "androidAuto") }
        DynamicSignal.AnyDoNotDisturb -> JsonObject().apply { addProperty("type", "anyDoNotDisturb") }
        is DynamicSignal.BluetoothDevice -> JsonObject().apply {
            addProperty("type", "bluetoothDevice")
            addProperty("address", signal.address)
            addProperty("name", signal.name)
        }
        is DynamicSignal.LearnedMode -> JsonObject().apply {
            addProperty("type", "learnedMode")
            addProperty("interruptionFilter", signal.interruptionFilter)
            addProperty("priorityCategories", signal.priorityCategories)
            addProperty("priorityCallSenders", signal.priorityCallSenders)
            addProperty("priorityMessageSenders", signal.priorityMessageSenders)
            addProperty("suppressedVisualEffects", signal.suppressedVisualEffects)
            addProperty("priorityConversationSenders", signal.priorityConversationSenders)
        }
        is DynamicSignal.Schedule -> JsonObject().apply {
            addProperty("type", "schedule")
            val days = JsonArray()
            for (day in signal.days.sorted()) days.add(day)
            add("days", days)
            addProperty("startMinute", signal.startMinute)
            addProperty("endMinute", signal.endMinute)
        }
    }

    fun fromJson(json: String?): DynamicSettings {
        if (json.isNullOrBlank()) return DynamicSettings()
        return try {
            val element = JsonParser.parseString(json)
            if (!element.isJsonObject) return DynamicSettings()
            parseSettings(element.asJsonObject)
        } catch (e: Exception) {
            DynamicSettings()
        }
    }

    private fun parseSettings(root: JsonObject): DynamicSettings {
        val version = root.optionalInt("version") ?: return DynamicSettings()
        if (version != VERSION) return DynamicSettings()

        val enterDelay = root.optionalInt("enterDelaySeconds") ?: 5
        val exitDelay = root.optionalInt("exitDelaySeconds") ?: 120
        if (enterDelay < 0 || exitDelay < 0) return DynamicSettings()

        val modes = mutableListOf<DynamicMode>()
        val modesElement = root.get("modes")
        if (modesElement != null) {
            if (!modesElement.isJsonArray) return DynamicSettings()
            for (element in modesElement.asJsonArray) {
                if (!element.isJsonObject) return DynamicSettings()
                modes.add(parseMode(element.asJsonObject))
            }
        }

        return DynamicSettings(
            enabled = root.optionalBoolean("enabled") ?: false,
            defaultProfileId = root.optionalLong("defaultProfileId") ?: 0,
            enterDelaySeconds = enterDelay,
            exitDelaySeconds = exitDelay,
            modes = modes,
        )
    }

    private fun parseMode(m: JsonObject): DynamicMode {
        val id = m.optionalString("id") ?: throw IllegalArgumentException()
        val name = m.optionalString("name") ?: throw IllegalArgumentException()
        val enabled = m.optionalBoolean("enabled") ?: throw IllegalArgumentException()
        val profileId = m.optionalLong("profileId") ?: throw IllegalArgumentException()
        val signalsElement = m.get("signals") ?: throw IllegalArgumentException()
        if (!signalsElement.isJsonArray) throw IllegalArgumentException()
        val signals = mutableListOf<DynamicSignal>()
        for (element in signalsElement.asJsonArray) {
            if (!element.isJsonObject) throw IllegalArgumentException()
            signals.add(parseSignal(element.asJsonObject))
        }
        return DynamicMode(id, name, enabled, profileId, signals)
    }

    private fun parseSignal(s: JsonObject): DynamicSignal = when (s.optionalString("type")) {
        "androidAuto" -> DynamicSignal.AndroidAuto
        "anyDoNotDisturb" -> DynamicSignal.AnyDoNotDisturb
        "bluetoothDevice" -> DynamicSignal.BluetoothDevice(
            address = s.optionalString("address") ?: throw IllegalArgumentException(),
            name = s.optionalString("name") ?: throw IllegalArgumentException(),
        )
        "learnedMode" -> DynamicSignal.LearnedMode(
            interruptionFilter = s.optionalInt("interruptionFilter") ?: throw IllegalArgumentException(),
            priorityCategories = s.optionalInt("priorityCategories") ?: throw IllegalArgumentException(),
            priorityCallSenders = s.optionalInt("priorityCallSenders") ?: throw IllegalArgumentException(),
            priorityMessageSenders = s.optionalInt("priorityMessageSenders") ?: throw IllegalArgumentException(),
            suppressedVisualEffects = s.optionalInt("suppressedVisualEffects") ?: throw IllegalArgumentException(),
            priorityConversationSenders = s.optionalInt("priorityConversationSenders") ?: throw IllegalArgumentException(),
        )
        "schedule" -> {
            val daysElement = s.get("days") ?: throw IllegalArgumentException()
            if (!daysElement.isJsonArray) throw IllegalArgumentException()
            val days = mutableSetOf<Int>()
            for (element in daysElement.asJsonArray) {
                if (!element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) throw IllegalArgumentException()
                val day = element.asBigDecimal.intValueExact()
                if (day !in 1..7) throw IllegalArgumentException()
                days.add(day)
            }
            val startMinute = s.optionalInt("startMinute") ?: throw IllegalArgumentException()
            val endMinute = s.optionalInt("endMinute") ?: throw IllegalArgumentException()
            if (startMinute !in 0..1439 || endMinute !in 0..1439) throw IllegalArgumentException()
            DynamicSignal.Schedule(
                days = days,
                startMinute = startMinute,
                endMinute = endMinute,
            )
        }
        else -> throw IllegalArgumentException()
    }

    private fun JsonObject.optionalString(key: String): String? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isString) element.asString
        else throw IllegalArgumentException()
    }

    private fun JsonObject.optionalBoolean(key: String): Boolean? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isBoolean) element.asBoolean
        else throw IllegalArgumentException()
    }

    private fun JsonObject.optionalInt(key: String): Int? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isNumber) element.asBigDecimal.intValueExact()
        else throw IllegalArgumentException()
    }

    private fun JsonObject.optionalLong(key: String): Long? {
        val element = get(key) ?: return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isNumber) element.asBigDecimal.longValueExact()
        else throw IllegalArgumentException()
    }
}
