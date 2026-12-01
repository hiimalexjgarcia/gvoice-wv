package app.gvoicewv.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.MutableContextWrapper
import android.view.ViewGroup
import androidx.activity.ComponentActivity

/**
 * Holds a single application-scoped [SystemWebViewEngine] backed by a [MutableContextWrapper]
 * so background Keep-Alive operation can keep Google Voice's WebView running across Activity
 * lifecycle destruction. [detach] always swaps [MutableContextWrapper.baseContext] back to
 * `applicationContext` so no [Activity] instance leaks.
 */
@SuppressLint("StaticFieldLeak")
object WebEngineHost {
    private var contextWrapper: MutableContextWrapper? = null
    private var engine: SystemWebViewEngine? = null
    private var permissionRequester: (() -> Unit)? = null

    fun attach(
        activity: ComponentActivity,
        onRequestNotificationPermission: () -> Unit,
    ): SystemWebViewEngine {
        permissionRequester = onRequestNotificationPermission
        val existingEngine = engine
        if (existingEngine != null) {
            contextWrapper?.baseContext = activity
            (existingEngine.webView.parent as? ViewGroup)?.removeView(existingEngine.webView)
            return existingEngine
        }

        val wrapper = MutableContextWrapper(activity)
        val createdEngine = SystemWebViewEngine(
            context = wrapper,
            onRequestNotificationPermission = { permissionRequester?.invoke() },
        )
        contextWrapper = wrapper
        engine = createdEngine
        return createdEngine
    }

    fun detach(activity: ComponentActivity, keepAliveInBackground: Boolean) {
        val currentEngine = engine ?: return
        if (contextWrapper?.baseContext !== activity) return

        (currentEngine.webView.parent as? ViewGroup)?.removeView(currentEngine.webView)
        contextWrapper?.baseContext = activity.applicationContext

        if (!keepAliveInBackground) {
            currentEngine.destroy()
            engine = null
            contextWrapper = null
            permissionRequester = null
        }
    }

    fun releaseIfDetached() {
        val base = contextWrapper?.baseContext
        if (base !is Activity) {
            engine?.destroy()
            engine = null
            contextWrapper = null
            permissionRequester = null
        }
    }
}
