package store.v4rs.innercircle

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.view.*
import android.widget.*
import java.time.Instant

// Separate task: the locked surface contains only native call controls.
class CallActivity : Activity() {
    private val service = NotificationService
    private val handler = Handler(Looper.getMainLooper())
    private val lock by lazy { getSystemService(KeyguardManager::class.java) }
    private lateinit var owner: Session
    private lateinit var instance: String
    private lateinit var call: Alert
    private lateinit var root: FrameLayout
    private lateinit var panel: CallPanel
    private val status get() = panel.status
    private val progress get() = panel.progress
    private val decline get() = panel.decline
    private var screen: ConversationView? = null
    private var command = "show"
    private var ownsCall = false
    private var joined = false
    private var webVisible = false
    private var seen = false
    private var stopping = false
    private var since = 0L
    private val poll = object : Runnable {
        override fun run() {
            if (isFinishing || stopping) return
            if (!valid()) { finish(); return }
            if (command != "show" && screen != null) {
                val elapsed = SystemClock.elapsedRealtime() - since
                if ((!seen && elapsed > 15000) || (command in listOf("decline","hangup") && elapsed > 12000)) {
                    failed(R.string.call_unavailable)
                    return
                }
                val script = "window.innerAndroidCall?.('${call.chat}','${call.id}','$command',${call.video})"
                val pending = command
                screen?.evaluateJavascript(script) { result ->
                    if (isFinishing || stopping) return@evaluateJavascript
                    if (command == pending) handle(result?.trim('"'))
                }
            }
            handler.postDelayed(this, 400)
        }
    }

    private fun valid(): Boolean {
        if (isFinishing || isDestroyed || service.current !== owner || service.instance != instance || !owner.expires.isAfter(Instant.now())) return false
        if (joined) return true
        if (command == "answer" && call.id in service.answered) return true
        return service.ringing[call.id] == call && call.remaining(Instant.now()) > 0
    }

