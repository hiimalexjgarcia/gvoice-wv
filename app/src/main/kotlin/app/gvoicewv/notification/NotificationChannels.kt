package app.gvoicewv.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationManagerCompat
import app.gvoicewv.R

/**
 * Defines and registers the Android notification channels GVoice WV posts to. Keeping channel
 * creation here (separate from notification building) makes the channel set easy to audit.
 */
internal object NotificationChannels {
    const val CHANNEL_MESSAGES = "gv_messages"
    const val CHANNEL_VOICEMAIL = "gv_voicemail"
    const val CHANNEL_CALLS = "gv_calls"
    const val CHANNEL_INCOMING_CALL = "gv_incoming_call"
    const val CHANNEL_KEEP_ALIVE = "gv_keep_alive"
    const val CHANNEL_ACTIVE_CALL = "gv_active_call"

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
                CHANNEL_INCOMING_CALL,
                context.getString(R.string.notif_channel_incoming_call),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_incoming_call_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 1000L, 1000L)
                val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                if (ringtoneUri != null) {
                    setSound(
                        ringtoneUri,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
            },
            NotificationChannel(
                CHANNEL_KEEP_ALIVE,
                context.getString(R.string.notif_channel_keep_alive),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notif_channel_keep_alive_desc)
                setShowBadge(false)
            },
            NotificationChannel(
                CHANNEL_ACTIVE_CALL,
                context.getString(R.string.notif_channel_active_call),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notif_channel_active_call_desc)
                setShowBadge(false)
            },
        )
        manager.createNotificationChannels(channels)
    }
}