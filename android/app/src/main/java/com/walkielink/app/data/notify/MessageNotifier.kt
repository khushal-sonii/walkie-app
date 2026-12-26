package com.walkielink.app.data.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.walkielink.app.MainActivity
import com.walkielink.app.R

/**
 * Posts Android system notifications for incoming text, voice clip, and photo messages
 * when Walkie Link is backgrounded or screen-locked, grouping unread lines per channel.
 */
class MessageNotifier(private val appContext: Context) {

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val lock = Any()
    private val pendingLinesByChannel = mutableMapOf<String, MutableList<String>>()
    private val unreadCountByChannel = mutableMapOf<String, Int>()
    @Volatile
    var notificationsEnabled: Boolean = true
    @Volatile
    var soundEnabled: Boolean = true
    @Volatile
    var vibrationEnabled: Boolean = true

    init {
        createMessageNotificationChannel()
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyIncomingMessage(
        channelId: String,
        channelName: String,
        senderDeviceId: String,
        previewText: String
    ) {
        if (!notificationsEnabled) {
            return
        }
        if (!hasNotificationPermission()) {
            Log.w(TAG, "POST_NOTIFICATIONS denied on API 33+; skipping message notification.")
            return
        }

        val cleanChannelId = channelId.ifBlank { "general" }
        val cleanChannelName = channelName.ifBlank {
            cleanChannelId.replaceFirstChar { it.uppercase() }
        }
        val cleanSender = senderDeviceId.ifBlank { "Peer" }
        val cleanPreview = previewText.trim().ifBlank { "New message" }

        val line = "$cleanSender: $cleanPreview"
        val recentLines: List<String>
        val totalCount: Int

        synchronized(lock) {
            val list = pendingLinesByChannel.getOrPut(cleanChannelId) { mutableListOf() }
            list.add(line)
            if (list.size > MAX_INBOX_LINES) {
                list.removeAt(0)
            }
            recentLines = list.toList()
            totalCount = (unreadCountByChannel[cleanChannelId] ?: 0) + 1
            unreadCountByChannel[cleanChannelId] = totalCount
        }

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CHANNEL_ID, cleanChannelId)
        }
        val notificationId = notificationIdForChannel(cleanChannelId)
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (totalCount > 1) {
            "#$cleanChannelName ($totalCount new messages)"
        } else {
            "#$cleanChannelName · $cleanSender"
        }
        val summaryText = if (totalCount > 1) cleanPreview else line

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(if (totalCount > 1) line else cleanPreview)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setSilent(!soundEnabled && !vibrationEnabled)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setNumber(totalCount)
            .setContentIntent(pendingIntent)

        if (recentLines.size > 1) {
            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("#$cleanChannelName ($totalCount new)")
                .setSummaryText(summaryText)
            recentLines.forEach { inboxStyle.addLine(it) }
            builder.setStyle(inboxStyle)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(cleanPreview))
        }

        try {
            notificationManager.notify(notificationId, builder.build())
        } catch (ex: SecurityException) {
            Log.w(TAG, "Message notification rejected by OS: ${ex.message}")
        }
    }

    fun clearChannelNotifications(channelId: String) {
        val cleanId = channelId.ifBlank { "general" }
        synchronized(lock) {
            pendingLinesByChannel.remove(cleanId)
            unreadCountByChannel.remove(cleanId)
        }
        try {
            notificationManager.cancel(notificationIdForChannel(cleanId))
        } catch (_: Exception) {
        }
    }

    fun clearAllMessageNotifications() {
        val ids: List<String>
        synchronized(lock) {
            ids = (pendingLinesByChannel.keys + unreadCountByChannel.keys).distinct()
            pendingLinesByChannel.clear()
            unreadCountByChannel.clear()
        }
        ids.forEach { chId ->
            try {
                notificationManager.cancel(notificationIdForChannel(chId))
            } catch (_: Exception) {
            }
        }
    }

    private fun notificationIdForChannel(channelId: String): Int {
        return NOTIFICATION_ID_BASE + ((channelId.hashCode() and 0x7FFF_FFFF) % 50_000)
    }

    private fun createMessageNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Walkie Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming text, voice clip, and photo message alerts while Walkie Link is in the background"
                enableVibration(true)
                vibrationPattern = VIBRATION_PATTERN
                setShowBadge(true)
                if (soundUri != null) {
                    setSound(soundUri, audioAttrs)
                }
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "WALKIE_NOTIFY"
        const val CHANNEL_ID = "walkie_messages"
        const val EXTRA_CHANNEL_ID = "extra_channel_id"
        private const val NOTIFICATION_ID_BASE = 20_000
        private const val MAX_INBOX_LINES = 5
        private val VIBRATION_PATTERN = longArrayOf(0L, 180L, 100L, 180L)
    }
}
