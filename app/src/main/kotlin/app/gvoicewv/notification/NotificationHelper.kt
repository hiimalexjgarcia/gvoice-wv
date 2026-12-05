package app.gvoicewv.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.gvoicewv.MainActivity
import app.gvoicewv.R
import app.gvoicewv.call.CallAudioRoute
import app.gvoicewv.call.CallForegroundService
import app.gvoicewv.call.CallSessionCoordinator
import app.gvoicewv.call.CallUiState
import app.gvoicewv.call.IncomingCallActionReceiver

/**
 * Registers notification channels and builds/displays Android notifications for
 * Google Voice messages, voicemails, calls, incoming ringing calls, and the optional keep-alive service.
 */
object NotificationHelper {
    const val ACTION_OPEN_NOTIFICATION = "app.gvoicewv.action.OPEN_NOTIFICATION"
    const val ACTION_INCOMING_CALL_FULL_SCREEN = "app.gvoicewv.action.INCOMING_CALL_FULL_SCREEN"
    const val ACTION_ANSWER_INCOMING_CALL = "app.gvoicewv.action.ANSWER_INCOMING_CALL"
    const val ACTION_DECLINE_INCOMING_CALL = "app.gvoicewv.action.DECLINE_INCOMING_CALL"
    const val EXTRA_NOTIF_KEY = "notif_key"
    const val EXTRA_NOTIF_TAG = "notif_tag"
    const val EXTRA_NOTIF_CATEGORY = "notif_category"
    const val EXTRA_NOTIF_ACCOUNT = "notif_account"

    const val KEEP_ALIVE_NOTIFICATION_ID = 1001
    const val ACTIVE_CALL_NOTIFICATION_ID = 1002
    const val INCOMING_CALL_NOTIFICATION_ID = 1003
    const val WEB_NOTIFICATION_ID = 2001

    const val CHANNEL_MESSAGES = "gv_messages"
    const val CHANNEL_VOICEMAIL = "gv_voicemail"
    const val CHANNEL_CALLS = "gv_calls"
    const val CHANNEL_INCOMING_CALL = "gv_incoming_call"
    const val CHANNEL_KEEP_ALIVE = "gv_keep_alive"
    const val CHANNEL_ACTIVE_CALL = "gv_active_call"

