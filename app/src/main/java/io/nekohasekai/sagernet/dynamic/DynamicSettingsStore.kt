package io.nekohasekai.sagernet.dynamic

import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.database.DataStore

object DynamicSettingsStore {
    fun load(): DynamicSettings =
        DynamicSettingsJson.fromJson(DataStore.configurationStore.getString(Key.DYNAMIC_SETTINGS))

    fun save(settings: DynamicSettings) {
        DataStore.configurationStore.putString(Key.DYNAMIC_SETTINGS, DynamicSettingsJson.toJson(settings))
    }
}