    private fun lockSurface(show: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(show)
            setTurnScreenOn(show)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (show) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.data?.schemeSpecificPart
        owner = service.current ?: return finish()
        instance = intent.getStringExtra("instance") ?: return finish()
        call = service.ringing[id] ?: return finish()
        if (!valid() || service.activeCall != null) return finish()
        ownsCall = true
        service.activeCall = call.id
        lockSurface(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyInnerWindowInsets()
        root = FrameLayout(this)
        panel = CallPanel(this, ::answer) {
            if (command == "answer") begin("hangup") else begin("decline")
        }
        panel.chats.setOnClickListener { openChats() }
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        notice(if (call.video) R.string.video_incoming else R.string.call_alert)
        dispatch(intent)
        handler.post(poll)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (::call.isInitialized && valid()) dispatch(intent)
    }

    private fun dispatch(source: Intent) {
        if (source.data?.schemeSpecificPart != call.id || source.getStringExtra("instance") != instance ||
            command != "show" || stopping) return
        when (source.action) {
            "answer" -> answer()
            "decline" -> begin("decline")
        }
    }

    private fun notice(code: Int, busy: Boolean = false) {
        if (status.tag != code) {
            status.tag = code
            status.setText(code)
            status.setTextColor(Feedback.category(code).color)
        }
        progress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun answer() {
        if (command != "show" || !valid()) return
        val required = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (call.video) required.add(Manifest.permission.CAMERA)
        val missing = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (lock.isKeyguardLocked && (call.video || missing.isNotEmpty())) {
            notice(R.string.call_unlock)
            lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { if (!isFinishing && !isDestroyed) answer() }
            })
        } else if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 107)
        } else begin("answer")
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 107 || command != "show") return
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) answer()
        else notice(R.string.call_permission)
    }

    private fun begin(action: String) {
        if (!valid() || stopping) return finish()
        if (action == "hangup" && !seen) return finish()
        command = action
        since = SystemClock.elapsedRealtime()
        if (action == "answer" && call.video) lockSurface(false)
        panel.stopRinging()
        decline.visibility = if (action == "answer") View.VISIBLE else View.GONE
        notice(if (action == "answer") R.string.call_connecting else R.string.call_ending, true)
        if (screen != null) return
        val view = ConversationView(this, owner.origin, owner.token, null, false,
            getSharedPreferences("interface", MODE_PRIVATE).getString("language", "") ?: "",
            callTarget = call,
            allowCallFiles = { webVisible && !lock.isKeyguardLocked && valid() && !stopping },
            allowCallMedia = {
                command == "answer" && !webVisible && valid() && !stopping && (!call.video || !lock.isKeyguardLocked)
            })
        screen = view
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.isFocusable = false
        // Chromium chooses its viewport during navigation. Keep the final size even
        // while the opaque native panel is the only visible/interactive surface.
        view.alpha = 0f
        view.isEnabled = false
        root.addView(view, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun revealWeb() {
        if (webVisible || !joined || lock.isKeyguardLocked || lock.isDeviceLocked ||
            !valid() || stopping || command != "answer") return
        lockSurface(false)
        webVisible = true
        updateCapturePolicy()
        panel.hideAfterUnlock()
        screen?.apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            isFocusable = true
            isFocusableInTouchMode = true
            isEnabled = true
            alpha = 1f
            requestFocus()
        }
    }

    // Only the unlocked, foreground conversation follows MainActivity's screenshot policy.
    private var resumed = false

    private fun updateCapturePolicy() {
        if (webVisible && resumed && !lock.isKeyguardLocked && !lock.isDeviceLocked) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateCapturePolicy()
    }

    override fun onPause() {
        resumed = false
        updateCapturePolicy()
        super.onPause()
    }

    private fun openChats() {
        if (!joined || !valid() || stopping || command != "answer") return
        if (lock.isKeyguardLocked) {
            lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { if (!lock.isKeyguardLocked) openChats() }
            })
            return
        }
        screen?.evaluateJavascript("window.innerAndroidCall?.('${call.chat}','${call.id}','minimize',false)") {
            if (it == "true") revealWeb()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ConversationView.PICK_FILE) {
            val allowed = webVisible && valid() && !stopping && !lock.isKeyguardLocked
            screen?.finishSelection(if (allowed && resultCode == RESULT_OK) data?.data else null)
        }
    }

    private fun media(action: String) {
        if (webVisible || command != "answer" || stopping || !valid() || call.video) return
        val script = "window.innerAndroidCall?.('${call.chat}','${call.id}','$action',false)"
        screen?.evaluateJavascript(script) { raw ->
            if (command != "answer" || stopping || !valid()) return@evaluateJavascript
            val state = runCatching { org.json.JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript
            if (!state.has("enabled")) return@evaluateJavascript
            val devices = state.optJSONArray("available")
            val routes = if (devices == null) emptySet() else
                (0 until devices.length()).map { devices.optString(it) }.toSet()
            if (webVisible) return@evaluateJavascript
            panel.showMedia(state.getBoolean("enabled"), routes, state.optString("current"), ::media)
            if (joined) notice(if (state.optBoolean("error")) R.string.call_route_error else R.string.call_connected)
        }
    }

    private fun handle(result: String?) {
        when (result) {
            "transferring" -> return // Keep the WebView until the file operation settles.
            "waiting" -> if (seen) finish()
            "closed", "inactive" -> finish()
            "failed" -> failed(R.string.call_unavailable)
            "connecting" -> { seen = true; media("media") }
            "connected" -> {
                if (!joined) {
                    joined = true
                    seen = true
                    panel.connected()
                    notice(R.string.call_connected)
                }
                // The same WebView already owns the call dialog and its WebRTC tracks.
                // Recheck on later polls for voice calls answered on the lock screen.
                if (!webVisible) {
                    revealWeb()
                    if (!webVisible) media("media")
                }
            }
        }
    }

    private fun failed(code: Int) {
        stopping = true
        panel.stopRinging()
        notice(code)
        decline.visibility = View.GONE
        handler.postDelayed({ finish() }, 3000)
    }

    @Deprecated("Android back")
    override fun onBackPressed() {
        if (webVisible && command == "answer") {
            screen?.evaluateJavascript("window.innerAndroidCall?.('${call.chat}','${call.id}','switchScreen',${call.video})") {
                if (it != "true" && !isFinishing) finish()
            }
        } else if (joined && panel.chats.visibility == View.VISIBLE) openChats()
        else if (command == "answer") begin("hangup") else finish()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (webVisible) screen?.leaveForPip()
    }

    override fun onPictureInPictureModeChanged(inPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(inPictureInPictureMode, newConfig)
        if (!inPictureInPictureMode) screen?.pip?.exit()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (ownsCall && service.activeCall == call.id && instance == service.instance) service.activeCall = null
        screen?.apply {
            finishSelection(null)
            closeMedia()
            root.removeView(this)
            stopLoading()
            destroy()
        }
        screen = null
        super.onDestroy()
    }
}
