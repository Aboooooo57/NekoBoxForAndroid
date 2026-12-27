package io.nekohasekai.sagernet.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.nekohasekai.sagernet.Key
import io.nekohasekai.sagernet.R
import io.nekohasekai.sagernet.SagerNet
import io.nekohasekai.sagernet.bg.BaseService
import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProfileManager
import io.nekohasekai.sagernet.database.SagerDatabase
import io.nekohasekai.sagernet.databinding.LayoutDynamicHeaderBinding
import io.nekohasekai.sagernet.databinding.LayoutDynamicModeItemBinding
import io.nekohasekai.sagernet.dynamic.DynamicEditing
import io.nekohasekai.sagernet.dynamic.DynamicMode
import io.nekohasekai.sagernet.dynamic.DynamicSettings
import io.nekohasekai.sagernet.dynamic.DynamicSettingsStore
import io.nekohasekai.sagernet.dynamic.DynamicSignal
import io.nekohasekai.sagernet.dynamic.DynamicStatus
import io.nekohasekai.sagernet.dynamic.DynamicStatusJson
import io.nekohasekai.sagernet.dynamic.Template
import io.nekohasekai.sagernet.ktx.FixedLinearLayoutManager
import io.nekohasekai.sagernet.ktx.onMainDispatcher
import io.nekohasekai.sagernet.ktx.runOnDefaultDispatcher
import io.nekohasekai.sagernet.widget.ListListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.UUID

