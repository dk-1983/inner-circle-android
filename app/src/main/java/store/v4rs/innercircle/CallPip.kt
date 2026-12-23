package store.v4rs.innercircle

import android.app.Activity
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import android.util.Rational
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.ImageView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

// Only the remote video is painted into this opaque surface.
internal class CallPip(private val activity: Activity, private val web: WebView) {
    private var ready = false
    private var surface: ImageView? = null
    private val pull = Runnable { frame() }

    fun attach(origin: String, allowed: () -> Boolean) {
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) ||
            !origin.startsWith("https://") ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(web, "InnerPip", setOf(origin)) { _, msg, source, main, _ ->
            if (!main || source.toString().trimEnd('/') != origin) return@addWebMessageListener
            if (msg.data == "on" && allowed()) ready = true else reset()
        }
    }

    fun leave() {
        if (!ready || surface != null || !web.isShown || activity.isFinishing ||
            activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
        val image = ImageView(activity).apply {
            setBackgroundColor(Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            isClickable = true
        }
        surface = image
        activity.addContentView(image, ViewGroup.LayoutParams(-1, -1))
        val entered = runCatching {
            activity.enterPictureInPictureMode(PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9)).build())
        }.getOrDefault(false)
        if (entered) image.post(pull) else exit()
    }

    private fun frame() {
        val image = surface ?: return
        if (!ready || activity.isDestroyed || activity.isFinishing) return
        web.evaluateJavascript("window.innerPipFrame?.()") { raw ->
            if (image !== surface || !ready || activity.isDestroyed) return@evaluateJavascript
            val bitmap = runCatching {
                val data = raw.trim('"')
                require(data.length in 4..524288)
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
                require(info.outWidth in 1..480 && info.outHeight in 1..480)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
            image.setImageBitmap(bitmap)
            image.postDelayed(pull, 80)
        }
    }

    fun exit() {
        val image = surface ?: return
        surface = null
        image.removeCallbacks(pull)
        image.setImageDrawable(null)
        (image.parent as? ViewGroup)?.removeView(image)
    }

    fun reset() {
        ready = false
        if (surface != null && activity.isInPictureInPictureMode && !activity.isFinishing) {
            surface?.removeCallbacks(pull)
            surface?.setImageDrawable(null)
            activity.moveTaskToBack(true)
        } else exit()
    }
}
