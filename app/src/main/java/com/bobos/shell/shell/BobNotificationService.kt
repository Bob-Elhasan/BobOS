package com.bobos.shell.shell

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.mutableStateOf

/** One notification, flattened for Bob OS's Notification Center. */
data class BobNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val time: Long,
    val clearable: Boolean,
    val contentIntent: PendingIntent?,
    val actions: List<Notification.Action>,
)

/**
 * Reads notifications for Bob OS's Notification Center, badges and media
 * controls. Bob OS shows them; it never stores or sends them anywhere.
 */
class BobNotificationService : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        refresh()
    }

    override fun onListenerDisconnected() {
        instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = refresh()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = refresh()

    private fun refresh() {
        val pm = packageManager
        val list = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .filter { it.packageName != packageName }
            .mapNotNull { sbn ->
                val n = sbn.notification
                val extras = n.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) return@mapNotNull null
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                BobNotification(
                    key = sbn.key,
                    packageName = sbn.packageName,
                    appLabel = label,
                    title = title,
                    text = text,
                    time = n.`when`.takeIf { it > 0 } ?: sbn.postTime,
                    clearable = sbn.isClearable,
                    contentIntent = n.contentIntent,
                    actions = n.actions?.toList().orEmpty(),
                )
            }
            .sortedByDescending { it.time }
        items.value = list
    }

    companion object {
        @Volatile
        var instance: BobNotificationService? = null
            private set

        /** Live list for the Notification Center. */
        val items = mutableStateOf<List<BobNotification>>(emptyList())

        fun component(context: Context) = ComponentName(context, BobNotificationService::class.java)

        fun dismiss(n: BobNotification) {
            runCatching { instance?.cancelNotification(n.key) }
        }

        fun dismissAll() {
            runCatching { instance?.cancelAllNotifications() }
        }

        fun open(context: Context, n: BobNotification) {
            runCatching { n.contentIntent?.send() }
            if (n.contentIntent == null) {
                context.packageManager.getLaunchIntentForPackage(n.packageName)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }

        /** Runs a notification action; actions with a text reply get [reply]. */
        fun runAction(context: Context, action: Notification.Action, reply: String? = null) {
            val inputs = action.remoteInputs
            if (inputs != null && inputs.isNotEmpty() && reply != null) {
                val intent = Intent()
                val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, reply) } }
                RemoteInput.addResultsToIntent(inputs, intent, results)
                runCatching { action.actionIntent.send(context, 0, intent) }
            } else {
                runCatching { action.actionIntent.send() }
            }
        }

        /** Do Not Disturb, through the listener (no extra permission needed). */
        fun isDndOn(): Boolean = instance?.currentInterruptionFilter?.let { it > INTERRUPTION_FILTER_ALL } ?: false

        fun setDnd(on: Boolean) {
            runCatching { instance?.requestInterruptionFilter(if (on) INTERRUPTION_FILTER_PRIORITY else INTERRUPTION_FILTER_ALL) }
        }

        /** The media session that is playing, if any. */
        fun media(context: Context): MediaController? = runCatching {
            context.getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(component(context))
                .firstOrNull()
        }.getOrNull()
    }
}
