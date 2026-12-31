package store.v4rs.innercircle

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread

internal fun Activity.applyInnerWindowInsets() {
    findViewById<View>(android.R.id.content).setOnApplyWindowInsetsListener { view, insets ->
        @Suppress("DEPRECATION")
        view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
            insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        insets
    }
}

// Keep an in-flight request and its result across configuration changes.
private class LoginState(private val store: SessionStore) {
    var setup = false
    var remember = false
    var address = ""
    var login = ""
    var session: Session? = null
    var busy = false
    var message = 0
    var changed: (() -> Unit)? = null
    val handler = Handler(Looper.getMainLooper())

    var section = R.string.chats
    var rows = emptyList<org.json.JSONObject>()
    var loaded = false
    var fetching = false
    var generation = 0
    var admitted: Session? = null
    var checking = false
    var approvalScreen = false
    var gateMessage = 0

    fun checkAccess(api: InnerServer, current: Session, openPending: Boolean = true) {
        if (checking || busy) return
        checking = true
        gateMessage = 0
        thread {
            val result = try {
                if (api.requiresApproval(current)) R.string.approval_required else 0
            } catch (e: HttpFailure) {
                if (e.status == 401) R.string.expired else R.string.failed
            } catch (_: IOException) {
                R.string.network
            } catch (_: Exception) {
                R.string.failed
            }
            handler.post {
                checking = false
                if (session === current) {
                    gateMessage = result
                    when (result) {
                        0 -> admitted = current
                        R.string.approval_required -> approvalScreen = openPending
                        R.string.expired -> {
                            store.clear()
                            session = null
                            navigate(R.string.chats)
                            message = result
                        }
                    }
                }
                changed?.invoke()
            }
        }
    }

    fun navigate(target: Int) {
        generation++
        section = target
        rows = emptyList()
        loaded = false
        fetching = false
        message = 0
    }

    fun load(api: InnerServer, current: Session) {
        val target = section
        val ticket = ++generation
        fetching = true
        loaded = true
        message = 0
        thread {
            var result = emptyList<org.json.JSONObject>()
            val error = try {
                result = api.list(current, target)
                0
            } catch (e: HttpFailure) {
                if (e.status == 401) R.string.expired else R.string.failed
            } catch (_: IOException) {
                R.string.network
            } catch (_: Exception) {
                R.string.failed
            }
            handler.post {
                if (generation != ticket || session !== current) return@post
                fetching = false
                if (error == R.string.expired) {
                    store.clear()
                    session = null
                    navigate(R.string.chats)
                } else if (error == 0) rows = result
                message = error
                changed?.invoke()
            }
        }
    }

    // Only kept in RAM until the second step finishes or times out.
    var pending: ((String) -> Session)? = null
        private set
    private val timeout = Runnable {
        if (!busy && pending != null) {
            cancelOTP()
            changed?.invoke()
        }
    }

    fun cancelOTP() {
        handler.removeCallbacks(timeout)
        pending = null
        message = 0
    }

    fun request(retry: ((String) -> Session)? = null, action: () -> Session?) {
        if (busy) return
        busy = true
        message = 0
        changed?.invoke()
        thread {
            var result: Session? = null
            var warning = 0
            val error = try {
                result = action()
                val signedIn = result
                if (signedIn != null && remember) {
                    try { store.save(signedIn) } catch (_: Exception) {
                        store.clear()
                        warning = R.string.save_failed
                    }
                } else store.clear()
                0
            } catch (e: HttpFailure) {
                Feedback.failure(e.status, setup, e.feedback)
            } catch (_: IOException) {
                R.string.network
            } catch (_: Exception) {
                R.string.failed
            }
            handler.post {
                cancelOTP()
                if (error == R.string.otp_required || error == R.string.otp_invalid) {
                    pending = retry
                    handler.postDelayed(timeout, 120_000L)
                }
                if (error == 0) {
                    session = result
                    admitted = null
                    approvalScreen = false
                    gateMessage = 0
                    navigate(R.string.chats)
                    if (setup) warning = R.string.password_saved
                    setup = false
                    remember = false
                }
                busy = false
                message = if (error != 0) error else warning
                changed?.invoke()
            }
        }
    }
}

