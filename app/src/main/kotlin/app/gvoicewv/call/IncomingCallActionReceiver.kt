package app.gvoicewv.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.gvoicewv.notification.NotificationHelper

/**
 * Handles background notification actions (such as declining a ringing incoming Google Voice
 * call) without launching or bringing the Activity to the foreground.
 */
class IncomingCallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == NotificationHelper.ACTION_DECLINE_INCOMING_CALL) {
            CallSessionCoordinator.declineIncomingCall(context.applicationContext)
        }
    }
}
