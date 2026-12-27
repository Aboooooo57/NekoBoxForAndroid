package io.nekohasekai.sagernet.dynamic

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.nekohasekai.sagernet.Action
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.ktx.Logs
import io.nekohasekai.sagernet.ktx.broadcastReceiver
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TimeZone

object DynamicController {

    private const val RESTART_BLOCKED_NOTIFICATION_ID = 3
    private const val NOTIFICATION_CHANNEL = "dynamic-modes"

    private val app get() = SagerNet.application

    private val mutex = Mutex()

    @Volatile
    private var running = false
    @Volatile
    private var switching = false
    @Volatile
    private var scope: CoroutineScope? = null
    @Volatile
    private var settings: DynamicSettings? = null
    @Volatile
    private var state = DynamicResolver.State()
    @Volatile
    private var lastKnownSelection = 0L
    @Volatile
    private var settleUntil = 0L

    @Volatile
    private var signals: DynamicSignals? = null
    @Volatile
    private var wakeReceiver: BroadcastReceiver? = null

    @Volatile
    private var lastStatus: DynamicStatus? = null
    @Volatile
    private var lastSwitchMillis = 0L

    @Volatile
    private var wakeDelayJob: Job? = null
    @Volatile
    private var wakePendingIntent: PendingIntent? = null

    // A failure here must never take down the process that runs the VPN.
    private val errorHandler = CoroutineExceptionHandler { _, e -> logFailure(e) }

    /** Logs only the type, because messages may contain device addresses. */
    private fun logFailure(e: Throwable) = Logs.w("Dynamic: ${e.javaClass.simpleName}")

