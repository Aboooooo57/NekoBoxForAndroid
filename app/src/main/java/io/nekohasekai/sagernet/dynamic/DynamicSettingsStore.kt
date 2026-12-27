package io.nekohasekai.sagernet.dynamic

import android.content.Intent
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.database.DataStore

object DynamicSettingsStore {
    fun load(): DynamicSettings =
        DynamicSettingsJson.fromJson(DataStore.configurationStore.getString(Key.DYNAMIC_SETTINGS))

    fun save(settings: DynamicSettings) {
        DataStore.configurationStore.putString(Key.DYNAMIC_SETTINGS, DynamicSettingsJson.toJson(settings))
        SagerNet.application.sendBroadcast(
            Intent(Action.DYNAMIC_SETTINGS_CHANGED).setPackage(SagerNet.application.packageName)
        )
    }

    @Synchronized
    fun update(transform: (DynamicSettings) -> DynamicSettings): DynamicSettings {
        val updated = transform(load())
        save(updated)
        return updated
    }
}
