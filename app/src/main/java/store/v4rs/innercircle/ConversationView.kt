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

internal fun isMediaRequest(origin: String, source: String, resources: Array<out String>): Boolean {
    if (resources.isEmpty() || resources.any { it != PermissionRequest.RESOURCE_VIDEO_CAPTURE &&
            it != PermissionRequest.RESOURCE_AUDIO_CAPTURE }) return false
    return runCatching { serverOrigin(source) }.getOrNull() == origin
}

internal fun mediaPermissions(resources: Array<out String>): List<String> = resources.map {
    when (it) {
        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
        else -> error("Unsupported capture resource")
    }
}.distinct()

internal fun isContactLink(link: String): Boolean =
    link.length <= 350 && Regex("innercircle://[a-z0-9.-]+(:[0-9]{1,5})?/contact/[a-z0-9][a-z0-9_.-]{2,31}").matches(link)

/** Uses the selected server's web client for device keys and encrypted conversations. */
@SuppressLint("SetJavaScriptEnabled")
internal class ConversationView(
    private val activity: Activity,
    private val sessionOrigin: String,
    private val sessionToken: String?,
    requestedChat: String?,
    devices: Boolean,
    language: String,
    private val onAlerts: (() -> Unit)? = null,
    private val callTarget: Alert? = null,
    private val allowCallFiles: () -> Boolean = { false },
    private val allowCallMedia: () -> Boolean = { false },
    private val shareSetup: ((ConversationView) -> Unit)? = null,
    private val onRecovery: ((String?) -> Unit)? = null
) : WebView(activity) {
    companion object {
        const val MEDIA_REQUEST = 101
        const val PICK_FILE = 103
        const val TAKE_PHOTO = 104
    }

    var alertState: (() -> String)? = null
    fun publishAlerts() {
        if (!isAttachedToWindow || url != "$sessionOrigin/" || sessionToken == null) return
        val code = alertState?.invoke() ?: return
        postWebMessage(android.webkit.WebMessage("inner-alerts:$code"), android.net.Uri.parse(sessionOrigin))
    }

    fun preview(session: Session, event: Alert, callback: (String?) -> Unit) {
        fun valid() = isAttachedToWindow && url == "$sessionOrigin/" &&
            session.origin == sessionOrigin && session.token == sessionToken
        if (!valid()) return callback(null)
        val ports = createWebMessageChannel()
        var pending = true
        fun finish(value: String?) {
            if (!pending) return
            pending = false
            runCatching { ports[0].close() }
            callback(if (runCatching { valid() }.getOrDefault(false)) value else null)
        }
        ports[0].setWebMessageCallback(object : android.webkit.WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: android.webkit.WebMessagePort, message: android.webkit.WebMessage) {
                finish(message.data)
            }
        })
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ finish(null) }, 1500)
        val query = JSONObject().put("type","inner-alert").put("chat",event.chat).put("id",event.id)
        runCatching {
            postWebMessage(android.webkit.WebMessage(query.toString(),arrayOf(ports[1])), android.net.Uri.parse(sessionOrigin))
        }.onFailure { finish(null) }
    }

    private var fileChoice: android.webkit.ValueCallback<Array<android.net.Uri>>? = null

    private var capture: java.io.File? = null
    private var captureUri: android.net.Uri? = null

    fun takePhoto() {
        if (fileChoice == null) return
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), TAKE_PHOTO)
            return
        }
        try {
            val directory = java.io.File(activity.cacheDir, "captures").apply { mkdirs() }
            val file = java.io.File.createTempFile("photo-", ".jpg", directory)
            capture = file
            val uri = androidx.core.content.FileProvider.getUriForFile(activity, activity.packageName + ".camera", file)
            captureUri = uri
            val intent = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                clipData = android.content.ClipData.newRawUri("photo", uri)
                addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivityForResult(intent, TAKE_PHOTO)
        } catch (_: Exception) {
            android.widget.Toast.makeText(activity, R.string.capture_failed, android.widget.Toast.LENGTH_SHORT).show()
            finishPhoto(false)
        }
    }

    fun finishPhoto(success: Boolean) {
        val uri = captureUri
        if (uri != null) activity.revokeUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val valid = success && (capture?.length() ?: 0L) > 0L
        if (!valid) capture?.delete()
        capture = null
        captureUri = null
        finishSelection(if (valid) uri else null)
    }

    fun finishSelection(uri: android.net.Uri?) {
        val callback = fileChoice ?: return
        fileChoice = null
        callback.onReceiveValue(uri?.takeIf { it.scheme == "content" }?.let { arrayOf(it) })
    }

    private val approvedMedia = mutableSetOf<String>()
    private var pendingMedia: PermissionRequest? = null
    private var mediaDialog: AlertDialog? = null

    private var awaitingAndroid = false
    private val mediaQueue = ArrayDeque<PermissionRequest>()

    private fun handleMedia(request: PermissionRequest) {
        if (pendingMedia != null || awaitingAndroid) {
            mediaQueue.addLast(request)
            return
        }
        pendingMedia = request
        val permissions = mediaPermissions(request.resources)
        val missing = permissions.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty() && request.resources.all { it in approvedMedia }) {
            finishMediaRequest(true)
            return
        }
        val names = permissions.joinToString(", ") {
            activity.getString(if (it == Manifest.permission.CAMERA) R.string.camera else R.string.microphone)
        }
        mediaDialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.media_request, sessionOrigin, names))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (missing.isEmpty()) finishMediaRequest(true)
                else {
                    awaitingAndroid = true
                    activity.requestPermissions(missing.toTypedArray(), MEDIA_REQUEST)
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finishMediaRequest(false) }
            .setOnCancelListener { finishMediaRequest(false) }
            .show()
    }



    fun dismissOffer(call: Alert) {
        if (isAttachedToWindow && url == "$sessionOrigin/")
            evaluateJavascript("window.innerAndroidCall?.('${call.chat}','${call.id}','dismiss',false)", null)
    }

    val pip = CallPip(activity, this)
    fun leaveForPip() { if (fileChoice == null) pip.leave() }
    private val callAudio = CallAudio(activity)

    fun closeMedia() {
        pip.reset()
        callAudio.release()
        while (mediaQueue.isNotEmpty()) mediaQueue.removeFirst().deny()
        finishMediaRequest(false)
    }

    fun onMediaPermissionResult(allowed: Boolean) {
        if (!awaitingAndroid) return
        awaitingAndroid = false
        if (pendingMedia == null) nextMediaRequest() else finishMediaRequest(allowed)
    }

    private fun finishMediaRequest(allowed: Boolean) {
        val request = pendingMedia ?: return
        pendingMedia = null
        mediaDialog?.dismiss()
        mediaDialog = null
        if (allowed && isAttachedToWindow && isShown && !activity.isFinishing &&
            mediaPermissions(request.resources).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            approvedMedia.addAll(request.resources)
            request.grant(request.resources)
        } else request.deny()
        nextMediaRequest()
    }

    private fun nextMediaRequest() {
        if (!awaitingAndroid && mediaQueue.isNotEmpty()) handleMedia(mediaQueue.removeFirst())
    }

    private var pendingContact: String? = null

    fun offerContact(link: String) {
        if (sessionToken == null || !isContactLink(link)) return
        pendingContact = link
        deliverContact()
    }

    private fun deliverContact() {
        val link = pendingContact ?: return
        if (url != "$sessionOrigin/") return
        evaluateJavascript("window.innerContactLink?.(" + org.json.JSONObject.quote(link) + ")") {
            if (it == "true" && pendingContact == link) pendingContact = null
        }
    }

    init {
        val origin = sessionOrigin
        val id = requestedChat?.let { UUID.fromString(it).toString() }
        settings.javaScriptEnabled = true
        if (onRecovery == null) MobileProof.attach(this, origin)
        if (onRecovery == null && shareSetup == null) callAudio.attach(this, origin) {
            PermissionRequest.RESOURCE_AUDIO_CAPTURE in approvedMedia
        }
        if (onRecovery == null && shareSetup == null) pip.attach(origin) {
            PermissionRequest.RESOURCE_AUDIO_CAPTURE in approvedMedia
        }
        shareSetup?.invoke(this)
        if (onAlerts != null || callTarget != null || shareSetup != null) settings.userAgentString += " InnerCircleAndroid/1 InnerCircleCards/1"
        settings.domStorageEnabled = true
        // Remote WebRTC tracks and the camera preview arrive after the initiating tap.
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
                params: FileChooserParams
            ): Boolean {
                if (shareSetup != null || (callTarget != null && !allowCallFiles()) || fileChoice != null) {
                    callback.onReceiveValue(null)
                    return true
                }
                fileChoice = callback
                val picker = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    type = params.acceptTypes.singleOrNull()?.takeIf { it.contains('/') } ?: "*/*"
                }
                if (callTarget != null) {
                    // Keep the call camera and microphone in this activity.
                    try {
                        activity.startActivityForResult(picker, PICK_FILE)
                    } catch (_: android.content.ActivityNotFoundException) {
                        finishSelection(null)
                    }
                    return true
                }
                AlertDialog.Builder(activity)
                    .setItems(arrayOf(activity.getString(R.string.take_photo), activity.getString(R.string.choose_file))) { _, index ->
                        if (index == 0) takePhoto()
                        else try {
                            activity.startActivityForResult(picker, PICK_FILE)
                        } catch (_: android.content.ActivityNotFoundException) {
                            finishSelection(null)
                        }
                    }
                    .setOnCancelListener { finishSelection(null) }
                    .show()
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (shareSetup != null || !isAttachedToWindow || !isShown || activity.isFinishing ||
                    !isMediaRequest(origin, request.origin.toString(), request.resources) || mediaQueue.size >= 2) {
                    request.deny()
                    return
                }
                if (callTarget != null) {
                    if (allowCallMedia() && (callTarget.video || PermissionRequest.RESOURCE_VIDEO_CAPTURE !in request.resources) &&
                        mediaPermissions(request.resources).all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
                    {
                        approvedMedia.addAll(request.resources)
                        request.grant(request.resources)
                    } else request.deny()
                    return
                }
                handleMedia(request)
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingMedia === request) {
                    pendingMedia = null
                    mediaDialog?.dismiss()
                    mediaDialog = null
                    nextMediaRequest()
                } else mediaQueue.remove(request)
            }
        }
        var opened = false
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                pip.reset()
                callAudio.release()
            }
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                pip.reset()
                callAudio.release()
                return false
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if ((shareSetup != null || callTarget != null) && url.toString() != "$origin/") return true
                if (runCatching { serverOrigin(URI(url.scheme, url.encodedAuthority, null, null, null).toString()) }.getOrNull() != origin) return true
                if (url.path == "/" && url.query == "notifications=native") {
                    if (canOpenAlerts(origin, url.toString(), request.isForMainFrame, request.hasGesture())) {
                        post { if (isAttachedToWindow) onAlerts?.invoke() }
                    }
                    return true
                }
                if (onRecovery != null && request.isForMainFrame && url.path == "/" &&
                    (url.query == "recovered" || url.query == "recovery-closed")) {
                    val login = if (url.query == "recovered") url.fragment?.takeIf {
                        it.matches(Regex("[a-z0-9][a-z0-9_.-]{2,31}"))
                    } else null
                    post { onRecovery.invoke(login) }
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView, url: String) {
                deliverContact()
                publishAlerts()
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
        val credentials = if (sessionToken == null) "" else
            "sessionStorage.setItem('inner-circle-session', ${JSONObject.quote(sessionToken)});"
        val target = if (onRecovery != null) "/?recover=native" else "/"
        val scope = if (callTarget == null) "" else
            "sessionStorage.setItem('inner-native-call', " + JSONObject.quote(callTarget.chat + "/" + callTarget.id) + ");"
        val bootstrap = """<!doctype html><meta charset="utf-8"><script>
            $credentials
            $scope
            if ($lang) localStorage.setItem('inner-circle-language',$lang);
            else localStorage.removeItem('inner-circle-language');
            if ($devices) sessionStorage.setItem('inner-circle-open-devices', '1');
            location.replace('$target');
            </script>"""
        loadDataWithBaseURL("$origin/", bootstrap, "text/html", "UTF-8", null)
    }
}