    @Synchronized
    fun start() {
        switching = false
        if (running) {
            scope?.launch {
                val loaded = DynamicSettingsStore.load()
                if (loaded != settings) {
                    reloadSettings()
                } else {
                    requestEvaluation()
                }
            }
            return
        }
        running = true
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + errorHandler)
        state = DynamicResolver.State()
        lastKnownSelection = DataStore.selectedProxy
        lastStatus = null
        lastSwitchMillis = 0L
        val loaded = DynamicSettingsStore.load()
        settings = loaded
        if (loaded.enabled) {
            registerSignals(loaded)
        }
    }

    @Synchronized
    fun stop() {
        if (!running && scope == null) return
        running = false
        switching = false
        unregisterSignals()
        scope?.cancel()
        scope = null
        settings = null
        state = DynamicResolver.State()
        lastKnownSelection = 0L
        lastStatus = null
        lastSwitchMillis = 0L
        DataStore.configurationStore.remove(Key.DYNAMIC_STATUS)
    }

    @Synchronized
    fun onSettingsChanged() {
        if (!running) return
        scope?.launch {
            reloadSettings()
        }
    }

    fun requestEvaluation() {
        if (!running) return
        val scope = scope ?: return
        scope.launch {
            mutex.withLock {
                evaluate()
            }
        }
    }

    @Synchronized
    fun onRestartBlocked(): Boolean {
        val settings = this.settings ?: return false
        if (!settings.enabled || !switching) return false
        stop()
        showRestartBlockedNotification()
        return true
    }

    @Synchronized
    private fun reloadSettings() {
        if (!running) return
        val loaded = DynamicSettingsStore.load()
        val wasEnabled = settings?.enabled == true
        settings = loaded
        unregisterSignals()
        if (!loaded.enabled) {
            state = DynamicResolver.State()
            lastStatus = null
            lastSwitchMillis = 0L
            DataStore.configurationStore.remove(Key.DYNAMIC_STATUS)
            return
        }
        if (!wasEnabled) {
            state = DynamicResolver.State()
            lastKnownSelection = DataStore.selectedProxy
        }
        registerSignals(loaded)
    }

    @Synchronized
    private fun registerSignals(settings: DynamicSettings) {
        unregisterSignals()

        val receiver = broadcastReceiver { _, _ -> requestEvaluation() }
        ContextCompat.registerReceiver(
            app,
            receiver,
            IntentFilter(Action.DYNAMIC_ALARM),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        wakeReceiver = receiver

        val signals = DynamicSignals(app, ::requestEvaluation)
        this.signals = signals
        try {
            signals.register(settings)
        } catch (e: RuntimeException) {
            logFailure(e)
        }

        settleUntil = SystemClock.elapsedRealtime() + 2000L
        scope?.launch {
            delay(2100)
            requestEvaluation()
        }
    }

    @Synchronized
    private fun unregisterSignals() {
        signals?.unregister()
        signals = null
        wakeReceiver?.let { app.unregisterReceiver(it) }
        wakeReceiver = null
        cancelWake()
    }

    /** While the kill switch blocks a failed config, a mode change may still replace it. */
    private fun canSwitch() = DataStore.serviceState.let {
        it == BaseService.State.Connected || it == BaseService.State.Blocked
    }

    private fun evaluate() {
        if (SystemClock.elapsedRealtime() < settleUntil) return
        val scope = this.scope ?: return
        val settings = this.settings ?: return
        if (!settings.enabled) return
        if (!canSwitch()) return
        val selected = DataStore.selectedProxy
        if (selected == 0L) return

        val stateSnapshot = state
        val manualChanged = selected != lastKnownSelection
        val resolvedState = if (manualChanged) {
            DynamicResolver.onManualSelection(stateSnapshot)
        } else {
            stateSnapshot
        }

        val activeSignals = signals?.collect(settings) ?: emptySet()

        val targetIds = settings.modes.filter { it.enabled }.map { it.profileId }.toMutableSet()
        targetIds.add(settings.defaultProfileId)
        val existingProfileIds = targetIds.filter { SagerDatabase.proxyDao.getById(it) != null }.toSet()

        val now = System.currentTimeMillis()
        val result = DynamicResolver.resolve(
            DynamicResolver.Input(
                settings = settings,
                activeSignals = activeSignals,
                existingProfileIds = existingProfileIds,
                selectedProfileId = selected,
                state = resolvedState,
                nowMillis = now,
            )
        )

        val waitUntil = (result.decision as? DynamicResolver.Decision.WaitUntil)?.timeMillis
        val scheduleBoundary = ScheduleTimes.nextBoundary(
            enabledSchedules(settings),
            now,
            TimeZone.getDefault(),
        )
        val wakeAt = listOfNotNull(waitUntil, scheduleBoundary).minOrNull()

        synchronized(this) {
            if (this.scope !== scope) return
            if (!running) return
            if (!canSwitch()) return
            // The settings or the user's choice may have changed while this was computed.
            if (this.settings !== settings) return
            if (DataStore.selectedProxy != selected) {
                requestEvaluation()
                return
            }

            state = result.state
            if (manualChanged) {
                lastKnownSelection = selected
            }

            when (val decision = result.decision) {
                is DynamicResolver.Decision.SwitchTo -> {
                    val id = decision.profileId
                    lastKnownSelection = id
                    lastSwitchMillis = System.currentTimeMillis()
                    DataStore.selectedProxy = id
                    switching = true
                    Logs.i("Dynamic: switching config")
                    SagerNet.reloadService()
                }

                else -> Unit
            }

            val status = DynamicStatus(
                activeModeId = result.state.appliedModeId,
                manualOverride = result.state.manualOverride,
                activeSignals = activeSignals.map { it.typeTag() }.distinct(),
                lastSwitchMillis = lastSwitchMillis,
            )
            if (status != lastStatus) {
                lastStatus = status
                DataStore.configurationStore.putString(
                    Key.DYNAMIC_STATUS,
                    DynamicStatusJson.toJson(status)
                )
            }

            armWake(wakeAt)
        }
    }

    private fun enabledSchedules(settings: DynamicSettings): List<DynamicSignal.Schedule> =
        settings.modes.filter { it.enabled }
            .flatMap { it.signals }
            .filterIsInstance<DynamicSignal.Schedule>()

    @SuppressLint("ScheduleExactAlarm", "MissingPermission")
    @Synchronized
    private fun armWake(wakeAtMillis: Long?) {
        cancelWake()
        if (wakeAtMillis == null) return
        if (wakeAtMillis <= System.currentTimeMillis()) {
            requestEvaluation()
            return
        }

        val scope = scope ?: return
        wakeDelayJob = scope.launch {
            delay(wakeAtMillis - System.currentTimeMillis())
            requestEvaluation()
        }

        val alarmManager = app.getSystemService<AlarmManager>() ?: return
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val pendingIntent = PendingIntent.getBroadcast(
            app,
            0,
            Intent(Action.DYNAMIC_ALARM).setPackage(app.packageName),
            flags
        )
        wakePendingIntent = pendingIntent
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // Android 12+ allows exact alarms without a permission only for apps that are exempt
            // from battery optimization. An inexact one can be minutes late on a locked phone.
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            try {
                if (exact) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wakeAtMillis, pendingIntent)
                    return
                }
            } catch (e: SecurityException) {
                logFailure(e)
            }
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, wakeAtMillis, pendingIntent)
        } else {
            alarmManager.set(AlarmManager.RTC_WAKEUP, wakeAtMillis, pendingIntent)
        }
    }

    @Synchronized
    private fun cancelWake() {
        wakeDelayJob?.cancel()
        wakeDelayJob = null
        wakePendingIntent?.let { app.getSystemService<AlarmManager>()?.cancel(it) }
        wakePendingIntent = null
    }

    private fun showRestartBlockedNotification() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                app.getSystemService<NotificationManager>()?.createNotificationChannel(
                    NotificationChannel(
                        NOTIFICATION_CHANNEL,
                        app.getText(R.string.dynamic_modes),
                        NotificationManager.IMPORTANCE_HIGH
                    )
                )
            }
            NotificationManagerCompat.from(app).notify(
                RESTART_BLOCKED_NOTIFICATION_ID,
                NotificationCompat.Builder(app, NOTIFICATION_CHANNEL)
                    .setSmallIcon(R.drawable.ic_service_active)
                    .setContentTitle(app.getText(R.string.dynamic_vpn_off))
                    .setContentText(app.getText(R.string.dynamic_restart_blocked))
                    .setContentIntent(SagerNet.configureIntent(app))
                    .setAutoCancel(true)
                    .build()
            )
        } catch (_: SecurityException) {
        }
    }
}
