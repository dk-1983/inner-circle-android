package store.v4rs.innercircle

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.roundToInt

internal class CallPanel(context: Context, answer: () -> Unit, end: () -> Unit) : ScrollView(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun circle(tone: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(tone)
    }
    private fun label(size: Float) = TextView(context).apply {
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }

    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(18), dp(44), dp(18), dp(46))
    }
    private val halo = View(context).apply { background = circle(0x32b9bfff) }
    private val pulse = ValueAnimator.ofFloat(0.82f, 1f).apply {
        duration = 1250
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        addUpdateListener {
            val scale = it.animatedValue as Float
            halo.scaleX = scale
            halo.scaleY = scale
        }
    }
    private val timer = Chronometer(context).apply {
        textSize = 24f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        visibility = GONE
    }
    val status = label(18f).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(0, dp(12), 0, dp(10))
    }
    val progress = ProgressBar(context).apply {
        indeterminateTintList = ColorStateList.valueOf(0xffc4c6ff.toInt())
        visibility = GONE
    }
    private val actions = LinearLayout(context).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL }
    private val rejectTitle = label(15f)
    val decline = control(R.string.call_decline, 0xffff8290.toInt(), rejectTitle, true, end)
    val accept = control(R.string.call_answer, 0xff70e4ad.toInt(), label(15f), false, answer)

    private fun control(title: Int, tone: Int, caption: TextView, down: Boolean, action: () -> Unit) =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true
            contentDescription = context.getString(title)
            setOnClickListener { action() }
            val icon = ImageView(context).apply {
                background = RippleDrawable(ColorStateList.valueOf(0x55ffffff), circle(tone), null)
                setImageResource(R.drawable.ic_calls)
                setColorFilter(0xff1e2035.toInt())
                rotation = if (down) 135f else 0f
                setPadding(dp(18), dp(18), dp(18), dp(18))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            icon.isDuplicateParentStateEnabled = true
            addView(icon, dp(70), dp(70))
            caption.setPadding(dp(4), dp(12), dp(4), 0)
            caption.setText(title)
            caption.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(caption, -1, -2)
        }

    private fun roundControl(icon: Int) = Button(context).apply {
        background = null
        isAllCaps = false
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        setTextColor(Color.WHITE)
        textSize = 14f
        setPadding(dp(3), dp(6), dp(3), dp(6))
        compoundDrawablePadding = dp(6)
        setIcon(icon)
    }

    private fun Button.setIcon(icon: Int) {
        val glyph = android.graphics.drawable.InsetDrawable(context.getDrawable(icon), dp(14))
        val face = android.graphics.drawable.LayerDrawable(arrayOf(circle(0xff424966.toInt()), glyph))
        val ripple = RippleDrawable(ColorStateList.valueOf(0x55ffffff), face, circle(Color.WHITE))
        ripple.setBounds(0, 0, dp(54), dp(54))
        setCompoundDrawables(null, ripple, null, null)
    }

    val chats = roundControl(R.drawable.ic_call_chats).apply {
        setText(R.string.chats)
        isAllCaps = false
        visibility = GONE
    }
    private val mic = roundControl(R.drawable.ic_call_mic)
    private val output = roundControl(R.drawable.ic_call_output)
    private val media = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        visibility = GONE
        for (button in listOf(mic, output)) {
            button.isAllCaps = false
            addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }
    private val routes = linkedMapOf("phone" to R.string.call_phone,
        "speaker" to R.string.call_speaker, "bluetooth" to R.string.call_bluetooth)
    private var menu: PopupMenu? = null
    private var available = emptySet<String>()
    private var current = ""

    fun showMedia(enabled: Boolean, devices: Set<String>, route: String, send: (String) -> Unit) {
        media.visibility = VISIBLE
        if (mic.tag != enabled) {
            mic.setIcon(if (enabled) R.drawable.ic_call_mic else R.drawable.ic_call_muted)
            mic.tag = enabled
        }
        mic.setText(if (enabled) R.string.call_mic_on else R.string.call_mic_off)
        mic.setOnClickListener { send(if (enabled) "mute" else "unmute") }
        if (devices != available || route != current) menu?.dismiss()
        available = devices
        current = route
        output.setText(routes[route] ?: R.string.call_system)
        output.isEnabled = devices.any { it in routes }
        output.setOnClickListener {
            val popup = PopupMenu(context, output)
            menu = popup
            for ((key, title) in routes) {
                popup.menu.add(title).apply {
                    isEnabled = key in available
                    isCheckable = true
                    isChecked = key == current
                    setOnMenuItemClickListener { send(key); true }
                }
            }
            popup.setOnDismissListener { menu = null }
            popup.show()
        }
    }

    private fun space() = body.addView(Space(context), LinearLayout.LayoutParams(1, dp(24), 1f))
    private fun backdrop(top: Int) {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(top, 0xff232637.toInt(), 0xff191a21.toInt()))
    }

    init {
        isFillViewport = true
        isClickable = true
        backdrop(0xff414874.toInt())
        body.addView(label(24f).apply { text = context.getString(R.string.app_name) })
        space()
        body.addView(FrameLayout(context).apply {
            addView(halo, dp(164), dp(164))
            addView(View(context).apply { background = circle(0x38b9bfff) },
                FrameLayout.LayoutParams(dp(130),dp(130), Gravity.CENTER))
            addView(ImageView(context).apply {
                background = circle(0xffb9bfff.toInt())
                setImageResource(R.drawable.ic_brand)
            }, FrameLayout.LayoutParams(dp(102),dp(102), Gravity.CENTER))
        })
        body.addView(status)
        body.addView(progress, dp(30), dp(30))
        body.addView(timer)
        space()
        body.addView(chats)
        body.addView(media, -1, -2)
        for (button in listOf(decline, accept))
            actions.addView(button, LinearLayout.LayoutParams(dp(148),-2,1f))
        body.addView(actions, minOf(dp(332), resources.displayMetrics.widthPixels - dp(36)), -2)
        addView(body)
    }

    fun stopRinging() {
        menu?.dismiss()
        chats.visibility = GONE
        media.visibility = GONE
        pulse.cancel()
        accept.visibility = GONE
        rejectTitle.setText(R.string.call_end)
        decline.contentDescription = rejectTitle.text
    }

    fun hideAfterUnlock() {
        menu?.dismiss()
        timer.stop()
        visibility = GONE
    }

    fun connected() {
        chats.visibility = VISIBLE
        backdrop(0xff254753.toInt())
        timer.visibility = VISIBLE
        timer.base = SystemClock.elapsedRealtime()
        timer.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (accept.visibility == VISIBLE && ValueAnimator.areAnimatorsEnabled()) pulse.start()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        menu?.dismiss()
        timer.stop()
        super.onDetachedFromWindow()
    }
}
