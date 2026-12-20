package store.v4rs.innercircle

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class CallAudioTest {
    @Test fun communicationRoutes() {
        assertEquals("phone", audioKind(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertEquals("speaker", audioKind(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals("bluetooth", audioKind(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertEquals("bluetooth", audioKind(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertEquals("system", audioKind(AudioDeviceInfo.TYPE_WIRED_HEADSET))
    }
}
