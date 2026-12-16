package store.v4rs.innercircle

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal object MobileProof {
    private fun encode(data: ByteArray) = Base64.encodeToString(data, Base64.NO_WRAP)
    internal fun challenge(origin: String, challenge: String): ByteArray {
        require(origin.startsWith("https://") && challenge.matches(Regex("[A-Za-z0-9+/]{43}=")))
        return MessageDigest.getInstance("SHA-256")
            .digest("Inner Circle mobile v1\n$origin\n$challenge".toByteArray())
    }

    private fun prove(nonce: ByteArray): String {
        val alias = "inner.attest." + UUID.randomUUID()
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).setAttestationChallenge(nonce).build())
            val key = generator.generateKeyPair()
            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(nonce)
                sign()
            }
            val chain = JSONArray()
            store.getCertificateChain(alias).forEach { chain.put(encode(it.encoded)) }
            return JSONObject().put("platform","android").put("chain",chain)
                .put("signature",encode(signature)).toString()
        } finally {
            store.deleteEntry(alias)
        }
    }

    fun attach(view: WebView, origin: String) {
        if (!origin.startsWith("https://") ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val busy = AtomicBoolean()
        WebViewCompat.addWebMessageListener(view, "InnerMobile", setOf(origin)) { web, msg, source, main, reply ->
            if (!main || source.toString().trimEnd('/') != origin) return@addWebMessageListener
            val nonce = runCatching { challenge(origin, msg.data.orEmpty()) }.getOrNull()
            if (nonce == null || !busy.compareAndSet(false,true)) {
                reply.postMessage("{}")
                return@addWebMessageListener
            }
            thread {
                val proof = runCatching { prove(nonce) }.getOrDefault("{}")
                busy.set(false)
                web.post { if (web.isAttachedToWindow) reply.postMessage(proof) }
            }
        }
    }
}