class MainActivity : Activity() {
    companion object {
        internal var sharingSession = java.lang.ref.WeakReference<Session>(null)
            private set
    }
    private val store by lazy { SessionStore(applicationContext) }
    private lateinit var state: LoginState
    private val api = InnerServer()
    private val deadline = Runnable { render() }
    private var conversation: ConversationView? = null
    private fun openConversation(current: Session, id: String?, devices: Boolean = false) {
        val screen = ConversationView(this, current.origin, current.token, id, devices,
            getSharedPreferences("interface", MODE_PRIVATE).getString("language", "") ?: "",
            onAlerts = if (state.admitted === current) ({ showAlertSettings(current) }) else null)
        conversation = screen
        screen.alertState = { NotificationService.badge(this, current) }
        NotificationService.chatView = java.lang.ref.WeakReference(screen)
        setContentView(screen)
    }

    private fun recoverPassword() {
        val origin = runCatching { serverOrigin(address.text.toString()) }.getOrElse {
            address.error = getString(R.string.address_error)
            address.requestFocus()
            return
        }
        state.address = origin
        state.login = login.text.toString()
        state.message = 0
        val language = getSharedPreferences("interface", MODE_PRIVATE).getString("language", "") ?: ""
        val screen = ConversationView(this, origin, null, null, false, language) { recovered ->
            if (!isDestroyed && state.session == null) {
                closeConversation()
                if (recovered != null) {
                    state.login = recovered
                    state.message = R.string.password_saved
                }
                render()
            }
        }
        conversation = screen
        setContentView(screen)
    }

