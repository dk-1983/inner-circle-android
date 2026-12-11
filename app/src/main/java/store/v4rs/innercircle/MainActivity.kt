package store.v4rs.innercircle

import android.app.Activity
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

// Keep an in-flight request and its result across configuration changes.
private class LoginState {
    var address = ""
    var login = ""
    var session: Session? = null
    var busy = false
    var message = 0
    var changed: (() -> Unit)? = null
    val handler = Handler(Looper.getMainLooper())

    fun request(action: () -> Session?) {
        if (busy) return
        busy = true
        message = 0
        changed?.invoke()
        thread {
            var result: Session? = null
            val error = try {
                result = action()
                0
            } catch (e: HttpFailure) {
                when (e.status) {
                    400 -> R.string.format_error
                    401 -> R.string.invalid
                    403 -> R.string.origin_error
                    429 -> R.string.rate
                    else -> R.string.failed
                }
            } catch (_: IOException) {
                R.string.network
            } catch (_: Exception) {
                R.string.failed
            }
            handler.post {
                if (error == 0) session = result
                busy = false
                message = error
                changed?.invoke()
            }
        }
    }
}

class MainActivity : Activity() {
    private lateinit var state: LoginState
    private val api = InnerServer()
    private val deadline = Runnable { render() }
    private lateinit var column: LinearLayout
    private lateinit var address: EditText
    private lateinit var login: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = lastNonConfigurationInstance as? LoginState ?: LoginState().apply {
            address = getPreferences(MODE_PRIVATE).getString("server", "") ?: ""
        }
        state.changed = ::render
        render()
    }

    override fun onResume() {
        super.onResume()
        if (state.session?.expires?.isAfter(Instant.now()) == false) render()
    }

    @Deprecated("Framework Activity retention")
    override fun onRetainNonConfigurationInstance(): Any {
        if (state.session == null && ::address.isInitialized) {
            state.address = address.text.toString()
            state.login = login.text.toString()
        }
        return state
    }

    override fun onDestroy() {
        state.changed = null
        state.handler.removeCallbacks(deadline)
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float): TextView = TextView(this).apply {
        text = value
        textSize = size
        column.addView(this)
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

    private fun render() {
        state.handler.removeCallbacks(deadline)
        val session = state.session
        if (session != null) {
            val remaining = Duration.between(Instant.now(), session.expires).toMillis()
            if (remaining <= 0) {
                state.session = null
                state.message = R.string.expired
            } else state.handler.postDelayed(deadline, remaining)
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(24)
            setPadding(pad, pad, pad, pad)
            isFocusableInTouchMode = true
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
        val current = state.session
        label(getString(if (current == null) R.string.title else R.string.connected), 28f)
        label(getString(R.string.client_version, BuildConfig.VERSION_NAME), 14f).setPadding(0, 0, 0, dp(24))
        if (current == null) {
            address = field(R.string.server, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, state.address)
            address.hint = "https://…"
            login = field(R.string.login, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, state.login)
            val password = field(R.string.password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, "")
            password.imeOptions = EditorInfo.IME_ACTION_GO
            val submit = Button(this).apply {
                setText(R.string.sign_in)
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
                    state.address = origin
                    state.login = user
                    password.text.clear()
                    state.request { api.signIn(origin, user, secret) }
                }
                column.addView(this)
            }
            password.setOnEditorActionListener { _, action, _ ->
                action == EditorInfo.IME_ACTION_GO && submit.isEnabled && submit.performClick()
            }
        } else {
            getPreferences(MODE_PRIVATE).edit().putString("server", current.origin).apply()
            label(current.login, 22f)
            label(current.origin, 16f)
            column.addView(Button(this).apply {
                setText(R.string.sign_out)
                isEnabled = !state.busy
                setOnClickListener { state.request { api.signOut(current); null } }
            })
        }
        val message = if (state.busy) R.string.busy else state.message
        if (message != 0) label(getString(message), 16f).accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
}
