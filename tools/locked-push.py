"""Transient HTTPS fixture for an isolated CI emulator, without Firebase."""
import datetime, hashlib, http.server, json, os, ssl, subprocess, threading, time

pkg = "store.v4rs.innercircle.debug"
chat = "00000000-0000-4000-8000-000000000010"
call = "00000000-0000-4000-8000-000000000011"
events = []
connected = threading.Event()
delivered = threading.Event()
viewports = []

class Server(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass
    def do_GET(self):
        if self.path == "/":
            # Simulate the decrypted offer, retaining the actual Activity and WebView.
            body = b"""<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
              <body style="background:#cc33cc"><button>Call</button><script>
              let panel = 'call';
              window.innerAndroidCall = (chat,id,action) => {
                if (action === 'switchScreen') panel = panel === 'call' ? 'chat' : 'call';
                fetch('/viewport', {method:'POST', body:JSON.stringify({
                  panel, width:innerWidth, screen:screen.width, scale:visualViewport.scale
                })});
                return action === 'switchScreen' ? true : 'connected';
              };
              </script></body>"""
            self.send_response(200)
            self.send_header("Content-Type","text/html")
            self.end_headers()
            self.wfile.write(body)
            return
        if self.path.endswith("/session"):
            data = {}
        elif self.path.endswith("/events"):
            connected.set()
            time.sleep(.4)
            data = events
        elif self.path.endswith("/inbox"):
            data = [] if not events or delivered.is_set() else [{"chat": chat, "sequence":"1","envelope":{"ciphertext":"YQ=="}}]
        else:
            return self.send_error(404)
        body = json.dumps(data).encode()
        self.send_response(200)
        self.send_header("ETag", '"'+hashlib.sha256(body).hexdigest()+'"')
        self.end_headers()
        self.wfile.write(body)
    def do_POST(self):
        data = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if self.path == "/viewport":
            viewports.append(data)
        if self.path.endswith("/receipts") and data == {"delivered":["1"]}:
            delivered.set()
        self.send_response(204)
        self.end_headers()

def adb(*args):
    return subprocess.check_output(["adb","shell",*args],text=True,timeout=12).strip()

def wait(check, label):
    for _ in range(60):
        if check():
            print("PASS",label,flush=True)
            return
        time.sleep(1)
    for line in adb("logcat","-d","-s","ActivityManager:I","AndroidRuntime:E").splitlines()[-200:]:
        if pkg in line or "AndroidRuntime" in line:
            print(line[:200])
    raise RuntimeError(label)

server = http.server.ThreadingHTTPServer(("127.0.0.1",18443),Server)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain("app/src/debug/res/raw/localca.pem", os.environ["RUNNER_TEMP"]+"/key.pem")
server.socket = context.wrap_socket(server.socket,server_side=True)
threading.Thread(target=server.serve_forever,daemon=True).start()
assert adb("getprop","ro.kernel.qemu") == "1"
adb("am","start","-W","-n",pkg+"/store.v4rs.innercircle.Fixture")
wait(connected.is_set,"listener connected")
time.sleep(3)
adb("input","keyevent","223")
wait(lambda:"mWakefulness=Asleep" in adb("dumpsys","power"),"screen off")
pid = adb("pidof",pkg)
assert pid.isdecimal()
events = [{"chat":chat,"kind":"message.new","id":"1"}]
wait(delivered.is_set,"background delivery without viewing")
def posted(tag):
    return any(pkg in line and tag in line for line in adb("cmd","notification","list").splitlines())
wait(lambda:posted("message/"+chat),"message notification")
deadline = datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(seconds=45)
events = [{"chat":chat,"id":call,"kind":"call.incoming","video":False,"incoming":True,"expiresAt":deadline.isoformat().replace("+00:00","Z")}]
wait(lambda:posted("call/"+chat),"incoming call notification")
events = []
wait(lambda:not posted("call/"+chat),"remote dismissal")
adb("input","keyevent","223")
wait(lambda:"mWakefulness=Asleep" in adb("dumpsys","power"),"screen off again")
adb("am","broadcast","--async","--receiver-foreground","-n",pkg+"/store.v4rs.innercircle.ProcessLoss","-a","fixture.LOSS")
wait(lambda:adb("pidof",pkg,"||","true") != pid,"fixture process stopped")
connected.clear()
wait(lambda:adb("pidof",pkg,"||","true") not in ("",pid) and connected.is_set(),"sticky process recovery")
assert "mWakefulness=Asleep" in adb("dumpsys","power")
deadline = datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(seconds=45)
events = [{"chat":chat,"id":"00000000-0000-4000-8000-000000000012","kind":"call.incoming","video":False,"incoming":True,"expiresAt":deadline.isoformat().replace("+00:00","Z")}]
wait(lambda:posted("call/"+chat+"/00000000-0000-4000-8000-000000000012"),"new incoming call after process recovery")
adb("input","keyevent","224")
adb("wm","dismiss-keyguard")
adb("am","start","-W","-n",pkg+"/store.v4rs.innercircle.Fixture","-a","fixture.ANSWER")
wait(lambda:len(viewports)>=3,"answered incoming WebView")
# Only the unlocked mock page uses this color. Inspect raw pixels in memory.
def capture_visible():
    frame = subprocess.check_output(["adb","exec-out","screencap"],timeout=12)
    return frame.count(bytes.fromhex("cc33cc")) > 10000
wait(capture_visible,"unlocked incoming call can be captured")
for panel in ("chat","call"):
    adb("input","keyevent","4")
    wait(lambda:viewports[-1]["panel"]==panel,"switch to "+panel)
for v in viewports:
    assert v["width"] >= 240 and abs(v["width"]-v["screen"]) <= 4 and abs(v["scale"]-1)<0.02, v
print("PASS incoming viewport at startup, in chat and after return",viewports[-1],flush=True)
