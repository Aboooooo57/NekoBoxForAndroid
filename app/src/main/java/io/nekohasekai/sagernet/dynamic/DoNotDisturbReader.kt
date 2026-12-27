package io.nekohasekai.sagernet.dynamic

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.content.getSystemService

object DoNotDisturbReader {

    fun isActive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return readInterruptionFilter(context) != null
    }

    fun readLearned(context: Context): DynamicSignal.LearnedMode? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val filter = readInterruptionFilter(context) ?: return null
        val policy = readConsolidatedPolicy(context) ?: return null
        return DynamicSignal.LearnedMode(
            interruptionFilter = filter,
            priorityCategories = policy.priorityCategories,
            priorityCallSenders = policy.priorityCallSenders,
            priorityMessageSenders = policy.priorityMessageSenders,
            suppressedVisualEffects = policy.suppressedVisualEffects,
            priorityConversationSenders = policy.priorityConversationSenders,
        )
    }

    private fun readInterruptionFilter(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val filter = context.getSystemService<NotificationManager>()?.currentInterruptionFilter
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

    private fun readConsolidatedPolicy(context: Context): NotificationManager.Policy? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            context.getSystemService<NotificationManager>()?.consolidatedNotificationPolicy
        } catch (_: SecurityException) {
            null
        }
    }
}
