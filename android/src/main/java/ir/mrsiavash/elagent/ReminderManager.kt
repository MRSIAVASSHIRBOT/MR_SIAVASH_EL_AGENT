package ir.mrsiavash.elagent

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ScheduledReminder(
    val id: String,
    val message: String,
    val triggerAtMillis: Long
)

/**
 * Local-only reminder storage and scheduling.
 * Default scheduling is inexact and uses allow-while-idle sparingly.
 */
class ReminderManager(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun schedule(draft: ReminderDraft): ScheduledReminder {
        require(draft.delayMillis in MIN_DELAY_MILLIS..MAX_DELAY_MILLIS)
        require(draft.message.length in 2..MAX_MESSAGE_LENGTH)

        val existing = listUpcoming()
        require(existing.size < MAX_REMINDERS) { "حداکثر ۱۰۰ یادآوری فعال قابل ثبت است." }
        val entry = ScheduledReminder(
            id = UUID.randomUUID().toString(),
            message = draft.message,
            triggerAtMillis = System.currentTimeMillis() + draft.delayMillis
        )
        check(saveAll(existing + entry)) { "ذخیرهٔ پایدار یادآوری روی دستگاه ناموفق بود." }
        runCatching { arm(entry) }.onFailure { error ->
            saveAll(existing)
            throw error
        }
        return entry
    }

    fun listUpcoming(): List<ScheduledReminder> {
        val source = preferences.getString(KEY_REMINDERS, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(source)
            val entries = mutableListOf<ScheduledReminder>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id")
                val message = item.optString("message")
                val triggerAt = item.optLong("trigger_at", 0L)
                if (id.isNotBlank() && message.isNotBlank() && triggerAt > 0L) {
                    entries += ScheduledReminder(id, message, triggerAt)
                }
            }
            entries.sortedBy { it.triggerAtMillis }
        }.getOrDefault(emptyList())
    }

    fun cancelAll(): Int {
        val entries = listUpcoming()
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (entries.isEmpty()) return 0
        check(saveAll(emptyList())) { "ذخیرهٔ لغو یادآوری‌ها ناموفق بود؛ آلارم‌ها دست‌نخورده باقی ماندند." }
        entries.forEach { entry ->
            pendingIntentFor(entry, PendingIntent.FLAG_NO_CREATE)?.let(alarmManager::cancel)
        }
        return entries.size
    }

    fun rescheduleAfterBoot() {
        val now = System.currentTimeMillis()
        listUpcoming().forEach { entry ->
            val safeEntry = if (entry.triggerAtMillis <= now) {
                entry.copy(triggerAtMillis = now + MIN_DELAY_MILLIS)
            } else entry
            if (safeEntry != entry) replace(safeEntry)
            arm(safeEntry)
        }
    }

    internal fun deliver(id: String): ScheduledReminder? {
        val entry = listUpcoming().firstOrNull { it.id == id } ?: return null
        // Preserve the reminder if notification access was revoked after creation.
        if (!canPostNotifications()) return null

        ensureNotificationChannel(appContext)
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_OPEN_REMINDERS
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            entry.id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("یادآوری سیا")
            .setContentText(entry.message)
            .setStyle(Notification.BigTextStyle().bigText(entry.message))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
        manager.notify(entry.id.hashCode(), notification)
        remove(entry.id)
        return entry
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun arm(entry: ScheduledReminder) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = pendingIntentFor(entry, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            entry.triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L),
            pendingIntent
        )
    }

    private fun pendingIntentFor(entry: ScheduledReminder, extraFlags: Int): PendingIntent? {
        val intent = Intent(appContext, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            data = Uri.parse("elagent://reminder/${entry.id}")
            putExtra(EXTRA_REMINDER_ID, entry.id)
        }
        return PendingIntent.getBroadcast(
            appContext,
            entry.id.hashCode(),
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun replace(entry: ScheduledReminder): Boolean =
        saveAll(listUpcoming().map { if (it.id == entry.id) entry else it })

    private fun remove(id: String): Boolean =
        saveAll(listUpcoming().filterNot { it.id == id })

    private fun saveAll(entries: List<ScheduledReminder>): Boolean {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("message", entry.message)
                    .put("trigger_at", entry.triggerAtMillis)
            )
        }
        return preferences.edit().putString(KEY_REMINDERS, array.toString()).commit()
    }

    companion object {
        const val ACTION_OPEN_REMINDERS = "ir.mrsiavash.elagent.action.OPEN_REMINDERS"
        internal const val ACTION_FIRE_REMINDER = "ir.mrsiavash.elagent.action.FIRE_REMINDER"
        internal const val EXTRA_REMINDER_ID = "reminder_id"
        const val CHANNEL_ID = "elagent_reminders"
        private const val PREFERENCES_NAME = "elagent_local_reminders"
        private const val KEY_REMINDERS = "pending_reminders"
        private const val MIN_DELAY_MILLIS = 60_000L
        private const val MAX_DELAY_MILLIS = 7L * 24L * 60L * 60L * 1000L
        private const val MAX_MESSAGE_LENGTH = 120
        private const val MAX_REMINDERS = 100

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "یادآوری‌های EL_AGENT",
                            NotificationManager.IMPORTANCE_HIGH
                        ).apply {
                            description = "یادآوری‌هایی که مالک با فرمان صریح ساخته است."
                        }
                    )
                }
            }
        }
    }
}

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra(ReminderManager.EXTRA_REMINDER_ID) ?: return
        ReminderManager(context).deliver(id)
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderManager(context).rescheduleAfterBoot()
        }
    }
}
