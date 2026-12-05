package app.gvoicewv.call

/**
 * Pure decision for the single-call-at-a-time policy. When a call is already active or ringing on
 * one account, an incoming call on a *different* account is auto-declined so two accounts never
 * compete for audio routing. Calls on the same account (or when idle) are always allowed.
 */
internal object CallBusyPolicy {
    fun shouldAutoDecline(
        isCallActive: Boolean,
        hasIncomingCall: Boolean,
        currentAccountId: String?,
        incomingAccountId: String,
    ): Boolean =
        (isCallActive || hasIncomingCall) &&
            currentAccountId != null &&
            currentAccountId != incomingAccountId
}