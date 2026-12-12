package store.v4rs.innercircle

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.URI
import java.util.UUID

internal fun isCameraRequest(origin: String, source: String, resources: Array<out String>): Boolean {
    if (resources.singleOrNull() != PermissionRequest.RESOURCE_VIDEO_CAPTURE) return false
    return runCatching { serverOrigin(source) }.getOrNull() == origin
}

/** Uses the selected server's web client for device keys and encrypted conversations. */
@SuppressLint("SetJavaScriptEnabled")
internal class ConversationView(
    private val activity: Activity,
    session: Session,
    requestedChat: String?,
    devices: Boolean,
    language: String
) : WebView(activity) {
    companion object {
        const val CAMERA_REQUEST = 101
    }

    private var pendingCamera: PermissionRequest? = null
    private var cameraDialog: AlertDialog? = null

    fun finishCameraRequest(allowed: Boolean) {
        val request = pendingCamera ?: return
        pendingCamera = null
        cameraDialog?.dismiss()
        cameraDialog = null
        if (allowed && isAttachedToWindow && !activity.isFinishing) {
            request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
        } else request.deny()
    }

    init {
        val origin = session.origin
        val id = requestedChat?.let { UUID.fromString(it).toString() }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                if (pendingCamera != null || !isAttachedToWindow ||
                    !isCameraRequest(origin, request.origin.toString(), request.resources)) {
                    request.deny()
                    return
                }
                pendingCamera = request
                if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
                    return
                }
                cameraDialog = AlertDialog.Builder(activity)
                    .setMessage(activity.getString(R.string.camera_request, origin))
                    .setPositiveButton(android.R.string.ok) { _, _ -> finishCameraRequest(true) }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> finishCameraRequest(false) }
                    .setOnCancelListener { finishCameraRequest(false) }
                    .show()
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingCamera === request) {
                    pendingCamera = null
                    cameraDialog?.dismiss()
                    cameraDialog = null
                }
            }
        }
        var opened = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                return runCatching { serverOrigin(URI(url.scheme, url.encodedAuthority, null, null, null).toString()) }.getOrNull() != origin
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (opened || id == null || url != "$origin/") return
                // The bootstrap and the real page share a base URL; only the real page has this list.
                evaluateJavascript("""
                    (() => {
                      const list = document.getElementById('chat-contacts');
                      if (!list) return false;
                      const open = () => {
                        const button = list.querySelector('li[data-id="$id"] > button');
                        if (!button) return false;
                        button.click();
                        return true;
                      };
                      if (!open()) {
                        const watch = new MutationObserver(() => { if (open()) watch.disconnect(); });
                        watch.observe(list, {childList:true});
                        setTimeout(() => watch.disconnect(), 15000);
                      }
                      return true;
                    })()
                """.trimIndent()) { if (it == "true") opened = true }
            }
        }
        // Seed sessionStorage on the trusted HTTPS origin. No credentials in the URL or native JS bridge.
        val lang = JSONObject.quote(language.takeIf { it == "en" || it == "ru" } ?: "")
        val bootstrap = """<!doctype html><meta charset="utf-8"><script>
            sessionStorage.setItem('inner-circle-session', ${JSONObject.quote(session.token)});
            if ($lang) localStorage.setItem('inner-circle-language',$lang);
            else localStorage.removeItem('inner-circle-language');
            if ($devices) sessionStorage.setItem('inner-circle-open-devices', '1');
            location.replace('/');
            </script>"""
        loadDataWithBaseURL("$origin/", bootstrap, "text/html", "UTF-8", null)
    }
}
