package ir.mrsiavash.elagent

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class LocalNotificationPreview(
    val key: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long
)

/**
 * Keeps a small volatile preview cache on this device only.
 * Notification text is never persisted, logged, or forwarded to an AI provider / Hub.
 */
object LocalNotificationCache {
    private const val MAX_ITEMS = 30
    private val lock = Any()
    private val items = ArrayDeque<LocalNotificationPreview>()

    fun add(item: LocalNotificationPreview) {
        synchronized(lock) {
            items.removeAll { it.key == item.key }
            items.addFirst(item)
            while (items.size > MAX_ITEMS) items.removeLast()
        }
    }

    fun recent(): List<LocalNotificationPreview> = synchronized(lock) { items.toList() }

    fun clear() {
        synchronized(lock) { items.clear() }
    }
}

class ELAgentNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(120).orEmpty()
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        )?.toString()?.take(420).orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val label = runCatching {
            val info = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(info).toString().take(80)
        }.getOrDefault(sbn.packageName)
        LocalNotificationCache.add(
            LocalNotificationPreview(
                key = sbn.key,
                appLabel = label,
                title = title.ifBlank { "اعلان" },
                text = text,
                postedAt = sbn.postTime
            )
        )
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
    }
}
