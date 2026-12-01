package app.gvoicewv.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.gvoicewv.MainActivity
import app.gvoicewv.R

/**
 * Registers notification channels and builds/displays Android notifications for
 * Google Voice messages, voicemails, calls, and the optional keep-alive service.
 */
object NotificationHelper {
    const val ACTION_OPEN_NOTIFICATION = "app.gvoicewv.action.OPEN_NOTIFICATION"
    const val EXTRA_NOTIF_KEY = "notif_key"
    const val EXTRA_NOTIF_TAG = "notif_tag"
    const val EXTRA_NOTIF_CATEGORY = "notif_category"

    const val KEEP_ALIVE_NOTIFICATION_ID = 1001
    const val WEB_NOTIFICATION_ID = 2001

    const val CHANNEL_MESSAGES = "gv_messages"
    const val CHANNEL_VOICEMAIL = "gv_voicemail"
    const val CHANNEL_CALLS = "gv_calls"
    const val CHANNEL_KEEP_ALIVE = "gv_keep_alive"

    private const val BRAND_COLOR = 0xFF7C3AED.toInt()

    fun ensureChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        val channels = listOf(
            NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.notif_channel_messages),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_messages_desc)
            },
            NotificationChannel(
                CHANNEL_VOICEMAIL,
                context.getString(R.string.notif_channel_voicemail),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notif_channel_voicemail_desc)
            },
            NotificationChannel(
                CHANNEL_CALLS,
                context.getString(R.string.notif_channel_calls),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_calls_desc)
            },
            NotificationChannel(
                CHANNEL_KEEP_ALIVE,
                context.getString(R.string.notif_channel_keep_alive),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notif_channel_keep_alive_desc)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannels(channels)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun jsPermissionState(context: Context): String {
        val systemEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return if (systemEnabled) "default" else "denied"
        }
        return if (systemEnabled) "granted" else "denied"
    }

    fun showWebNotification(context: Context, action: BridgeIncomingAction.ShowNotification) {
        ensureChannels(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val channelId = when (action.category) {
            NotificationCategory.MESSAGES -> CHANNEL_MESSAGES
            NotificationCategory.VOICEMAIL -> CHANNEL_VOICEMAIL
            NotificationCategory.CALLS -> CHANNEL_CALLS
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            this.action = ACTION_OPEN_NOTIFICATION
            data = "gvoicewv://notif/${Uri.encode(action.tag)}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_NOTIF_KEY, action.notifKey)
            putExtra(EXTRA_NOTIF_TAG, action.tag)
            putExtra(EXTRA_NOTIF_CATEGORY, action.category.name)
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            action.tag.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(action.title)
            .setContentText(action.body)
            .setAutoCancel(true)
            .setOngoing(action.requireInteraction)
            .setPriority(
                if (action.category == NotificationCategory.VOICEMAIL) {
                    NotificationCompat.PRIORITY_DEFAULT
                } else {
                    NotificationCompat.PRIORITY_HIGH
                },
            )
            .setCategory(
                if (action.category == NotificationCategory.CALLS) {
                    NotificationCompat.CATEGORY_CALL
                } else {
                    NotificationCompat.CATEGORY_MESSAGE
                },
            )
            .setContentIntent(contentIntent)

        if (action.body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(action.body))
        }

        NotificationManagerCompat.from(context).notify(action.tag, WEB_NOTIFICATION_ID, builder.build())
    }

    fun cancelWebNotification(context: Context, tag: String?) {
        if (!tag.isNullOrBlank()) {
            NotificationManagerCompat.from(context).cancel(tag, WEB_NOTIFICATION_ID)
        }
    }

    fun buildKeepAliveNotification(context: Context): Notification {
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            KEEP_ALIVE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, KeepAliveService::class.java).apply {
            action = KeepAliveService.ACTION_STOP_KEEP_ALIVE
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            KEEP_ALIVE_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_KEEP_ALIVE)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(context.getString(R.string.keep_alive_notif_title))
            .setContentText(context.getString(R.string.keep_alive_notif_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentIntent)
            .addAction(0, context.getString(R.string.keep_alive_stop_action), stopPendingIntent)
            .build()
    }
}
