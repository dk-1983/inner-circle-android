#!/usr/bin/env bash
# Only run in an isolated CI checkout and disposable emulator.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]]
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
image='system-images;android-33;google_apis;x86_64'
sudo chown "$USER" /dev/kvm
sdkmanager "$image" "emulator" >/dev/null
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd --name pushcheck -k "$image" --force >/dev/null
emulator -list-avds | grep -Fx pushcheck
adb start-server
emulator -avd pushcheck -memory 4096 -port 5554 -accel on -no-window -no-audio -no-snapshot -gpu swiftshader_indirect -no-metrics -no-boot-anim >"$RUNNER_TEMP/emulator.log" 2>&1 &
emu=$!
trap 'if (( $? )); then adb devices; tail -40 "$RUNNER_TEMP/emulator.log"; fi; kill "$emu" || true' EXIT
sleep 5
kill -0 "$emu"
export ANDROID_SERIAL=emulator-5554
# Local test CA only in the temporary debug source set. Never uploaded.
dir=app/src/debug
mkdir -p "$dir"/{res/raw,res/xml,java}
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=localhost' -addext "subjectAltName=DNS:localhost" -keyout "$RUNNER_TEMP/key.pem" -out "$dir/res/raw/localca.pem" 2>/dev/null
cat > "$dir/res/xml/test_network.xml" <<'XML'
<network-security-config><domain-config><domain>localhost</domain><trust-anchors><certificates src="@raw/localca"/></trust-anchors></domain-config></network-security-config>
XML
cat > "$dir/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:networkSecurityConfig="@xml/test_network"><receiver android:name=".ProcessLoss" android:exported="true"/><activity android:name=".Fixture" android:exported="true"/></application></manifest>
XML
cat > "$dir/java/Fixture.kt" <<'KT'
package store.v4rs.innercircle
class ProcessLoss : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 500)
    }
}
class Fixture : android.app.Activity() {
    override fun onResume() {
        super.onResume()
        if (intent.action == "fixture.ANSWER") {
            val call = NotificationService.ringing.values.single()
            startActivity(android.content.Intent(this, CallActivity::class.java).apply {
                action = "answer"
                data = android.net.Uri.fromParts("inner-call", call.id, null)
                putExtra("instance", NotificationService.instance)
            })
            finish()
            return
        }
        val s = Session("https://localhost:18443","test","dummy",java.time.Instant.now().plusSeconds(600))
        SessionStore(this).save(s)
        getSharedPreferences("MainActivity",MODE_PRIVATE).edit().putBoolean(alertPreference(s),true).commit()
        check(rememberedAlerts(this)?.login == s.login)
        NotificationService.start(this,s)
        window.decorView.postDelayed({finishAndRemoveTask()},1500)
    }
}
KT
./gradlew --no-daemon assembleDebug
timeout 180 bash -c 'until adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; do sleep 2; done'
adb shell input keyevent 82
adb shell settings put global stay_on_while_plugged_in 0
adb reverse tcp:18443 tcp:18443
adb install -g app/build/outputs/apk/debug/app-debug.apk
python3 tools/locked-push.py
