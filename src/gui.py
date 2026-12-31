"""واجهة سيل — ويب محلية RTL/إنجليزية على 127.0.0.1 فقط، برمز جلسة ضد CSRF."""
import json, secrets, threading, webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import sayl

PAGE = """<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8">
<title>سيل — Sayl</title>
<style>
body{background:#06231c;color:#f3e9cf;font-family:system-ui,sans-serif;margin:0;padding:24px}
h1{color:#c9a227} textarea,input,select{background:#0b3d30;color:#f3e9cf;border:1px solid #2ea88a;
border-radius:8px;padding:10px;width:100%;box-sizing:border-box;margin:6px 0}
button{background:#c9a227;color:#06231c;border:0;border-radius:8px;padding:12px 20px;font-weight:700;cursor:pointer;margin:6px}
button.alt{background:#0b3d30;color:#f3e9cf;border:1px solid #2ea88a}
.row{display:flex;gap:12px;flex-wrap:wrap}.row>*{flex:1;min-width:160px}
.legal{color:#9fc5b8;font-size:.9em;line-height:1.8} #status{white-space:pre-wrap;color:#7fe0c3}
</style>
<h1>🌊 سيل <span dir="ltr">Sayl</span></h1>
<label>الرابط أو المغناطيس (رابط في كل سطر)</label>
<textarea id="url" rows="4" placeholder="https://…"></textarea>
<div class="row">
<label>النوع<select id="kind"><option value="media">فيديو/صوت</option>
<option value="file">ملف مباشر</option><option value="torrent">تورنت/مغناطيس</option></select></label>
<label>الجودة<select id="quality"><option>best</option><option>2160</option><option>1440</option>
<option>1080</option><option>720</option><option>480</option><option>360</option>
<option value="audio">صوت فقط</option></select></label>
<label>حد السرعة<input id="rate" placeholder="2M"></label>
</div>
<label>مجلد الوجهة<input id="outdir" value="__OUTDIR__"></label>
<label><input type="checkbox" id="subs" style="width:auto"> ترجمة عربية/إنجليزية</label>
<label><input type="checkbox" id="thumb" style="width:auto"> صورة مصغرة</label>
<label><input type="checkbox" id="playlist" style="width:auto"> قائمة كاملة</label>
<div>
<button onclick="act(false)">تحميل الآن</button>
<button class="alt" onclick="act(true)">إضافة للقائمة</button>
<button class="alt" onclick="pasteClip()">لصق روابط من الحافظة</button>
<button class="alt" onclick="toggleLang()">English</button>
</div>
<p id="status"></p>
<p class="legal">__LEGAL__</p>
<script>
const T=new URLSearchParams(location.search).get('t');
async function act(queue){
  const body={url:document.getElementById('url').value,kind:kind.value,quality:quality.value,
    rate:rate.value,outdir:outdir.value,subs:subs.checked,thumb:thumb.checked,
    playlist:playlist.checked,queue};
  status.textContent='…';
  const r=await fetch('/api/add?t='+T,{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify(body)});
  status.textContent=(await r.json()).message;
}
async function pasteClip(){
  try{const t=await navigator.clipboard.readText();
    const urls=t.match(/(https?:\\/\\/[^\\s\"'<>]+|magnet:\\?[^\\s\"'<>]+)/g)||[];
    if(urls.length) url.value+=urls.join('\\n')+'\\n';}catch(e){status.textContent='تعذر قراءة الحافظة';}
}
function toggleLang(){document.documentElement.dir=document.documentElement.dir=='rtl'?'ltr':'rtl';}
</script></html>"""

def run_gui(lang="ar", open_browser=True):
    token = secrets.token_urlsafe(24)
    page = PAGE.replace("__OUTDIR__", str(Path.home() / "Downloads" / "Sayl")) \
               .replace("__LEGAL__", sayl.LEGAL_AR + "<br>" + sayl.LEGAL_EN)
    class H(BaseHTTPRequestHandler):
        def log_message(self, *a): pass
        def _ok(self, body, ctype="application/json"):
            data = body if isinstance(body, bytes) else body.encode()
            self.send_response(200); self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(data))); self.end_headers()
            self.wfile.write(data)
        def do_GET(self):
            if f"t={token}" not in self.path:
                self.send_response(403); self.end_headers(); return
            self._ok(page, "text/html; charset=utf-8")
        def do_POST(self):
            if f"t={token}" not in self.path:
                self.send_response(403); self.end_headers(); return
            try:
                req = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                urls = sayl.extract_urls(req["url"]) or [req["url"].strip()]
                msgs = []
                for u in urls:
                    sayl.validate_url(u)
                    opt = {"rate_limit": req.get("rate", "")}
                    if req["kind"] == "media":
                        opt.update(quality=req["quality"], audio_format="mp3",
                                   subtitles=req["subs"], subtitle_langs="ar,en",
                                   thumbnail=req["thumb"], playlist=req["playlist"],
                                   cookies_from_browser="")
                    else:
                        opt.update(connections=8)
                        if req["kind"] == "file": opt["sha256"] = ""
                        if req["kind"] == "torrent": opt["seed"] = False
                    if req.get("queue"):
                        jid = sayl.Queue(sayl.default_db()).add(u, req["kind"], req["outdir"], opt)
                        msgs.append(f"أُضيف للقائمة #{jid}")
                    else:
                        rc = sayl.execute_job(req["kind"], u, Path(req["outdir"]), opt)
                        msgs.append("اكتمل ✓" if rc == 0 else f"فشل ({rc})")
                self._ok(json.dumps({"message": "\n".join(msgs)}, ensure_ascii=False))
            except Exception as e:
                self._ok(json.dumps({"message": f"مرفوض/خطأ: {e}"}, ensure_ascii=False))
    srv = ThreadingHTTPServer(("127.0.0.1", 0), H)
    url = f"http://127.0.0.1:{srv.server_port}/?t={token}"
    print(f"سيل يعمل على {url} (محلي فقط، Ctrl+C للإيقاف)")
    if open_browser:
        threading.Timer(0.5, webbrowser.open, args=(url,)).start()
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    return 0

if __name__ == "__main__":
    run_gui()
