package app.gvoicewv.web

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/**
 * Launches external intents from the WebView: opening a URL in a Custom Tab (falling back to a
 * plain VIEW intent) and dispatching system schemes such as `tel:` to the dialer. Adds
 * `FLAG_ACTIVITY_NEW_TASK` when the host context is not an Activity.
 */
internal class ExternalIntentDispatcher(private val context: Context) {

    fun openInExternalBrowser(url: String) {
        val uri = url.toUri()
        val isActivityContext = hasActivityContext()
        val launchedCustomTab = runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            if (!isActivityContext) {
                customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            customTabsIntent.launchUrl(context, uri)
        }.isSuccess
        if (!launchedCustomTab) {
            runCatching {
                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    if (!isActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(viewIntent)
            }
        }
    }

    fun dispatchSystemScheme(url: String) {
        val uri = url.toUri()
        val action = if (uri.scheme.equals("tel", ignoreCase = true)) {
            Intent.ACTION_DIAL
        } else {
            Intent.ACTION_VIEW
        }
        val isActivityContext = hasActivityContext()
        runCatching {
            val schemeIntent = Intent(action, uri).apply {
                if (!isActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(schemeIntent)
        }
    }

    private fun hasActivityContext(): Boolean {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return true
            current = current.baseContext
        }
        return current is Activity
    }
}