    private const val BRAND_COLOR = 0xFF7C3AED.toInt()
    private const val NOTIFICATION_GROUP_PREFIX = "gv:acct:"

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
        showWebNotification(context, action, accountLabel = null, accountId = null, decline = {})
    }

    /**
     * Posts a message/voicemail/call notification. When [accountLabel] is provided the
     * notification is grouped per account and labelled with the account, so notifications from
     * several Google Voice accounts stay distinguishable and bundle cleanly. [accountId] and
     * [decline] are used to route an incoming-call notification to the right account's engine.
     */
    fun showWebNotification(
        context: Context,
        action: BridgeIncomingAction.ShowNotification,
        accountLabel: String?,
        accountId: String?,
        decline: () -> Unit,
    ) {
        if (action.category == NotificationCategory.CALLS && action.requireInteraction) {
            CallSessionCoordinator.onIncomingCallStarted(
                context = context,
                accountId = accountId.orEmpty(),
                accountLabel = accountLabel,
                callerTitle = action.title,
                callerSubtitle = action.body,
                webNotifTag = action.tag,
                decline = decline,
            )
            return
        }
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
            if (!accountId.isNullOrBlank()) putExtra(EXTRA_NOTIF_ACCOUNT, accountId)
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

        val cleanLabel = accountLabel?.trim().orEmpty()
        if (cleanLabel.isNotEmpty()) {
            builder.setSubText(cleanLabel).setGroup(NOTIFICATION_GROUP_PREFIX + cleanLabel)
        }

        if (action.body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(action.body))
        }

        NotificationManagerCompat.from(context).notify(
            NotificationTags.resolve(accountId, action.tag),
            WEB_NOTIFICATION_ID,
            builder.build(),
        )
    }

    fun cancelWebNotification(context: Context, tag: String?) {
        cancelWebNotification(context, tag, accountId = null)
    }

    fun cancelWebNotification(context: Context, tag: String?, accountId: String?) {
        if (!tag.isNullOrBlank()) {
            NotificationManagerCompat.from(context).cancel(
                NotificationTags.resolve(accountId, tag),
                WEB_NOTIFICATION_ID,
            )
        }
    }

    /**
     * Posts a high-priority, persistent ringing incoming call notification with Answer,
     * Decline, and lock-screen full-screen wake support.
     */
    fun showIncomingCallNotification(
        context: Context,
        callerTitle: String,
        callerSubtitle: String,
        accountLabel: String? = null,
    ) {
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

        NotificationManagerCompat.from(context).notify(
            INCOMING_CALL_NOTIFICATION_ID,
            buildIncomingCallNotification(context, callerTitle, callerSubtitle, accountLabel),
        )
    }

    fun buildIncomingCallNotification(
        context: Context,
        callerTitle: String,
        callerSubtitle: String,
        accountLabel: String? = null,
    ): Notification {
        ensureChannels(context)

        val defaultIncoming = context.getString(R.string.incoming_call_default_title)
        val cleanTitle = callerTitle.trim().ifBlank { defaultIncoming }
        val cleanSubtitle = callerSubtitle.trim().ifBlank {
            if (cleanTitle.equals(defaultIncoming, ignoreCase = true)) {
                context.getString(R.string.app_name)
            } else {
                defaultIncoming
            }
        }
        val caller = Person.Builder()
            .setName(cleanTitle)
            .setImportant(true)
            .build()

        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_INCOMING_CALL_FULL_SCREEN
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            INCOMING_CALL_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_ANSWER_INCOMING_CALL
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        val answerPendingIntent = PendingIntent.getActivity(
            context,
            INCOMING_CALL_NOTIFICATION_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(context, IncomingCallActionReceiver::class.java).apply {
            action = ACTION_DECLINE_INCOMING_CALL
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            INCOMING_CALL_NOTIFICATION_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(cleanTitle)
            .setContentText(cleanSubtitle)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    caller,
                    declinePendingIntent,
                    answerPendingIntent,
                ),
            )

        val cleanLabel = accountLabel?.trim().orEmpty()
        if (cleanLabel.isNotEmpty()) {
            builder.setSubText(cleanLabel).setGroup(NOTIFICATION_GROUP_PREFIX + cleanLabel)
        }

        return builder
            .build()
            .apply {
                flags = flags or Notification.FLAG_INSISTENT
            }
    }

    fun cancelIncomingCallNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(INCOMING_CALL_NOTIFICATION_ID)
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

    fun buildActiveCallNotification(context: Context, callState: CallUiState): Notification {
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            ACTIVE_CALL_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleSpeakerIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_TOGGLE_SPEAKER
        }
        val toggleSpeakerPendingIntent = PendingIntent.getService(
            context,
            ACTIVE_CALL_NOTIFICATION_ID + 1,
            toggleSpeakerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val endCallIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_END_CALL
        }
        val endCallPendingIntent = PendingIntent.getService(
            context,
            ACTIVE_CALL_NOTIFICATION_ID + 2,
            endCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val routeRes = when (callState.activeRoute) {
            CallAudioRoute.EARPIECE -> R.string.call_audio_route_earpiece
            CallAudioRoute.SPEAKER -> R.string.call_audio_route_speaker
            CallAudioRoute.BLUETOOTH -> R.string.call_audio_route_bluetooth
            CallAudioRoute.WIRED_HEADSET -> R.string.call_audio_route_headset
        }
        val speakerActionRes = if (callState.activeRoute == CallAudioRoute.SPEAKER) {
            R.string.call_action_speaker_off
        } else {
            R.string.call_action_speaker_on
        }

        val callerLabel = callState.activeCallerName
            ?.trim()
            .orEmpty()
            .ifBlank { context.getString(R.string.active_call_notif_title) }
        val caller = Person.Builder()
            .setName(callerLabel)
            .setImportant(true)
            .build()

        val builder = NotificationCompat.Builder(context, CHANNEL_ACTIVE_CALL)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(callerLabel)
            .setContentText(context.getString(routeRes))
            .setOngoing(true)
            .setSilent(true)
            .setUsesChronometer(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(contentIntent)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(caller, endCallPendingIntent))
            .addAction(0, context.getString(speakerActionRes), toggleSpeakerPendingIntent)

        val accountLabel = callState.accountLabel?.trim().orEmpty()
        if (accountLabel.isNotEmpty()) {
            builder.setSubText(accountLabel)
        }

        return builder.build()
    }

    fun updateActiveCallNotification(context: Context, callState: CallUiState) {
        if (!callState.isCallActive) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        runCatching {
            NotificationManagerCompat.from(context).notify(
                ACTIVE_CALL_NOTIFICATION_ID,
                buildActiveCallNotification(context, callState),
            )
        }
    }
}
