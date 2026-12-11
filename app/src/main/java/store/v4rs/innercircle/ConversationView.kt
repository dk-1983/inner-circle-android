package store.v4rs.innercircle

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.URI
import java.util.UUID

/** Uses the selected server's web client for device keys and encrypted conversations. */
@SuppressLint("SetJavaScriptEnabled")
internal class ConversationView(context: Context, session: Session, requestedChat: String?, language: String) : WebView(context) {
    init {
        val origin = session.origin
        val id = requestedChat?.let { UUID.fromString(it).toString() }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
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
            location.replace('/');
            </script>"""
        loadDataWithBaseURL("$origin/", bootstrap, "text/html", "UTF-8", null)
    }
}
