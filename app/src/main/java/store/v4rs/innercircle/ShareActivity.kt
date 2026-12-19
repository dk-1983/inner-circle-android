package store.v4rs.innercircle

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.format.Formatter
import android.view.*
import android.widget.*
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class ShareActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var root: FrameLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var retry: Button
    private lateinit var cancel: Button
    private lateinit var session: Session
    private lateinit var content: SharedContent
    private var browser: ConversationView? = null
    private var dest = ""
    private var caption = ""
    private var confirmed = 0
    private var streamIndex = -1
    @Volatile private var input: InputStream? = null
    private var position = 0L
    private var busy = false
    private var port: JavaScriptReplyProxy? = null
    private var reading = false
    private val timeout = Runnable {
        failure(R.string.share_timeout)
        releaseTransfer()
    }
    private val count get() = content.items.size.coerceAtLeast(1)
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun title(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.WHITE)
        setPadding(0, dp(8), 0, dp(8))
        body.addView(this, -1, -2)
    }
    private fun button(label: Int, click: () -> Unit) = Button(this).apply {
        setText(label)
        isAllCaps = false
        setOnClickListener { click() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        root = FrameLayout(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xff191a21.toInt())
            setPadding(dp(20),dp(40),dp(20),dp(36))
        }
        root.addView(column)
        setContentView(root)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1,0,1f))
        status = TextView(this).apply {
            textSize = 16f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(8))
        }
        bar = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(0xffb9bfff.toInt())
            indeterminateTintList = progressTintList
        }
        column.addView(status)
        column.addView(bar)
        retry = button(R.string.share_retry) { resumeSending() }.apply { visibility = View.GONE }
        cancel = button(android.R.string.cancel) { releaseTransfer(); finish() }
        column.addView(retry)
        column.addView(cancel)
        title(getString(R.string.share_choose),24f).setTextColor(0xffc4c6ff.toInt())
        if (savedInstanceState != null || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            failure(R.string.share_restart)
            return
        }
        notice(R.string.share_loading)
        arm()
        val running = MainActivity.sharingSession.get() ?: NotificationService.current
        worker.execute {
            try {
                val current = running ?: SessionStore(applicationContext).load()
                if (current == null || !current.expires.isAfter(Instant.now())) {
                    runOnUiThread { failure(R.string.share_login) }
                    return@execute
                }
                val data = runCatching { SharedContent.receive(applicationContext,intent) }.getOrNull()
                if (data == null) {
                    runOnUiThread { failure(R.string.share_invalid) }
                    return@execute
                }
                val api = InnerServer()
                if (api.requiresApproval(current)) {
                    runOnUiThread { failure(R.string.share_login) }
                    return@execute
                }
                val chats = api.list(current,R.string.chats).filter {
                    it.isNull("requestState") || it.optString("requestState").isBlank()
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed || worker.isShutdown) return@runOnUiThread
                    status.removeCallbacks(timeout)
                    session = current
                    content = data
                    recipients(chats)
                }
            } catch (e: Exception) {
                runOnUiThread { failure(if (e is HttpFailure && e.status in listOf(401,403)) R.string.share_login else R.string.network) }
            }
        }
    }

    private fun recipients(chats: List<JSONObject>) {
        bar.visibility = View.GONE
        status.text = ""
        title("@${session.login} · ${session.origin}",15f)
        if (chats.isEmpty()) return failure(R.string.empty_chats)
        for (chat in chats) {
            val peer = chat.optString("peer")
            val name = chat.optString("name").ifBlank { peer }
            val id = runCatching { UUID.fromString(chat.getString("id")).toString() }.getOrNull() ?: continue
            body.addView(Button(this).apply {
                text = "$name  ·  @$peer"
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(0xffc4c6ff.toInt())
                setOnClickListener { preview(id, text.toString()) }
            }, -1,-2)
        }
    }

    private fun preview(id: String, name: String) {
        body.removeAllViews()
        title(name,22f).setTextColor(0xffc4c6ff.toInt())
        title(session.origin,14f)
        content.items.forEach {
            title(it.name + " · " + Formatter.formatFileSize(this,it.size),16f)
        }
        val text = EditText(this).apply {
            hint = getString(R.string.share_caption)
            filters = arrayOf(android.text.InputFilter.LengthFilter(4000))
            setText(content.text)
        }
        body.addView(text,-1,-2)
        status.text = ""
        val submit = Button(this).apply { setText(R.string.share_send); isAllCaps = false }
        body.addView(submit,-1,-2)
        submit.setOnClickListener {
            if (!busy && (content.items.isNotEmpty() || text.text.isNotBlank())) {
                submit.visibility = View.GONE
                text.isEnabled = false
                caption = text.text.toString()
                dest = id
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(text.windowToken,0)
                resumeSending()
            }
        }
    }

    private fun notice(code: Int, percent: Int? = null) {
        status.setTextColor(Feedback.category(code).color)
        val file = if (::content.isInitialized) content.items.getOrNull(confirmed) else null
        val prefix = if (file != null && code != R.string.share_loading)
            file.name.take(36) + (if (file.name.length > 36) "…" else "") + "\n" else ""
        status.text = prefix + when (code) {
            R.string.share_upload -> getString(code,confirmed+1,count,percent)
            R.string.share_read -> getString(code,confirmed+1,count,percent)
            R.string.share_confirm -> getString(code,confirmed+1,count)
            else -> getString(code)
        }
        bar.contentDescription = status.text
        bar.visibility = View.VISIBLE
        bar.isIndeterminate = percent == null
        if (percent != null) bar.progress = percent
    }

    private fun resumeSending() {
        if (busy) return
        if (!session.expires.isAfter(Instant.now())) return failure(R.string.share_login)
        busy = true
        retry.visibility = View.GONE
        notice(R.string.share_loading)
        arm()
        val previous = port
        if (previous != null) previous.postMessage("retry") else {
            val view = ConversationView(this,session.origin,session.token,null,false,
                getSharedPreferences("interface", MODE_PRIVATE).getString("language","") ?: "",
                shareSetup = ::attach)
            browser = view
            view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            view.isFocusable = false
            root.addView(view,0,FrameLayout.LayoutParams(1,1))
        }
    }

    private fun arm() {
        status.removeCallbacks(timeout)
        status.postDelayed(timeout,120000)
    }

    private fun failure(code: Int, allowRetry: Boolean = false) {
        if (isFinishing || isDestroyed || worker.isShutdown) return
        busy = false
        status.removeCallbacks(timeout)
        bar.visibility = View.GONE
        status.setTextColor(Feedback.category(code).color)
        status.text = getString(code) + if (confirmed > 0) " " + getString(R.string.share_sent,confirmed,count) else ""
        if (allowRetry && !reading) retry.visibility = View.VISIBLE
        else if (reading) releaseTransfer()
    }

    private fun attach(view: ConversationView) {
        WebViewCompat.addWebMessageListener(view,"InnerShare",setOf(session.origin)) { web,msg,origin,main,reply ->
            if (!main || web !== browser || origin.toString().trimEnd('/') != session.origin ||
                !busy || isFinishing || isDestroyed || msg.type != androidx.webkit.WebMessageCompat.TYPE_STRING)
                return@addWebMessageListener
            val action = msg.data ?: return@addWebMessageListener
            arm()
            when (action) {
                "init" -> if (port == null) {
                    port = reply
                    if (content.items.isNotEmpty()) notice(if (content.items.first().size <= 4_000_000) R.string.share_read else R.string.share_upload, 0)
                    val files = JSONArray()
                    for (item in content.items) files.put(JSONObject().put("name",item.name).put("type",item.mime).put("size",item.size))
                    reply.postMessage(JSONObject().put("chat",dest).put("files",files).put("text",caption).toString())
                }
                "key" -> failure(R.string.share_key)
                "session" -> failure(R.string.share_login)
                "rejected" -> failure(R.string.share_rejected)
                "failed" -> failure(R.string.share_failed,true)
                "confirm" -> notice(R.string.share_confirm)
                "done" -> if (confirmed == count) {
                    busy = false
                    status.removeCallbacks(timeout)
                    bar.visibility = View.GONE
                    status.setTextColor(Feedback.SUCCESS.color)
                    status.text = getString(R.string.share_sent,count,count)
                    cancel.setText(android.R.string.ok)
                }
                "sent:$confirmed" -> if (confirmed < count) {
                    confirmed++
                    content.items.getOrNull(confirmed)?.let {
                        notice(if (it.size <= 4_000_000) R.string.share_read else R.string.share_upload, 0)
                    }
                }
                else -> {
                    val fields = action.split(':')
                    if (fields.getOrNull(1)?.toIntOrNull() != confirmed) return@addWebMessageListener
                    val file = content.items.getOrNull(confirmed) ?: return@addWebMessageListener
                    val offset = fields.getOrNull(2)?.toLongOrNull() ?: return@addWebMessageListener
                    if (offset !in 0L..file.size) return@addWebMessageListener
                    if (fields[0] == "uploaded") notice(R.string.share_upload,(100L*offset/file.size).toInt())
                    if (fields[0] == "read" && !reading) {
                        val length = fields.getOrNull(3)?.toIntOrNull() ?: return@addWebMessageListener
                        read(file,offset,length,reply)
                    }
                }
            }
        }
    }

    private fun read(file: SharedItem, offset: Long, length: Int, reply: JavaScriptReplyProxy) {
        reading = true
        val index = confirmed
        worker.execute {
            val data = runCatching {
                if (offset == 0L) {
                    input?.close()
                    input = requireNotNull(contentResolver.openInputStream(file.uri))
                    if (worker.isShutdown) { input?.close(); error("Cancelled") }
                    streamIndex = index
                    position = 0L
                }
                require(streamIndex == index && offset == position)
                val bytes = readBlock(requireNotNull(input),file.size-offset,length)
                position += bytes.size
                if (position == file.size) { input?.close(); input = null }
                android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)
            }.getOrDefault("error")
            runOnUiThread {
                reading = false
                if (isFinishing || isDestroyed || !busy) return@runOnUiThread
                if (data != "error" && file.size <= 4_000_000) notice(R.string.share_read,(100L*position/file.size).toInt())
                reply.postMessage(data)
            }
        }
    }

    override fun onDestroy() {
        releaseTransfer()
        super.onDestroy()
    }

    private fun releaseTransfer() {
        busy = false
        status.removeCallbacks(timeout)
        if (worker.isShutdown) return
        worker.shutdownNow()
        thread { runCatching { input?.close() } }
        browser?.let { root.removeView(it); it.stopLoading(); it.destroy() }
        browser = null
        port = null
    }
}
