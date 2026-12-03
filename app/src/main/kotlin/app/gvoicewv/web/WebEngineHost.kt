package app.gvoicewv.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.MutableContextWrapper
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ValueCallback
import androidx.activity.ComponentActivity
import app.gvoicewv.download.DownloadEvent

/**
 * Holds a single application-scoped [SystemWebViewEngine] backed by a [MutableContextWrapper]
 * so background Keep-Alive operation can keep Google Voice's WebView running across Activity
 * lifecycle destruction. [detach] always swaps [MutableContextWrapper.baseContext] back to
 * `applicationContext` and clears Activity callback references so no [Activity] instance leaks.
 */
@SuppressLint("StaticFieldLeak")
object WebEngineHost {
    private var contextWrapper: MutableContextWrapper? = null
    private var engine: SystemWebViewEngine? = null
    private var permissionRequester: (() -> Unit)? = null
    private var fileChooserHandler: ((ValueCallback<Array<Uri>>, FileChooserSpec) -> Boolean)? = null
    private var downloadEventHandler: ((DownloadEvent) -> Unit)? = null

    fun attach(
        activity: ComponentActivity,
        onRequestNotificationPermission: () -> Unit,
        onShowFileChooser: (ValueCallback<Array<Uri>>, FileChooserSpec) -> Boolean,
        onDownloadEvent: (DownloadEvent) -> Unit,
    ): SystemWebViewEngine {
        permissionRequester = onRequestNotificationPermission
        fileChooserHandler = onShowFileChooser
        downloadEventHandler = onDownloadEvent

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
            onShowFileChooser = { callback, spec -> fileChooserHandler?.invoke(callback, spec) ?: false },
            onDownloadEvent = { event -> downloadEventHandler?.invoke(event) },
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
        permissionRequester = null
        fileChooserHandler = null
        downloadEventHandler = null

        if (!keepAliveInBackground) {
            currentEngine.destroy()
            engine = null
            contextWrapper = null
        }
    }

    fun releaseIfDetached() {
        val base = contextWrapper?.baseContext
        if (base !is Activity) {
            engine?.destroy()
            engine = null
            contextWrapper = null
            permissionRequester = null
            fileChooserHandler = null
            downloadEventHandler = null
        }
    }
}
