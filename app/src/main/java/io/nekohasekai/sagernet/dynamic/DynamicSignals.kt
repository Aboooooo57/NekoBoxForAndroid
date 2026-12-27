package io.nekohasekai.sagernet.dynamic

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.Observer
import io.nekohasekai.sagernet.ktx.broadcastReceiver
import java.util.TimeZone

class DynamicSignals(
    private val app: Context,
    private val onChanged: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var carActive = false
    private var carConnection: CarConnection? = null
    private var carObserver: Observer<Int>? = null

    @Volatile
    private var trackedAddresses: Set<String> = emptySet()
    @Volatile
    private var connectedAddresses: Set<String> = emptySet()
    private var bluetoothReceiver: BroadcastReceiver? = null
    @Volatile
    private var bluetoothClosed = false

    private var dndReceiver: BroadcastReceiver? = null
    private var scheduleReceiver: BroadcastReceiver? = null

    fun register(settings: DynamicSettings) {
        val enabledModes = settings.modes.filter { it.enabled }
        val usesCar = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.AndroidAuto } }
        val usesBluetooth = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.BluetoothDevice } }
        val usesDnd = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.AnyDoNotDisturb } }
        val usesLearned = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.LearnedMode } }
        val usesSchedule = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.Schedule } }

        if (usesCar) registerCar()
        if (usesBluetooth) registerBluetooth(settings)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && (usesDnd || usesLearned)) registerDnd()
        if (usesSchedule) registerSchedule()
    }

    fun unregister() {
        unregisterCar()
        unregisterBluetooth()
        unregisterDnd()
        unregisterSchedule()
    }

    fun collect(settings: DynamicSettings): Set<DynamicSignal> {
        val active = mutableSetOf<DynamicSignal>()
        val enabledModes = settings.modes.filter { it.enabled }
        val usesCar = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.AndroidAuto } }
        val usesBluetooth = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.BluetoothDevice } }
        val usesDnd = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.AnyDoNotDisturb } }
        val usesLearned = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.LearnedMode } }
        val usesSchedule = enabledModes.any { mode -> mode.signals.any { it is DynamicSignal.Schedule } }

        if (usesCar && carActive) active.add(DynamicSignal.AndroidAuto)

        if (usesBluetooth) {
            val connected = connectedAddresses
            if (connected.isNotEmpty()) {
                for (mode in enabledModes) {
                    for (signal in mode.signals) {
                        if (signal is DynamicSignal.BluetoothDevice &&
                            connected.any { it.equals(signal.address, ignoreCase = true) }
                        ) {
                            active.add(signal)
                        }
                    }
                }
            }
        }

        if (usesDnd || usesLearned) {
            val filter = readInterruptionFilter()
            if (filter != null) {
                if (usesDnd) active.add(DynamicSignal.AnyDoNotDisturb)
                if (usesLearned && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val policy = readConsolidatedPolicy()
                    if (policy != null) {
                        active.add(
                            DynamicSignal.LearnedMode(
                                interruptionFilter = filter,
                                priorityCategories = policy.priorityCategories,
                                priorityCallSenders = policy.priorityCallSenders,
                                priorityMessageSenders = policy.priorityMessageSenders,
                                suppressedVisualEffects = policy.suppressedVisualEffects,
                                priorityConversationSenders = policy.priorityConversationSenders,
                            )
                        )
                    }
                }
            }
        }

        if (usesSchedule) {
            val timeZone = TimeZone.getDefault()
            val now = System.currentTimeMillis()
            for (mode in enabledModes) {
                for (signal in mode.signals) {
                    if (signal is DynamicSignal.Schedule && ScheduleTimes.isActive(signal, now, timeZone)) {
                        active.add(signal)
                    }
                }
            }
        }

        return active
    }

    private fun registerCar() {
        carActive = false
        val connection = carConnection ?: CarConnection(app).also { carConnection = it }
        val observer = Observer<Int> { value ->
            carActive = value == CarConnection.CONNECTION_TYPE_PROJECTION
            onChanged()
        }
        carObserver = observer
        mainHandler.post {
            // Guard against unregister()/stop() running before this post.
            if (carObserver === observer) {
                connection.type.observeForever(observer)
            }
        }
    }

    private fun unregisterCar() {
        carActive = false
        val observer = carObserver
        carObserver = null
        val connection = carConnection
        if (observer != null && connection != null) {
            mainHandler.post {
                connection.type.removeObserver(observer)
            }
        }
    }

    private fun registerBluetooth(settings: DynamicSettings) {
        trackedAddresses = settings.modes.filter { it.enabled }
            .flatMap { it.signals }
            .filterIsInstance<DynamicSignal.BluetoothDevice>()
            .map { it.address.uppercase() }
            .toSet()
        connectedAddresses = emptySet()
        if (trackedAddresses.isEmpty()) return

        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        bluetoothClosed = false

        val receiver = broadcastReceiver { _, intent ->
            try {
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        val device =
                            intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        if (device != null && isTracked(device.address)) {
                            connectedAddresses = connectedAddresses + device.address.uppercase()
                            onChanged()
                        }
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        val device =
                            intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                        if (device != null && isTracked(device.address)) {
                            connectedAddresses = connectedAddresses - device.address.uppercase()
                            onChanged()
                        }
                    }
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) ==
                            BluetoothAdapter.STATE_OFF
                        ) {
                            connectedAddresses = emptySet()
                            onChanged()
                        }
                    }
                }
            } catch (_: SecurityException) {
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        // The Bluetooth stack does not run as the system UID; NOT_EXPORTED would miss its broadcasts.
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        bluetoothReceiver = receiver

        try {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        if (bluetoothClosed) return
                        var added = false
                        for (device in proxy.connectedDevices) {
                            if (isTracked(device.address)) {
                                connectedAddresses = connectedAddresses + device.address.uppercase()
                                added = true
                            }
                        }
                        if (added) onChanged()
                    } catch (_: SecurityException) {
                    } finally {
                        try {
                            adapter.closeProfileProxy(profile, proxy)
                        } catch (_: SecurityException) {
                        }
                    }
                }

                override fun onServiceDisconnected(profile: Int) {
                }
            }
            adapter.getProfileProxy(app, listener, BluetoothProfile.A2DP)
            adapter.getProfileProxy(app, listener, BluetoothProfile.HEADSET)
        } catch (_: SecurityException) {
        }
    }

    private fun unregisterBluetooth() {
        bluetoothClosed = true
        trackedAddresses = emptySet()
        connectedAddresses = emptySet()
        bluetoothReceiver?.let { app.unregisterReceiver(it) }
        bluetoothReceiver = null
    }

    private fun registerDnd() {
        val receiver = broadcastReceiver { _, _ -> onChanged() }
        val filter = IntentFilter().apply {
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                addAction(NotificationManager.ACTION_CONSOLIDATED_NOTIFICATION_POLICY_CHANGED)
            }
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        dndReceiver = receiver
    }

    private fun unregisterDnd() {
        dndReceiver?.let { app.unregisterReceiver(it) }
        dndReceiver = null
    }

    private fun registerSchedule() {
        val receiver = broadcastReceiver { _, _ -> onChanged() }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scheduleReceiver = receiver
    }

    private fun unregisterSchedule() {
        scheduleReceiver?.let { app.unregisterReceiver(it) }
        scheduleReceiver = null
    }

    private fun isTracked(address: String): Boolean =
        trackedAddresses.contains(address.uppercase())

    private fun readInterruptionFilter(): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val filter = app.getSystemService<NotificationManager>()?.currentInterruptionFilter
                ?: return null
            when (filter) {
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                NotificationManager.INTERRUPTION_FILTER_ALARMS,
                NotificationManager.INTERRUPTION_FILTER_NONE -> filter

                else -> null
            }
        } catch (_: SecurityException) {
            null
        }
    }

    private fun readConsolidatedPolicy(): NotificationManager.Policy? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            app.getSystemService<NotificationManager>()?.consolidatedNotificationPolicy
        } catch (_: SecurityException) {
            null
        }
    }
}
