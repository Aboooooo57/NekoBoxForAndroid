package io.nekohasekai.sagernet.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.databinding.LayoutDynamicModeBinding
import io.nekohasekai.sagernet.databinding.LayoutDynamicSignalItemBinding
import io.nekohasekai.sagernet.dynamic.DoNotDisturbReader
import io.nekohasekai.sagernet.dynamic.DynamicEditing
import io.nekohasekai.sagernet.dynamic.DynamicMode
import io.nekohasekai.sagernet.dynamic.DynamicSettings
import io.nekohasekai.sagernet.dynamic.DynamicSettingsJson
import io.nekohasekai.sagernet.dynamic.DynamicSettingsStore
import io.nekohasekai.sagernet.dynamic.DynamicSignal
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.widget.ListListener

class DynamicModeActivity : ThemedActivity() {

    companion object {
        const val EXTRA_ID = "id"
        private const val STATE_MODE_ID = "dynamicModeId"
        private const val STATE_DRAFT = "dynamicDraft"
        private const val STATE_LEARNING = "dynamicLearning"
    }

    private lateinit var binding: LayoutDynamicModeBinding
    private lateinit var modeId: String
    private var original: DynamicMode? = null
    private var draft: DynamicMode? = null
    private var configName: String? = null
    private var learnedDialog: AlertDialog? = null

