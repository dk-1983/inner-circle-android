package store.v4rs.innercircle

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal fun audioKind(type: Int) = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "phone"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "bluetooth"
    else -> "system"
}

@Suppress("DEPRECATION")
internal class CallAudio(context: Context) {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)!!
    private var call: UUID? = null
    private var previousMode = AudioManager.MODE_NORMAL
    private var previousSpeaker = false
    private var sco = false

    fun attach(view: WebView, origin: String, allowed: () -> Boolean) {
        if (!origin.startsWith("https://") || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(view, "InnerAudio", setOf(origin)) { web, msg, source, main, reply ->
            if (!main || source.toString().trimEnd('/') != origin) return@addWebMessageListener
            val body = runCatching { JSONObject(msg.data.orEmpty()) }.getOrNull() ?: return@addWebMessageListener
            val result = runCatching {
                val id = UUID.fromString(body.getString("call"))
                val command = body.getString("route")
                if (command == "stop") {
                    if (call == id) release()
                    JSONObject()
                } else {
                    check(web.isAttachedToWindow && allowed())
                    if (command == "start" && call == null) {
                        previousMode = audio.mode
                        previousSpeaker = audio.isSpeakerphoneOn
                        audio.mode = AudioManager.MODE_IN_COMMUNICATION
                        call = id
                    }
                    check(call == id)
                    state(command)
                }
            }.getOrElse { JSONObject().put("error",true) }
            reply.postMessage(result.put("request",body.optString("request")).toString())
        }
    }

    private fun state(command: String): JSONObject {
        val devices = if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices
            else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val choices = devices.map { audioKind(it.type) }.toSet() + "system"
        if (command != "start" && command != "status") {
            require(command in choices)
            if (Build.VERSION.SDK_INT >= 31) {
                if (command == "system") audio.clearCommunicationDevice()
                else check(audio.setCommunicationDevice(devices.first { audioKind(it.type) == command }))
            } else {
                if (sco && command != "bluetooth") stopSco()
                audio.isSpeakerphoneOn = if (command == "system") previousSpeaker else command == "speaker"
                if (command == "bluetooth" && !sco) {
                    audio.startBluetoothSco()
                    sco = true
                    audio.isBluetoothScoOn = true
                }
            }
        }
        val current = if (Build.VERSION.SDK_INT >= 31) audio.communicationDevice?.let { audioKind(it.type) } ?: "system"
            else when {
                audio.isSpeakerphoneOn -> "speaker"
                audio.isBluetoothScoOn && "bluetooth" in choices -> "bluetooth"
                audio.isWiredHeadsetOn || "phone" !in choices -> "system"
                else -> "phone"
            }
        return JSONObject().put("available",JSONArray(choices)).put("current",current)
    }

    private fun stopSco() {
        sco = false
        audio.stopBluetoothSco()
        audio.isBluetoothScoOn = false
    }

    fun release() {
        if (call == null) return
        call = null
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            else {
                if (sco) stopSco()
                audio.isSpeakerphoneOn = previousSpeaker
            }
        }
        runCatching { if (audio.mode == AudioManager.MODE_IN_COMMUNICATION) audio.mode = previousMode }
    }
}