    private fun closeConversation() {
        alertsDialog?.dismiss()
        val screen = conversation ?: return
        if (NotificationService.chatView.get() === screen) NotificationService.chatView.clear()
        conversation = null
        (screen.parent as? android.view.ViewGroup)?.removeView(screen)
        screen.finishPhoto(false)
        screen.closeMedia()
        screen.stopLoading()
        screen.destroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ConversationView.TAKE_PHOTO) {
            if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) conversation?.takePhoto()
            else conversation?.finishPhoto(false)
            return
        }
        if (requestCode == 102) {
            val requested = pendingAlerts
            pendingAlerts = null
            if (requested != null && requested === state.session && requested === state.admitted) {
                if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    enableAlerts(requested)
                } else refreshAlerts()
            }
            return
        }
        if (requestCode == ConversationView.MEDIA_REQUEST) {
            conversation?.onMediaPermissionResult(grantResults.isNotEmpty() &&
                grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED })
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ConversationView.TAKE_PHOTO) conversation?.finishPhoto(resultCode == RESULT_OK)
        if (requestCode == ConversationView.PICK_FILE) {
            conversation?.finishSelection(if (resultCode == RESULT_OK) data?.data else null)
        }
    }

    private fun preference(session: Session) = alertPreference(session)

    private var pendingAlerts: Session? = null
    private var alertsDialog: android.app.AlertDialog? = null
    private var alertsPanel: LinearLayout? = null

    private fun notificationsAllowed() =
        getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()

    private fun showAlertSettings(current: Session) {
        if (current !== state.session || current !== state.admitted || alertsDialog != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xff191a21.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        alertsPanel = panel
        renderAlerts(panel, current)
        alertsDialog = android.app.AlertDialog.Builder(this).setTitle(R.string.alert_settings)
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { alertsDialog = null; alertsPanel = null }.show()
    }

    private fun refreshAlerts() {
        conversation?.publishAlerts()
        val current = state.session ?: return
        if (current !== state.admitted) return
        alertsPanel?.let { renderAlerts(it, current) } ?: run {
            if (state.section == R.string.settings && conversation == null) render()
        }
    }

    private fun renderAlerts(panel: LinearLayout, current: Session) {
        panel.removeAllViews()
        val running = NotificationService.current === current
        val allowed = notificationsAllowed()
        feedback(R.string.alert_hint, panel)
        if (!allowed) feedback(R.string.notifications_denied, panel)
        else if (running) feedback(R.string.alerts_on, panel)
        if (running) {
            feedback(NotificationService.transport, panel)
            if (SessionStore(applicationContext).load()?.token != current.token)
                feedback(R.string.wake_remember, panel)
            feedback(if (WakeBinding.binding(this,current) != null) R.string.wake_bound else R.string.wake_direct, panel)
            val manager = getSystemService(android.app.NotificationManager::class.java)
            val channel = manager.getNotificationChannel("calls")
            if (channel != null && (channel.importance < android.app.NotificationManager.IMPORTANCE_HIGH || channel.sound == null)) {
                feedback(R.string.call_channel_hint, panel)
                action(R.string.call_channel, panel) {
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, "calls")) }
                        .onFailure { feedback(R.string.fullscreen_error, panel) }
                }
            }
            if (Build.VERSION.SDK_INT >= 28 && getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted)
                feedback(R.string.restricted_hint, panel)
            action(R.string.stop_alerts, panel) {
                getPreferences(MODE_PRIVATE).edit().remove(preference(current)).apply()
                NotificationService.stop(this)
                refreshAlerts()
            }
        } else if (allowed || Build.VERSION.SDK_INT >= 33) {
            action(R.string.start_alerts, panel) { enableAlerts(current) }
        }
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()) {
            feedback(R.string.fullscreen_hint, panel)
            action(R.string.fullscreen_calls, panel) {
                val settings = Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    android.net.Uri.parse("package:$packageName"))
                if (runCatching { startActivity(settings) }.isFailure) feedback(R.string.fullscreen_error, panel)
            }
        }
        action(R.string.system_alerts, panel) {
            val target = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            if (runCatching { startActivity(target) }.isFailure) {
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$packageName"))) }
            }
        }
    }

    private fun enableAlerts(session: Session) {
        if (state.session !== session || state.admitted !== session || !session.expires.isAfter(Instant.now())) return
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingAlerts = session
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 102)
            return
        }
        if (!notificationsAllowed()) return refreshAlerts()
        getPreferences(MODE_PRIVATE).edit().putBoolean(preference(session), true).apply()
        NotificationService.start(this, session)
        refreshAlerts()
    }

    private var contactLink: String? = null

    private fun receiveContact(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        contactLink = intent.dataString?.takeIf(::isContactLink)
        intent.data = null
        state.session?.let { deliverContact(it) }
    }

    private fun deliverContact(session: Session) {
        val link = contactLink ?: return
        if (state.admitted !== session || !session.expires.isAfter(Instant.now())) return
        contactLink = null
        if (!link.startsWith("innercircle://" + session.origin.removePrefix("https://") + "/contact/")) return
        if (conversation == null) openConversation(session, null)
        conversation?.offerContact(link)
    }

    private fun openAlert(intent: Intent) {
        if (intent.action != NotificationService.OPEN_CHAT) return
        val current = state.session ?: return
        if (current !== NotificationService.current || !current.expires.isAfter(Instant.now())) return
        val id = runCatching { java.util.UUID.fromString(intent.getStringExtra("chat")).toString() }.getOrNull() ?: return
        intent.action = null
        closeConversation()
        openConversation(current, id)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveContact(intent)
        openAlert(intent)
    }

    private lateinit var column: LinearLayout
    private lateinit var address: EditText
    private lateinit var login: EditText

    override fun attachBaseContext(base: android.content.Context) {
        val lang = base.getSharedPreferences("interface", MODE_PRIVATE).getString("language", "")
        if (lang.isNullOrEmpty()) super.attachBaseContext(base) else {
            val config = android.content.res.Configuration(base.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(lang))
            super.attachBaseContext(base.createConfigurationContext(config))
        }
    }

    private fun language() {
        val prefs = getSharedPreferences("interface", MODE_PRIVATE)
        val tags = listOf("", "en", "ru")
        android.app.AlertDialog.Builder(this).setTitle(R.string.language)
            .setSingleChoiceItems(arrayOf(getString(R.string.auto_language), "Eng", "Ru"),
                tags.indexOf(prefs.getString("language", ""))) { dialog, index ->
                prefs.edit().putString("language", tags[index]).apply()
                dialog.dismiss()
                recreate()
            }.show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cutoff = System.currentTimeMillis() - Duration.ofDays(1).toMillis()
        java.io.File(cacheDir, "captures").listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        state = lastNonConfigurationInstance as? LoginState ?: LoginState(store).apply {
            address = getPreferences(MODE_PRIVATE).getString("server", "") ?: ""
            session = NotificationService.current ?: store.load()
        }
        applyInnerWindowInsets()
        state.changed = ::render
        render()
        receiveContact(intent)
        openAlert(intent)
    }

    override fun onResume() {
        super.onResume()
        if (state.session?.expires?.isAfter(Instant.now()) == false) render()
        else {
            state.session?.takeIf { it === state.admitted }?.let { resumeAlerts(it) }
            refreshAlerts()
        }
    }

    private fun resumeAlerts(session: Session) {
        if (notificationsAllowed() && getPreferences(MODE_PRIVATE).getBoolean(preference(session), false))
            NotificationService.start(this, session)
    }

    @Deprecated("Framework Activity retention")
    override fun onRetainNonConfigurationInstance(): Any {
        if (state.session == null && ::address.isInitialized) {
            state.address = address.text.toString()
            state.login = login.text.toString()
        }
        return state
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        conversation?.leaveForPip()
    }

    override fun onPictureInPictureModeChanged(inPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(inPictureInPictureMode, newConfig)
        if (!inPictureInPictureMode) conversation?.pip?.exit()
    }

    override fun onDestroy() {
        closeConversation()
        state.changed = null
        state.handler.removeCallbacks(deadline)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float, target: LinearLayout = column): TextView = TextView(this).apply {
        text = value
        textSize = size
        target.addView(this)
    }

    private fun field(name: Int, type: Int, value: String): EditText {
        val caption = label(getString(name), 15f)
        return EditText(this).apply {
            id = View.generateViewId()
            caption.labelFor = id
            setSingleLine()
            inputType = type
            setText(value)
            isEnabled = !state.busy
            isSaveEnabled = false
            column.addView(this)
        }
    }

    private fun action(title: Int, target: LinearLayout = column, click: () -> Unit) {
        target.addView(Button(this).apply {
            setText(title)
            isAllCaps = false
            isEnabled = !state.busy
            setOnClickListener { click() }
        })
    }

    private fun navigate(section: Int) {
        state.navigate(section)
        render()
    }

    @Deprecated("Framework Activity back navigation")
    override fun onBackPressed() {
        if (conversation != null) {
            closeConversation()
            if (state.gateMessage == R.string.approval_required) {
                state.checkAccess(api, state.session ?: return, openPending = false)
            }
            navigate(R.string.chats)
        } else if (state.session != null && state.section != R.string.chats) navigate(R.string.chats)
        else super.onBackPressed()
    }

    private fun menu(current: Session) {
        val options = listOf(R.string.profile, R.string.calls, R.string.settings, R.string.devices, R.string.about, R.string.sign_out)
        val icons = listOf(R.drawable.ic_profile, R.drawable.ic_calls, R.drawable.ic_settings, R.drawable.ic_devices, R.drawable.ic_about, R.drawable.ic_logout)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dialog = android.app.AlertDialog.Builder(this).setTitle(R.string.menu).setView(panel).create()
        options.forEachIndexed { index, item ->
            panel.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                setText(item)
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                compoundDrawablePadding = dp(18)
                setCompoundDrawablesRelativeWithIntrinsicBounds(icons[index], 0, 0, 0)
                setOnClickListener {
                    dialog.dismiss()
                    if (item == R.string.sign_out) state.request { api.signOut(current); null }
                    else navigate(item)
                }
            })
        }
        dialog.show()
        dialog.window?.apply {
            setGravity(Gravity.START)
            setLayout(minOf(resources.displayMetrics.widthPixels, dp(320)), android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    private fun renderSection(current: Session) {
        column.gravity = Gravity.TOP
        column.setBackgroundColor(0xff191a21.toInt())
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        column.addView(header)
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_menu)
            contentDescription = getString(R.string.menu)
            setBackgroundColor(0)
            isEnabled = !state.busy
            setOnClickListener { menu(current) }
        }, dp(48), dp(48))
        header.addView(TextView(this).apply {
            setText(state.section)
            textSize = 24f
            setTextColor(0xffc4c6ff.toInt())
        })
        feedback(state.message)
        if (state.section != R.string.chats) action(R.string.chats) { navigate(R.string.chats) }
        when (state.section) {
            R.string.settings -> {
                action(R.string.language) { language() }
                val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                column.addView(panel)
                renderAlerts(panel, current)
            }
            R.string.about -> {
                label(getString(R.string.app_name), 20f)
                label(getString(R.string.client_version, BuildConfig.VERSION_NAME), 16f)
                label(current.origin, 16f)
            }
            else -> {
                if (state.section == R.string.chats) action(R.string.open_messenger) { openConversation(current, null) }
                if (state.section == R.string.devices) {
                    action(R.string.link_device) { openConversation(current, null, devices = true) }
                }
                if (!state.loaded) state.load(api, current)
                if (state.fetching) feedback(R.string.loading)
                else {
                    action(R.string.refresh) { state.load(api, current); render() }
                    if (state.rows.isEmpty() && state.message == 0) {
                        val empty = when (state.section) {
                            R.string.calls -> R.string.empty_calls
                            R.string.devices -> R.string.empty_devices
                            else -> R.string.empty_chats
                        }
                        feedback(empty)
                    }
                }
                for (row in state.rows) {
                    val peer = row.optString("peer")
                    val name = row.optString("name").ifBlank { peer }
                    val title = if (state.section == R.string.calls) peer else name
                    val subtitle = when (state.section) {
                        R.string.profile -> "@" + row.getString("login")
                        R.string.devices -> if (row.optBoolean("current")) getString(R.string.current_device) else ""
                        R.string.calls -> {
                            val direction = if (row.getBoolean("outgoing")) R.string.outgoing else R.string.incoming
                            val status = when (row.optString("status")) {
                                "answered" -> R.string.answered
                                "ringing" -> R.string.ringing
                                else -> R.string.missed
                            }
                            getString(direction) + " · " + getString(status)
                        }
                        else -> "@$peer"
                    }
                    val line = LinearLayout(this).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(10), 0, dp(10))
                    }
                    if (state.section == R.string.chats) {
                        line.isFocusable = true
                        line.setOnClickListener { openConversation(current, row.getString("id")) }
                    }
                    column.addView(line)
                    line.addView(TextView(this).apply {
                        text = title.take(1).uppercase()
                        gravity = Gravity.CENTER
                        textSize = 19f
                        setTextColor(0xffc4c6ff.toInt())
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(0xff383a57.toInt())
                        }
                    }, dp(46), dp(46))
                    val caption = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), 0, 0, 0)
                    }
                    line.addView(caption)
                    caption.addView(TextView(this).apply { text = title; textSize = 18f })
                    if (subtitle.isNotEmpty()) caption.addView(TextView(this).apply { text = subtitle; textSize = 14f })
                }
            }
        }
    }

    private fun feedback(message: Int, target: LinearLayout = column) {
        if (message == 0) return
        label(getString(message), 16f, target).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextColor(Feedback.category(message).color)
            setPadding(0, dp(8), 0, dp(8))
        }
    }

    private fun render() {
        state.handler.removeCallbacks(deadline)
        val session = state.session
        sharingSession = java.lang.ref.WeakReference(session?.takeIf { it === state.admitted })
        if (session != null) {
            val remaining = Duration.between(Instant.now(), session.expires).toMillis()
            if (remaining <= 0) {
                store.clear()
                state.session = null
                state.admitted = null
                state.navigate(R.string.chats)
                state.message = R.string.expired
            } else state.handler.postDelayed(deadline, remaining)
        }
        if (state.session == null && NotificationService.current != null) NotificationService.stop(this)
        if (conversation != null && state.session != null) return
        closeConversation()
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(24)
            setPadding(pad, pad, pad, pad)
            isFocusableInTouchMode = true
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
        val current = state.session
        if (current != null) {
            getPreferences(MODE_PRIVATE).edit().putString("server", current.origin).apply()
            if (state.admitted !== current) {
                if (state.approvalScreen) {
                    state.approvalScreen = false
                    openConversation(current, null)
                    return
                }
                if (state.gateMessage == 0) state.checkAccess(api, current)
                feedback(if (state.checking) R.string.loading else state.gateMessage)
                if (!state.checking) {
                    action(R.string.refresh) { state.checkAccess(api, current); render() }
                    action(R.string.sign_out) { state.request { api.signOut(current); null } }
                    if (state.message != 0) feedback(state.message)
                }
                return
            }
            resumeAlerts(current)
            deliverContact(current)
            if (conversation == null) renderSection(current)
            return
        }
        action(R.string.language) { language() }
        label(getString(R.string.title), 28f)
        label(getString(R.string.client_version, BuildConfig.VERSION_NAME), 14f).setPadding(0, 0, 0, dp(24))
        if (current == null) {
            address = field(R.string.server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, state.address)
            address.hint = "https://…"
            login = field(R.string.login, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, state.login)
            val retry = state.pending
            if (retry != null) {
                address.isEnabled = false
                login.isEnabled = false
                val otp = field(R.string.otp_label, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, "")
                feedback(if (state.busy) R.string.busy else state.message)
                action(R.string.sign_in) {
                    val value = otp.text.toString().trim()
                    otp.text.clear()
                    if (value.isBlank()) otp.error = getString(R.string.required)
                    else state.request(retry) { retry(value) }
                }
                action(android.R.string.cancel) { state.cancelOTP(); render() }
                if (!state.busy) otp.requestFocus()
                return
            }
            val password = field(R.string.password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, "")
            val secretType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            val confirmation = if (state.setup) field(R.string.confirm_password, secretType, "") else null
            val invitation = if (state.setup) field(R.string.invitation, secretType, "") else null
            if (state.setup) {
                feedback(R.string.password_rules)
            } else {
                column.addView(CheckBox(this).apply {
                    setText(R.string.remember)
                    isChecked = state.remember
                    isEnabled = !state.busy
                    setOnCheckedChangeListener { _, checked -> state.remember = checked }
                })
            }
            feedback(if (state.busy) R.string.busy else state.message)
            val lastInput = invitation ?: password
            lastInput.imeOptions = EditorInfo.IME_ACTION_GO
            val submit = Button(this).apply {
                setText(if (state.setup) R.string.save_password else R.string.sign_in)
                isEnabled = !state.busy
                setOnClickListener {
                    val origin = try { serverOrigin(address.text.toString()) } catch (_: Exception) {
                        address.error = getString(R.string.address_error)
                        address.requestFocus()
                        return@setOnClickListener
                    }
                    val user = login.text.toString().trim()
                    val secret = password.text.toString()
                    val missing = if (user.isEmpty()) login else if (secret.isEmpty()) password else null
                    if (missing != null) {
                        missing.error = getString(R.string.required)
                        missing.requestFocus()
                        return@setOnClickListener
                    }
                    val code = invitation?.text?.toString()?.trim()
                    if (confirmation != null && invitation != null && code != null) {
                        if (secret.codePointCount(0, secret.length) < 15 || secret.toByteArray().size > 72) {
                            password.error = getString(R.string.password_rules)
                            password.requestFocus()
                            return@setOnClickListener
                        }
                        if (secret != confirmation.text.toString()) {
                            confirmation.error = getString(R.string.mismatch)
                            confirmation.requestFocus()
                            return@setOnClickListener
                        }
                        if (runCatching { enrollmentCode(origin, code) }.isFailure) {
                            invitation.error = getString(R.string.invalid_invitation)
                            invitation.requestFocus()
                            return@setOnClickListener
                        }
                    }
                    state.address = origin
                    state.login = user
                    password.text.clear()
                    val remember = state.remember
                    val second: ((String) -> Session)? = if (code == null) {
                        { otp -> api.signIn(origin, user, secret, remember, otp) }
                    } else null
                    state.request(second) {
                        if (code == null) api.signIn(origin, user, secret, remember)
                        else {
                            api.setup(origin, user, secret, code)
                            null
                        }
                    }
                }
                column.addView(this)
            }
            lastInput.setOnEditorActionListener { _, action, _ ->
                action == EditorInfo.IME_ACTION_GO && submit.isEnabled && submit.performClick()
            }
            if (!state.setup) action(R.string.forgot_password) { recoverPassword() }
            action(if (state.setup) R.string.sign_in else R.string.first_login) {
                state.address = address.text.toString()
                state.login = login.text.toString()
                state.message = 0
                state.setup = !state.setup
                state.remember = false
                render()
            }
            if (state.message == R.string.password_saved) password.requestFocus()
        }
    }
}
