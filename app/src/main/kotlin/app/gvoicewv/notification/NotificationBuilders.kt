package app.gvoicewv.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import app.gvoicewv.MainActivity
import app.gvoicewv.R
import app.gvoicewv.call.CallAudioRoute
import app.gvoicewv.call.CallForegroundService
import app.gvoicewv.call.CallUiState
import app.gvoicewv.call.IncomingCallActionReceiver

/**
 * Builds the immutable [Notification] objects for incoming calls, the keep-alive service,
 * and the active-call foreground service. Channel registration and posting live in
 * [NotificationHelper]; this object only assembles the notifications themselves.
 */
internal object NotificationBuilders {

    fun buildIncomingCallNotification(
        context: Context,
        callerTitle: String,
        callerSubtitle: String,
        accountLabel: String? = null,
    ): Notification {
        NotificationHelper.ensureChannels(context)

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
            action = NotificationHelper.ACTION_INCOMING_CALL_FULL_SCREEN
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            NotificationHelper.INCOMING_CALL_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            action = NotificationHelper.ACTION_ANSWER_INCOMING_CALL
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        val answerPendingIntent = PendingIntent.getActivity(
            context,
            NotificationHelper.INCOMING_CALL_NOTIFICATION_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(context, IncomingCallActionReceiver::class.java).apply {
            action = NotificationHelper.ACTION_DECLINE_INCOMING_CALL
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            NotificationHelper.INCOMING_CALL_NOTIFICATION_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(NotificationHelper.BRAND_COLOR)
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
            builder.setSubText(cleanLabel).setGroup(NotificationHelper.NOTIFICATION_GROUP_PREFIX + cleanLabel)
        }

        return builder
            .build()
            .apply {
                flags = flags or Notification.FLAG_INSISTENT
            }
    }

    fun buildKeepAliveNotification(context: Context): Notification {
        NotificationHelper.ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NotificationHelper.KEEP_ALIVE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, KeepAliveService::class.java).apply {
            action = KeepAliveService.ACTION_STOP_KEEP_ALIVE
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            NotificationHelper.KEEP_ALIVE_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_KEEP_ALIVE)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(NotificationHelper.BRAND_COLOR)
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
        NotificationHelper.ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NotificationHelper.ACTIVE_CALL_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleSpeakerIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_TOGGLE_SPEAKER
        }
        val toggleSpeakerPendingIntent = PendingIntent.getService(
            context,
            NotificationHelper.ACTIVE_CALL_NOTIFICATION_ID + 1,
            toggleSpeakerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val endCallIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallForegroundService.ACTION_END_CALL
        }
        val endCallPendingIntent = PendingIntent.getService(
            context,
            NotificationHelper.ACTIVE_CALL_NOTIFICATION_ID + 2,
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

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_ACTIVE_CALL)
            .setSmallIcon(R.drawable.ic_stat_gv_notification)
            .setColor(NotificationHelper.BRAND_COLOR)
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
}