    private val selectProfile = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val id = result.data?.getLongExtra(ProfileSelectActivity.EXTRA_PROFILE_ID, 0L) ?: 0L
            draft = draft?.copy(profileId = id)
            loadConfigName()
        }
    }

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showBluetoothDeviceList() else showBluetoothPermissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = LayoutDynamicModeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(findViewById<Toolbar>(R.id.toolbar))
        supportActionBar?.apply {
            setTitle(R.string.dynamic_title)
            setDisplayHomeAsUpEnabled(true)
            setHomeAsUpIndicator(R.drawable.ic_navigation_close)
        }

        modeId = intent.getStringExtra(EXTRA_ID).orEmpty()

        binding.nameInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                draft = draft?.copy(name = s?.toString().orEmpty())
            }
        })

        binding.configRow.setOnClickListener {
            selectProfile.launch(Intent(this, ProfileSelectActivity::class.java))
        }
        binding.addSignal.setOnClickListener { showAddSignalDialog() }

        val savedDraftJson = savedInstanceState?.getString(STATE_DRAFT)
        if (savedDraftJson != null) {
            modeId = savedInstanceState.getString(STATE_MODE_ID, modeId)
            draft = DynamicSettingsJson.fromJson(savedDraftJson).modes.firstOrNull { it.id == modeId }
            if (draft != null) {
                render()
                loadConfigName()
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root, ListListener)
        if (savedInstanceState?.getBoolean(STATE_LEARNING) == true) showLearnedDialog()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleExit()
            }
        })

        runOnDefaultDispatcher {
            val stored = DynamicSettingsStore.load().modes.firstOrNull { it.id == modeId }
            onMainDispatcher {
                if (isFinishing || isDestroyed) return@onMainDispatcher
                if (stored == null) {
                    finish()
                    return@onMainDispatcher
                }
                original = stored
                if (draft == null) {
                    draft = stored
                    render()
                    loadConfigName()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_MODE_ID, modeId)
        outState.putBoolean(STATE_LEARNING, learnedDialog?.isShowing == true)
        draft?.let { mode ->
            outState.putString(
                STATE_DRAFT,
                DynamicSettingsJson.toJson(DynamicSettings(modes = listOf(mode)))
            )
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.dynamic_mode_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_apply -> {
                save()
                true
            }

            R.id.action_delete -> {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.confirm)
                    .setMessage(R.string.dynamic_delete_mode_message)
                    .setPositiveButton(R.string.yes) { _, _ -> delete() }
                    .setNegativeButton(R.string.no, null)
                    .show()
                true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun snackbarInternal(text: CharSequence): Snackbar =
        Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG)

    private fun hasChanges(): Boolean = draft != original

    private fun handleExit() {
        if (hasChanges()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.unsaved_changes_prompt)
                .setPositiveButton(R.string.yes) { _, _ -> save() }
                .setNegativeButton(R.string.no) { _, _ -> finish() }
                .setNeutralButton(android.R.string.cancel, null)
                .show()
        } else {
            finish()
        }
    }

    private fun save() {
        val d = draft ?: return
        val name = d.name.trim()
        if (name.isEmpty()) {
            snackbarInternal(getString(R.string.dynamic_empty_name)).show()
            return
        }
        val mode = d.copy(name = name)
        runOnDefaultDispatcher {
            DynamicSettingsStore.update { settings ->
                if (settings.modes.none { it.id == modeId }) settings
                else settings.copy(modes = settings.modes.map { if (it.id == modeId) mode else it })
            }
            onMainDispatcher { finish() }
        }
    }

    private fun delete() {
        runOnDefaultDispatcher {
            DynamicSettingsStore.update { it.copy(modes = it.modes.filter { m -> m.id != modeId }) }
            onMainDispatcher { finish() }
        }
    }

    private fun render() {
        val d = draft ?: return
        binding.nameInput.setText(d.name)
        binding.configValue.text = configText()
        renderSignals()
    }

    private fun renderSignals() {
        val d = draft ?: return
        binding.signalsContainer.removeAllViews()
        d.signals.forEach { signal ->
            val row = LayoutDynamicSignalItemBinding.inflate(
                layoutInflater, binding.signalsContainer, false
            )
            row.signalText.text = signalSummary(signal)
            row.signalRemove.setOnClickListener {
                draft = draft?.copy(signals = d.signals - signal)
                renderSignals()
            }
            if (signal is DynamicSignal.Schedule) {
                row.root.setOnClickListener { addSchedule(signal) }
            }
            binding.signalsContainer.addView(row.root)
        }
    }

    override fun onDestroy() {
        learnedDialog?.dismiss()
        super.onDestroy()
    }

    private fun loadConfigName() {
        val id = draft?.profileId ?: return
        runOnDefaultDispatcher {
            val name = if (id == 0L) null else ProfileManager.getProfile(id)?.displayName()
            onMainDispatcher {
                if (draft?.profileId != id) return@onMainDispatcher
                configName = name
                binding.configValue.text = configText()
            }
        }
    }

    private fun configText(): String {
        val d = draft ?: return getString(R.string.dynamic_not_set)
        if (d.profileId == 0L) return getString(R.string.dynamic_not_set)
        return configName ?: getString(R.string.dynamic_config_missing)
    }

    private fun showAddSignalDialog() {
        val items = arrayOf(
            getString(R.string.dynamic_signal_android_auto),
            getString(R.string.dynamic_signal_bluetooth),
            getString(R.string.dynamic_signal_dnd),
            getString(R.string.dynamic_signal_learned),
            getString(R.string.dynamic_signal_schedule),
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dynamic_add_signal)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> addSignal(DynamicSignal.AndroidAuto)
                    1 -> addBluetoothSignal()
                    2 -> addSignal(DynamicSignal.AnyDoNotDisturb)
                    3 -> addLearnedSignal()
                    else -> addSchedule(null)
                }
            }
            .show()
    }

    private fun addSignal(signal: DynamicSignal) {
        val d = draft ?: return
        if (d.signals.any { it == signal }) {
            Toast.makeText(this, R.string.dynamic_signal_exists, Toast.LENGTH_SHORT).show()
            return
        }
        draft = d.copy(signals = d.signals + signal)
        renderSignals()
    }

    private fun addBluetoothSignal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        showBluetoothDeviceList()
    }

    private fun showBluetoothPermissionDenied() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.dynamic_bluetooth_permission_denied)
            .setPositiveButton(R.string.open_app_settings) { _, _ -> openAppSettings() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        )
    }

    private fun showBluetoothDeviceList() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.dynamic_bluetooth_off)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val devices = try {
            adapter.bondedDevices.orEmpty()
                .map { DynamicSignal.BluetoothDevice(address = it.address, name = it.name ?: it.address) }
                .sortedBy { it.name }
        } catch (_: SecurityException) {
            showBluetoothPermissionDenied()
            return
        }
        if (devices.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.dynamic_no_paired_devices)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val names = devices.map { it.name }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dynamic_signal_bluetooth)
            .setItems(names) { _, which ->
                addSignal(devices[which])
            }
            .show()
    }

    private fun addLearnedSignal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.dynamic_learned_unsupported)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        showLearnedDialog()
    }

    private fun showLearnedDialog() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.dynamic_learned_message)
            .setPositiveButton(R.string.dynamic_learn, null)
            .setNeutralButton(R.string.open_app_settings, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        learnedDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                onLearn(dialog)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                openZenSettings()
            }
        }
        dialog.show()
    }

    private fun onLearn(dialog: AlertDialog) {
        val learned = DoNotDisturbReader.readLearned(this)
        if (learned == null) {
            Toast.makeText(this, R.string.dynamic_no_active_mode, Toast.LENGTH_SHORT).show()
            return
        }
        runOnDefaultDispatcher {
            val settings = DynamicSettingsStore.load()
            val conflict = DynamicEditing.learnedConflict(settings, learned, modeId)
            onMainDispatcher {
                if (isFinishing || isDestroyed) return@onMainDispatcher
                if (conflict != null) {
                    MaterialAlertDialogBuilder(this@DynamicModeActivity)
                        .setTitle(R.string.confirm)
                        .setMessage(getString(R.string.dynamic_learned_conflict, conflict.name))
                        .setPositiveButton(R.string.yes) { _, _ ->
                            dialog.dismiss()
                            addSignal(learned)
                        }
                        .setNegativeButton(R.string.no, null)
                        .show()
                } else {
                    dialog.dismiss()
                    addSignal(learned)
                }
            }
        }
    }

    private fun openZenSettings() {
        try {
            startActivity(Intent("android.settings.ZEN_MODE_SETTINGS"))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun addSchedule(existing: DynamicSignal.Schedule?) {
        val selectedDays = (existing?.days ?: emptySet()).toMutableSet()
        val dayValues = intArrayOf(1, 2, 3, 4, 5, 6, 7)
        val dayNames = arrayOf(
            getString(R.string.dynamic_day_mon),
            getString(R.string.dynamic_day_tue),
            getString(R.string.dynamic_day_wed),
            getString(R.string.dynamic_day_thu),
            getString(R.string.dynamic_day_fri),
            getString(R.string.dynamic_day_sat),
            getString(R.string.dynamic_day_sun),
        )
        val checked = BooleanArray(7) { dayValues[it] in selectedDays }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dynamic_schedule_days)
            .setMultiChoiceItems(dayNames, checked) { _, which, isChecked ->
                if (isChecked) selectedDays.add(dayValues[which])
                else selectedDays.remove(dayValues[which])
            }
            .setPositiveButton(R.string.yes, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selectedDays.isEmpty()) {
                    Toast.makeText(
                        this@DynamicModeActivity,
                        R.string.dynamic_schedule_days_required,
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    dialog.dismiss()
                    pickStartTime(selectedDays.toSet(), existing)
                }
            }
        }
        dialog.show()
    }

    private fun pickStartTime(days: Set<Int>, existing: DynamicSignal.Schedule?) {
        val initial = existing?.startMinute ?: (9 * 60)
        showTimePicker(R.string.dynamic_start_time, initial) { minute ->
            pickEndTime(days, minute, existing)
        }
    }

    private fun pickEndTime(days: Set<Int>, startMinute: Int, existing: DynamicSignal.Schedule?) {
        val initial = existing?.endMinute ?: (17 * 60)
        showTimePicker(R.string.dynamic_end_time, initial) { minute ->
            val schedule = DynamicSignal.Schedule(days, startMinute, minute)
            if (existing != null) {
                val d = draft ?: return@showTimePicker
                val index = d.signals.indexOfFirst { it === existing }
                if (index == -1) return@showTimePicker
                draft = d.copy(signals = d.signals.toMutableList().also { it[index] = schedule }.distinct())
                renderSignals()
            } else {
                addSignal(schedule)
            }
        }
    }

    private fun showTimePicker(titleRes: Int, initialMinute: Int, onPicked: (Int) -> Unit) {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(
                if (DateFormat.is24HourFormat(this)) TimeFormat.CLOCK_24H
                else TimeFormat.CLOCK_12H
            )
            .setHour(initialMinute / 60)
            .setMinute(initialMinute % 60)
            .setTitleText(titleRes)
            .build()
        picker.addOnPositiveButtonClickListener {
            onPicked(picker.hour * 60 + picker.minute)
        }
        picker.show(supportFragmentManager, "dynamic-time")
    }

    private fun signalSummary(signal: DynamicSignal): String = when (signal) {
        DynamicSignal.AndroidAuto -> getString(R.string.dynamic_signal_android_auto)
        DynamicSignal.AnyDoNotDisturb -> getString(R.string.dynamic_signal_dnd)
        is DynamicSignal.BluetoothDevice ->
            signal.name.ifBlank { getString(R.string.dynamic_signal_bluetooth) }
        is DynamicSignal.LearnedMode -> getString(R.string.dynamic_signal_learned)
        is DynamicSignal.Schedule -> getString(
            R.string.dynamic_schedule_summary,
            scheduleDays(signal.days),
            DynamicEditing.formatMinute(signal.startMinute),
            DynamicEditing.formatMinute(signal.endMinute),
        )
    }

    private fun scheduleDays(days: Set<Int>): String {
        val sorted = days.sorted()
        return when (sorted) {
            listOf(1, 2, 3, 4, 5, 6, 7) -> getString(R.string.dynamic_days_all)
            listOf(1, 2, 3, 4, 5) -> getString(R.string.dynamic_days_weekdays)
            listOf(6, 7) -> getString(R.string.dynamic_days_weekend)
            else -> {
                val names = listOf(
                    "",
                    getString(R.string.dynamic_day_mon),
                    getString(R.string.dynamic_day_tue),
                    getString(R.string.dynamic_day_wed),
                    getString(R.string.dynamic_day_thu),
                    getString(R.string.dynamic_day_fri),
                    getString(R.string.dynamic_day_sat),
                    getString(R.string.dynamic_day_sun),
                )
                sorted.joinToString(", ") { names[it] }
            }
        }
    }
}
