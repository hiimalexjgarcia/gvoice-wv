package app.gvoicewv.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gvoicewv.call.CallUiState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationHelperTest {

    @Test
    fun ensureChannelsRegistersAllSixChannelsAndIncomingCallAttributes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NotificationHelper.ensureChannels(context)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val expectedIds = listOf(
            NotificationChannels.CHANNEL_MESSAGES,
            NotificationChannels.CHANNEL_VOICEMAIL,
            NotificationChannels.CHANNEL_CALLS,
            NotificationChannels.CHANNEL_INCOMING_CALL,
            NotificationChannels.CHANNEL_KEEP_ALIVE,
            NotificationChannels.CHANNEL_ACTIVE_CALL,
        )
        expectedIds.forEach { channelId ->
            assertNotNull("Expected notification channel $channelId", notificationManager.getNotificationChannel(channelId))
        }

        val incomingChannel = notificationManager.getNotificationChannel(NotificationChannels.CHANNEL_INCOMING_CALL)!!
        assertEquals(NotificationManager.IMPORTANCE_HIGH, incomingChannel.importance)
        assertTrue(incomingChannel.shouldVibrate())
        assertArrayEquals(longArrayOf(0L, 1000L, 1000L), incomingChannel.vibrationPattern)
        if (RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) != null) {
            assertEquals(
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                incomingChannel.audioAttributes?.usage,
            )
        }
    }

    @Test
    fun foregroundServiceNotificationsTargetDedicatedChannels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val keepAliveNotification = NotificationHelper.buildKeepAliveNotification(context)
        assertEquals(NotificationChannels.CHANNEL_KEEP_ALIVE, keepAliveNotification.channelId)

        val incomingCallNotification = NotificationHelper.buildIncomingCallNotification(
            context = context,
            callerTitle = "Jane Doe",
            callerSubtitle = "(555) 010-1234",
        )
        assertEquals(NotificationChannels.CHANNEL_INCOMING_CALL, incomingCallNotification.channelId)
        assertEquals(Notification.CATEGORY_CALL, incomingCallNotification.category)
        assertEquals(Notification.VISIBILITY_PUBLIC, incomingCallNotification.visibility)
        assertTrue((incomingCallNotification.flags and Notification.FLAG_INSISTENT) != 0)
        assertNotNull(incomingCallNotification.fullScreenIntent)
        assertEquals(
            "android.app.Notification\$CallStyle",
            incomingCallNotification.extras.getString(Notification.EXTRA_TEMPLATE),
        )

        val activeCallNotification = NotificationHelper.buildActiveCallNotification(
            context,
            CallUiState(isCallActive = true, activeCallerName = "Jane Doe"),
        )
        assertEquals(NotificationChannels.CHANNEL_ACTIVE_CALL, activeCallNotification.channelId)
        assertEquals(Notification.CATEGORY_CALL, activeCallNotification.category)
        assertEquals(
            "android.app.Notification\$CallStyle",
            activeCallNotification.extras.getString(Notification.EXTRA_TEMPLATE),
        )
    }
}