class DynamicFragment : ToolbarFragment(R.layout.layout_dynamic),
    Toolbar.OnMenuItemClickListener {

    lateinit var dynamicList: RecyclerView
    lateinit var adapter: Adapter
    private var statusJob: Job? = null
    private var pendingEnable = false

    private val selectDefaultProfile = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val id = result.data?.getLongExtra(ProfileSelectActivity.EXTRA_PROFILE_ID, 0L) ?: 0L
            updateSettings { it.copy(defaultProfileId = id) }
        }
    }

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (pendingEnable) batteryThenEnable()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        ViewCompat.setOnApplyWindowInsetsListener(view, ListListener)
        toolbar.setTitle(R.string.dynamic_title)
        toolbar.inflateMenu(R.menu.add_dynamic_menu)
        toolbar.setOnMenuItemClickListener(this)

        dynamicList = view.findViewById(R.id.dynamic_list)
        dynamicList.layoutManager = FixedLinearLayoutManager(dynamicList)
        adapter = Adapter()
        dynamicList.adapter = adapter

        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun getSwipeDirs(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
            ) = 0

            override fun getDragDirs(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
            ) = if (viewHolder is Adapter.HeaderHolder) 0 else super.getDragDirs(recyclerView, viewHolder)

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                if (target is Adapter.HeaderHolder) return false
                adapter.move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                return true
            }

            // Swiping is off (see getSwipeDirs)
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
            ) {
                super.clearView(recyclerView, viewHolder)
                adapter.commitMove()
            }
        }).attachToRecyclerView(dynamicList)
    }

    override fun onResume() {
        super.onResume()
        reload()
        statusJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                val currentStatus = withContext(Dispatchers.Default) {
                    DynamicStatusJson.fromJson(
                        DataStore.configurationStore.getString(Key.DYNAMIC_STATUS)
                    )
                }
                val currentState = DataStore.serviceState
                if (adapter.status != currentStatus || adapter.serviceState != currentState) {
                    adapter.status = currentStatus
                    adapter.serviceState = currentState
                    adapter.notifyItemChanged(0)
                }
                delay(2000L)
            }
        }
    }

    override fun onPause() {
        statusJob?.cancel()
        statusJob = null
        super.onPause()
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_add -> showAddModeDialog()
        }
        return true
    }

    private fun showAddModeDialog() {
        val items = arrayOf(
            getString(R.string.dynamic_template_driving),
            getString(R.string.dynamic_template_sleep),
            getString(R.string.dynamic_template_work),
            getString(R.string.dynamic_template_custom),
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dynamic_add_mode)
            .setItems(items) { _, which ->
                val template = when (which) {
                    0 -> Template.DRIVING
                    1 -> Template.SLEEP
                    2 -> Template.WORK
                    else -> Template.CUSTOM
                }
                addMode(template)
            }
            .show()
    }

    private fun addMode(template: Template) {
        val name = getString(
            when (template) {
                Template.DRIVING -> R.string.dynamic_template_driving
                Template.SLEEP -> R.string.dynamic_template_sleep
                Template.WORK -> R.string.dynamic_template_work
                Template.CUSTOM -> R.string.dynamic_template_custom
            }
        )
        runOnDefaultDispatcher {
            val id = UUID.randomUUID().toString()
            DynamicSettingsStore.update {
                it.copy(modes = it.modes + DynamicEditing.newMode(template, id, name))
            }
            onMainDispatcher {
                if (!isAdded) return@onMainDispatcher
                startActivity(
                    Intent(requireContext(), DynamicModeActivity::class.java)
                        .putExtra(DynamicModeActivity.EXTRA_ID, id)
                )
            }
        }
    }

    private fun updateSettings(transform: (DynamicSettings) -> DynamicSettings) {
        runOnDefaultDispatcher {
            DynamicSettingsStore.update(transform)
            onMainDispatcher {
                if (isAdded) reload()
            }
        }
    }

    private fun reload() {
        runOnDefaultDispatcher {
            val settings = DynamicSettingsStore.load()
            val allIds = (settings.modes.map { it.profileId } + settings.defaultProfileId)
                .filter { it != 0L }
                .distinct()
            val profiles = ProfileManager.getProfiles(allIds)
            val names = profiles.associate { it.id to it.displayName() }
            val selectorGroupIds = SagerDatabase.groupDao.allGroups()
                .filter { it.isSelector }
                .map { it.id }
                .toSet()
            val targetIds = settings.modes.filter { it.enabled }.map { it.profileId } +
                settings.defaultProfileId
            // One entry per distinct existing config
            val groupIdsOfTargets = profiles.filter { it.id in targetIds }.map { it.groupId }
            val restartHint = DynamicEditing.needsRestartHint(groupIdsOfTargets, selectorGroupIds)
            val status = DynamicStatusJson.fromJson(
                DataStore.configurationStore.getString(Key.DYNAMIC_STATUS)
            )
            onMainDispatcher {
                if (!isAdded) return@onMainDispatcher
                adapter.settings = settings
                adapter.modes.clear()
                adapter.modes.addAll(settings.modes)
                adapter.names = names
                adapter.restartHint = restartHint
                adapter.status = status
                adapter.serviceState = DataStore.serviceState
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun onToggleDynamic(enabled: Boolean) {
        pendingEnable = enabled
        if (!enabled) {
            updateSettings { it.copy(enabled = false) }
            return
        }
        runOnDefaultDispatcher {
            val settings = DynamicSettingsStore.load()
            val usesBluetooth = settings.modes.any { mode ->
                mode.signals.any { it is DynamicSignal.BluetoothDevice }
            }
            onMainDispatcher {
                if (!isAdded || !pendingEnable) return@onMainDispatcher
                if (usesBluetooth && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    batteryThenEnable()
                }
            }
        }
    }

    private fun batteryThenEnable() {
        fun enable() {
            pendingEnable = false
            adapter.settings = adapter.settings.copy(enabled = true)
            updateSettings { it.copy(enabled = true) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = requireContext().getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(requireContext().packageName)) {
                MaterialAlertDialogBuilder(requireContext())
                    .setMessage(R.string.dynamic_battery_message)
                    .setPositiveButton(R.string.yes) { _, _ ->
                        runCatching {
                            startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    "package:${requireContext().packageName}".toUri()
                                )
                            )
                        }
                    }
                    .setNegativeButton(R.string.dynamic_not_now, null)
                    .setOnDismissListener { enable() }
                    .show()
                return
            }
        }
        enable()
    }

    inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        var settings = DynamicSettings()
        val modes = mutableListOf<DynamicMode>()
        var status: DynamicStatus? = null
        var serviceState = BaseService.State.Idle
        var names: Map<Long, String> = emptyMap()
        var restartHint = false

        override fun getItemViewType(position: Int) = if (position == 0) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 0) {
                HeaderHolder(LayoutDynamicHeaderBinding.inflate(layoutInflater, parent, false))
            } else {
                ModeHolder(LayoutDynamicModeItemBinding.inflate(layoutInflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is HeaderHolder) {
                holder.bind()
            } else if (holder is ModeHolder) {
                holder.bind(modes[position - 1])
            }
        }

        override fun getItemCount() = modes.size + 1

        fun move(from: Int, to: Int) {
            DynamicEditing.move(modes, from - 1, to - 1)
            notifyItemMoved(from, to)
        }

        fun commitMove() {
            val order = modes.map { it.id }
            // Also called after a long press without a move
            if (order == settings.modes.map { it.id }) return
            settings = settings.copy(modes = modes.toList())
            updateSettings { it.copy(modes = DynamicEditing.reorder(it.modes, order)) }
        }

        inner class HeaderHolder(val binding: LayoutDynamicHeaderBinding) :
            RecyclerView.ViewHolder(binding.root) {

            fun bind() {
                binding.enable.setOnCheckedChangeListener(null)
                binding.enable.isChecked = settings.enabled || pendingEnable
                binding.enable.setOnCheckedChangeListener { _, checked -> onToggleDynamic(checked) }

                binding.defaultConfig.text = configText(settings.defaultProfileId)
                binding.defaultRow.setOnClickListener {
                    selectDefaultProfile.launch(Intent(requireContext(), ProfileSelectActivity::class.java))
                }
                val hasTunnel = DataStore.serviceMode == Key.MODE_VPN
                binding.killSwitch.setOnCheckedChangeListener(null)
                binding.killSwitch.isEnabled = hasTunnel
                binding.killSwitch.isChecked = hasTunnel && DataStore.killSwitch
                binding.killSwitch.setOnCheckedChangeListener { _, checked ->
                    runOnDefaultDispatcher {
                        DataStore.killSwitch = checked
                        if (!checked && DataStore.serviceState == BaseService.State.Blocked) {
                            SagerNet.stopService()
                        }
                    }
                }
                binding.killSwitchSummary.setText(
                    if (hasTunnel) R.string.kill_switch_summary else R.string.kill_switch_proxy_only
                )
                binding.status.text = statusText()
                binding.hint.isVisible = settings.enabled && restartHint
            }
        }

        inner class ModeHolder(val binding: LayoutDynamicModeItemBinding) :
            RecyclerView.ViewHolder(binding.root) {

            fun bind(mode: DynamicMode) {
                binding.modeName.text = mode.name
                binding.modeConfig.text = configText(mode.profileId)
                binding.modeSignals.text = signalsSummary(mode.signals)

                binding.enable.setOnCheckedChangeListener(null)
                binding.enable.isChecked = mode.enabled
                binding.enable.setOnCheckedChangeListener { _, checked ->
                    updateSettings {
                        it.copy(
                            modes = it.modes.map { m ->
                                if (m.id == mode.id) m.copy(enabled = checked) else m
                            }
                        )
                    }
                }

                binding.edit.setOnClickListener {
                    startActivity(
                        Intent(requireContext(), DynamicModeActivity::class.java)
                            .putExtra(DynamicModeActivity.EXTRA_ID, mode.id)
                    )
                }

                binding.delete.setOnClickListener {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.confirm)
                        .setMessage(R.string.dynamic_delete_mode_message)
                        .setPositiveButton(R.string.yes) { _, _ ->
                            updateSettings { it.copy(modes = it.modes.filter { m -> m.id != mode.id }) }
                        }
                        .setNegativeButton(R.string.no, null)
                        .show()
                }
            }
        }

        private fun configText(profileId: Long): String {
            return if (profileId == 0L) {
                getString(R.string.dynamic_not_set)
            } else {
                names[profileId] ?: getString(R.string.dynamic_config_missing)
            }
        }

        private fun statusText(): String {
            if (!settings.enabled) return getString(R.string.dynamic_status_off)
            if (serviceState == BaseService.State.Blocked) return getString(R.string.kill_switch_blocked)
            if (serviceState != BaseService.State.Connected) {
                return getString(R.string.dynamic_status_not_connected)
            }
            val st = status
            val parts = mutableListOf<String>()
            val activeName = st?.activeModeId?.let { id ->
                settings.modes.firstOrNull { it.id == id }?.name
            } ?: getString(R.string.dynamic_status_default)
            parts.add(activeName)
            if (st?.manualOverride == true) {
                parts.add(getString(R.string.dynamic_status_chosen_by_you))
            }
            val signals = st?.activeSignals?.map { signalName(it) }?.distinct()
            if (!signals.isNullOrEmpty()) {
                parts.add(signals.joinToString(", "))
            }
            if (st != null && st.lastSwitchMillis > 0L) {
                val time = DateFormat.getTimeFormat(requireContext())
                    .format(Date(st.lastSwitchMillis))
                parts.add(getString(R.string.dynamic_status_last_switch, time))
            }
            return parts.joinToString("\n")
        }

        private fun signalName(tag: String): String = when (tag) {
            "androidAuto" -> getString(R.string.dynamic_signal_android_auto)
            "bluetoothDevice" -> getString(R.string.dynamic_signal_bluetooth)
            "anyDoNotDisturb" -> getString(R.string.dynamic_signal_dnd)
            "learnedMode" -> getString(R.string.dynamic_signal_learned)
            "schedule" -> getString(R.string.dynamic_signal_schedule)
            else -> tag
        }

        private fun signalsSummary(signals: List<DynamicSignal>): String {
            if (signals.isEmpty()) return getString(R.string.dynamic_no_signals)
            return signals.joinToString(", ") { signalSummary(it) }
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
}
