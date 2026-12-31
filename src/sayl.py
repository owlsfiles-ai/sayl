#!/usr/bin/env python3
"""سيل — Sayl: مدير تحميل فيديو وملفات وتورنت.

Built on open-source engines invoked as external processes:
- yt-dlp (Unlicense) for video/audio sites it supports
- aria2 (GPL-2.0-or-later with OpenSSL exception) for torrent/magnet and segmented HTTP
- ffmpeg (LGPL/GPL depending on build) via yt-dlp for merging/audio extraction
No DRM circumvention, no paywall bypass, no access-control bypass.
"""
from __future__ import annotations
import argparse, hashlib, json, os, re, shutil, sqlite3, subprocess, sys, threading, time
import urllib.parse, urllib.request, urllib.error
from dataclasses import dataclass, field, asdict
from pathlib import Path

APP = "Sayl"
VERSION = "0.1.0"
LEGAL_AR = ("تنبيه قانوني: حمّل فقط ما تملك حق تحميله أو ما يسمح به صاحب الحق وشروط المنصة. "
            "لا يتجاوز هذا التطبيق حماية DRM ولا جدران الدفع ولا ضوابط الوصول، ولا يمنحك أي حق في المحتوى المحمّل.")
LEGAL_EN = ("Legal notice: download only what you have the right to download or what the rights holder "
            "and platform terms allow. This app does not circumvent DRM, paywalls, or access controls, "
            "and grants no rights in downloaded content.")

# ---------- security ----------
class Refused(Exception): pass

def validate_url(url: str) -> str:
    url = url.strip()
    if not url or any(c in url for c in "\r\n\t\x00"):
        raise Refused("رابط فارغ أو فيه محارف تحكم")
    p = urllib.parse.urlparse(url)
    if p.scheme == "magnet":
        if "xt=urn:btih:" not in url:
            raise Refused("رابط مغناطيس بلا بصمة تورنت صالحة")
        return url
    if p.scheme not in ("http", "https"):
        raise Refused(f"مخطط رابط مرفوض: {p.scheme or 'لا مخطط'} (يسمح http/https/magnet فقط)")
    if not p.netloc:
        raise Refused("رابط بلا مضيف")
    if p.username or p.password:
        raise Refused("روابط فيها كلمة سر مضمنة مرفوضة؛ لا تضع أسرارك في الروابط")
    return url

_BAD = re.compile(r'[/\\:*?"<>|\x00-\x1f]')
def safe_name(name: str, fallback: str = "download") -> str:
    name = _BAD.sub("_", Path(name).name).strip(" .")
    name = re.sub(r"\s+", " ", name)[:180].strip(" .")
    if name in ("", ".", ".."):
        name = fallback
    # Windows reserved names
    if name.split(".")[0].upper() in {"CON","PRN","AUX","NUL"} | {f"COM{i}" for i in range(1,10)} | {f"LPT{i}" for i in range(1,10)}:
        name = "_" + name
    return name

def dest_within(directory: Path, name: str) -> Path:
    directory = directory.expanduser().resolve()
    target = (directory / safe_name(name)).resolve()
    if directory != target.parent:
        raise Refused("اسم الملف يحاول الخروج من مجلد الوجهة")
    return target

def unique_path(path: Path) -> Path:
    if not path.exists():
        return path
    stem, suf, i = path.stem, path.suffix, 2
    while True:
        cand = path.with_name(f"{stem} ({i}){suf}")
        if not cand.exists():
            return cand
        i += 1

# ---------- engines ----------
def find_engine(name: str) -> str | None:
    return shutil.which(name)

@dataclass
class MediaOptions:
    quality: str = "best"          # best|2160|1440|1080|720|480|360|audio
    audio_format: str = "mp3"
    subtitles: bool = False
    subtitle_langs: str = "ar,en"
    thumbnail: bool = False
    playlist: bool = False
    rate_limit: str = ""           # e.g. 2M
    cookies_from_browser: str = "" # explicit opt-in only, e.g. firefox

def ytdlp_args(url: str, outdir: Path, opt: MediaOptions) -> list[str]:
    validate_url(url)
    if url.startswith("magnet:"):
        raise Refused("المغناطيس للتورنت لا للفيديو")
    args = ["yt-dlp", "--no-playlist" if not opt.playlist else "--yes-playlist",
            "--continue", "--no-overwrites", "--restrict-filenames",
            "--output", str(outdir / "%(title).150B [%(id)s].%(ext)s"),
            "--no-warnings"]
    if opt.quality == "audio":
        args += ["-x", "--audio-format", opt.audio_format, "--audio-quality", "0"]
    elif opt.quality == "best":
        args += ["-f", "bv*+ba/b"]
    elif opt.quality.isdigit():
        args += ["-f", f"bv*[height<={opt.quality}]+ba/b[height<={opt.quality}]/b"]
    else:
        raise Refused(f"جودة غير معروفة: {opt.quality}")
    if opt.subtitles:
        args += ["--write-subs", "--write-auto-subs", "--sub-langs", opt.subtitle_langs,
                 "--convert-subs", "srt"]
    if opt.thumbnail:
        args += ["--write-thumbnail"]
    if opt.rate_limit:
        if not re.fullmatch(r"\d+(\.\d+)?[KMG]?", opt.rate_limit):
            raise Refused("حد سرعة غير صالح، مثال: 2M")
        args += ["--limit-rate", opt.rate_limit]
    if opt.cookies_from_browser:
        if opt.cookies_from_browser not in ("firefox","chrome","chromium","edge","brave","opera","vivaldi","safari"):
            raise Refused("متصفح كوكيز غير معروف")
        args += ["--cookies-from-browser", opt.cookies_from_browser]
    # Fixed allowlist only: no user-supplied yt-dlp flags ever reach the command line.
    args += ["--", url]
    return args

def aria2_args(url: str, outdir: Path, connections: int = 8, rate_limit: str = "",
               seed: bool = False) -> list[str]:
    validate_url(url)
    args = ["aria2c", "--continue=true", "--auto-file-renaming=false",
            f"--max-connection-per-server={max(1,min(connections,16))}",
            f"--split={max(1,min(connections,16))}", "--min-split-size=1M",
            "--file-allocation=none", f"--dir={outdir}"]
    if rate_limit:
        if not re.fullmatch(r"\d+(\.\d+)?[KMG]?", rate_limit):
            raise Refused("حد سرعة غير صالح، مثال: 2M")
        args.append(f"--max-download-limit={rate_limit}")
    if url.startswith("magnet:") or url.endswith(".torrent"):
        args += ["--bt-save-metadata=true", "--enable-dht=true"]
        if not seed:
            args.append("--seed-time=0")
    args += ["--", url]
    return args

def run_engine(args: list[str]) -> int:
    exe = find_engine(args[0])
    if not exe:
        raise Refused(f"المحرك {args[0]} غير مثبت. ثبّته من مدير حزم نظامك أو: pip install yt-dlp")
    print("+", " ".join(args[:1] + ["…"]), file=sys.stderr)
    return subprocess.run([exe] + args[1:], shell=False).returncode

# ---------- builtin segmented HTTP downloader (fallback, resume) ----------
class RateLimiter:
    def __init__(self, bytes_per_sec: int = 0):
        self.bps = bytes_per_sec; self.lock = threading.Lock(); self.next_t = 0.0
    def wait(self, n: int):
        if not self.bps: return
        with self.lock:
            now = time.monotonic()
            start = max(now, self.next_t)
            self.next_t = start + n / self.bps
        delay = start - now
        if delay > 0: time.sleep(delay)

def parse_rate(s: str) -> int:
    if not s: return 0
    m = re.fullmatch(r"(\d+(?:\.\d+)?)([KMG]?)", s)
    if not m: raise Refused("حد سرعة غير صالح، مثال: 2M")
    return int(float(m.group(1)) * {"":1,"K":1024,"M":1024**2,"G":1024**3}[m.group(2)])

def http_download(url: str, outdir: Path, connections: int = 4, rate_limit: str = "",
                  sha256: str = "", progress=None) -> Path:
    """Segmented, resumable HTTP(S) download using only the standard library."""
    validate_url(url)
    if url.startswith("magnet:"):
        raise Refused("المغناطيس يحتاج aria2")
    outdir.mkdir(parents=True, exist_ok=True)
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": f"{APP}/{VERSION}"})
    name, total, accept_ranges = "", 0, False
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            cd = r.headers.get("Content-Disposition", "")
            m = re.search(r'filename\*?=(?:UTF-8\'\')?"?([^";]+)', cd)
            if m: name = urllib.parse.unquote(m.group(1))
            total = int(r.headers.get("Content-Length") or 0)
            accept_ranges = "bytes" in (r.headers.get("Accept-Ranges") or "")
            final_url = r.geturl()
    except urllib.error.HTTPError:
        final_url = url
    if not name:
        name = urllib.parse.unquote(Path(urllib.parse.urlparse(final_url).path).name) or "download.bin"
    target = unique_path(dest_within(outdir, name))
    part = target.with_suffix(target.suffix + ".part")
    limiter = RateLimiter(parse_rate(rate_limit))
    done = [0]
    def report(n):
        done[0] += n
        if progress: progress(done[0], total)
    if total and accept_ranges and connections > 1:
        seg = (total + connections - 1) // connections
        ranges = [(i*seg, min(total, (i+1)*seg)-1) for i in range(connections) if i*seg < total]
        # preallocate
        with open(part, "wb") as f: f.truncate(total)
        errors = []
        def fetch(start, end):
            try:
                r = urllib.request.Request(url, headers={
                    "User-Agent": f"{APP}/{VERSION}", "Range": f"bytes={start}-{end}"})
                with urllib.request.urlopen(r, timeout=60) as resp, open(part, "r+b") as f:
                    f.seek(start)
                    while True:
                        chunk = resp.read(256*1024)
                        if not chunk: break
                        limiter.wait(len(chunk)); f.write(chunk); report(len(chunk))
            except Exception as e:  # noqa
                errors.append(e)
        threads = [threading.Thread(target=fetch, args=r) for r in ranges]
        [t.start() for t in threads]; [t.join() for t in threads]
        if errors: raise Refused(f"فشل جزء من التحميل: {errors[0]} (الملف الجزئي محفوظ للاستئناف)")
    else:
        offset = part.stat().st_size if part.exists() else 0
        headers = {"User-Agent": f"{APP}/{VERSION}"}
        if offset: headers["Range"] = f"bytes={offset}-"
        r = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(r, timeout=60) as resp:
            if offset and resp.status != 206:
                offset = 0
            mode = "ab" if offset else "wb"
            done[0] = offset
            with open(part, mode) as f:
                while True:
                    chunk = resp.read(256*1024)
                    if not chunk: break
                    limiter.wait(len(chunk)); f.write(chunk); report(len(chunk))
    if total and part.stat().st_size != total:
        raise Refused(f"حجم ناقص: {part.stat().st_size} من {total} (الجزئي محفوظ)")
    if sha256:
        h = hashlib.sha256(part.read_bytes()).hexdigest()
        if h.lower() != sha256.lower():
            raise Refused(f"بصمة SHA-256 لا تطابق: {h}")
    part.replace(target)
    return target

# ---------- queue (sqlite) ----------
class Queue:
    def __init__(self, db: Path):
        db.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(db, check_same_thread=False)
        self.db.execute("""CREATE TABLE IF NOT EXISTS jobs(
            id INTEGER PRIMARY KEY, url TEXT, kind TEXT, outdir TEXT, options TEXT,
            status TEXT DEFAULT 'queued', created REAL, run_at REAL DEFAULT 0, error TEXT DEFAULT '')""")
        self.db.commit()
    def add(self, url, kind, outdir, options: dict, run_at: float = 0) -> int:
        validate_url(url)
        cur = self.db.execute("INSERT INTO jobs(url,kind,outdir,options,created,run_at) VALUES(?,?,?,?,?,?)",
                              (url, kind, str(outdir), json.dumps(options), time.time(), run_at))
        self.db.commit(); return cur.lastrowid
    def list(self):
        return self.db.execute("SELECT id,url,kind,status,run_at,error FROM jobs ORDER BY id").fetchall()
    def due(self):
        return self.db.execute(
            "SELECT id,url,kind,outdir,options FROM jobs WHERE status='queued' AND run_at<=? ORDER BY id",
            (time.time(),)).fetchall()
    def set(self, jid, status, error=""):
        self.db.execute("UPDATE jobs SET status=?,error=? WHERE id=?", (status, error, jid)); self.db.commit()

def default_db() -> Path:
    base = Path(os.environ.get("XDG_DATA_HOME", Path.home() / ".local/share"))
    return base / "sayl" / "queue.db"

def execute_job(kind: str, url: str, outdir: Path, options: dict, retries: int = 2) -> int:
    """الصق الرابط وانسَه: إعادة محاولة تلقائية مع استئناف، لا فشل من أول انقطاع."""
    rc = 1
    for attempt in range(retries + 1):
        try:
            rc = _execute_once(kind, url, outdir, options)
        except Refused:
            raise
        except Exception as e:
            print(f"محاولة {attempt+1} فشلت: {e}", file=sys.stderr); rc = 1
        if rc == 0:
            return 0
        if attempt < retries:
            time.sleep(2 ** attempt)
    return rc

def _execute_once(kind: str, url: str, outdir: Path, options: dict) -> int:
    outdir.mkdir(parents=True, exist_ok=True)
    if kind == "media":
        return run_engine(ytdlp_args(url, outdir, MediaOptions(**options)))
    if kind in ("torrent", "file-aria2"):
        return run_engine(aria2_args(url, outdir, options.get("connections", 8),
                                     options.get("rate_limit", ""), options.get("seed", False)))
    if kind == "file":
        if find_engine("aria2c"):
            return run_engine(aria2_args(url, outdir, options.get("connections", 8),
                                         options.get("rate_limit", "")))
        http_download(url, outdir, options.get("connections", 4), options.get("rate_limit", ""),
                      options.get("sha256", ""),
                      progress=lambda d, t: print(f"\r{d}/{t or '?'}", end="", file=sys.stderr))
        print(file=sys.stderr); return 0
    raise Refused(f"نوع غير معروف: {kind}")

def urls_from_source(source: str) -> list[str]:
    """A URL, a text file of URLs, or a folder of .txt/.url files (batch import)."""
    p = Path(source).expanduser()
    if p.is_dir():
        urls = []
        for f in sorted(p.iterdir()):
            if f.suffix.lower() in (".txt", ".url", ".list") and f.is_file():
                urls += urls_from_source(str(f))
        return urls
    if p.is_file():
        out = []
        for line in p.read_text(encoding="utf-8", errors="ignore").splitlines():
            line = line.strip()
            if line and not line.startswith("#"):
                out.append(line)
        return out
    return [source]

URL_RE = re.compile(r"(https?://[^\s\"'<>]+|magnet:\?[^\s\"'<>]+)")
def extract_urls(text: str) -> list[str]:
    return [u.rstrip(").,،") for u in URL_RE.findall(text or "")]

# ---------- CLI ----------
def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="sayl", description=f"{APP} {VERSION} — مدير تحميل فيديو وملفات وتورنت\n{LEGAL_AR}")
    sub = ap.add_subparsers(dest="cmd", required=True)
    def common(p):
        p.add_argument("source", help="رابط، أو ملف نصي بروابط، أو مجلد ملفات روابط")
        p.add_argument("-o", "--outdir", default=str(Path.home() / "Downloads" / "Sayl"))
        p.add_argument("--rate-limit", default="", help="مثال 2M")
        p.add_argument("--queue", action="store_true", help="أضف لقائمة الانتظار بدل التنفيذ الآن")
        p.add_argument("--at", default="", help="جدولة: HH:MM اليوم أو غدًا")
    pm = sub.add_parser("media", help="فيديو/صوت/قائمة من موقع يدعمه yt-dlp"); common(pm)
    pm.add_argument("-q", "--quality", default="best", help="best|2160|1440|1080|720|480|360|audio")
    pm.add_argument("--audio-format", default="mp3")
    pm.add_argument("--subtitles", action="store_true"); pm.add_argument("--subtitle-langs", default="ar,en")
    pm.add_argument("--thumbnail", action="store_true"); pm.add_argument("--playlist", action="store_true")
    pm.add_argument("--cookies-from-browser", default="", help="اختياري صريح: firefox/chrome… لحسابك أنت فقط")
    pf = sub.add_parser("file", help="ملف أو رابط مباشر (aria2 إن وجد وإلا محرك مدمج مجزأ)"); common(pf)
    pf.add_argument("-c", "--connections", type=int, default=8); pf.add_argument("--sha256", default="")
    pt = sub.add_parser("torrent", help="تورنت/مغناطيس عبر aria2"); common(pt)
    pt.add_argument("-c", "--connections", type=int, default=8); pt.add_argument("--seed", action="store_true")
    sub.add_parser("queue", help="عرض قائمة الانتظار")
    sub.add_parser("run-queue", help="تنفيذ المستحق من القائمة")
    sub.add_parser("doctor", help="فحص المحركات والتغطية الفعلية")
    sub.add_parser("gui", help="الواجهة الرسومية العربية/الإنجليزية")
    a = ap.parse_args(argv)
    print(LEGAL_AR, file=sys.stderr)
    try:
        if a.cmd == "doctor":
            for e in ("yt-dlp", "aria2c", "ffmpeg"):
                p = find_engine(e); print(f"{e}: {p or 'غير مثبت'}")
            if find_engine("yt-dlp"):
                out = subprocess.run(["yt-dlp", "--list-extractors"], capture_output=True, text=True)
                n = len([l for l in out.stdout.splitlines() if l.strip()])
                print(f"مستخرجات yt-dlp المثبت: {n} (تغطية فعلية مقاسة، لا ادعاء كل المواقع)")
            return 0
        if a.cmd == "queue":
            for row in Queue(default_db()).list(): print(row)
            return 0
        if a.cmd == "run-queue":
            q = Queue(default_db()); rc = 0
            for jid, url, kind, outdir, options in q.due():
                q.set(jid, "running")
                try:
                    r = execute_job(kind, url, Path(outdir), json.loads(options))
                    q.set(jid, "done" if r == 0 else "failed", "" if r == 0 else f"exit {r}")
                    rc = rc or r
                except Exception as e:
                    q.set(jid, "failed", str(e)); rc = 1
            return rc
        if a.cmd == "gui":
            from gui import run_gui; return run_gui()
        kind = {"media": "media", "file": "file", "torrent": "torrent"}[a.cmd]
        options = {"rate_limit": a.rate_limit}
        if kind == "media":
            options.update(quality=a.quality, audio_format=a.audio_format, subtitles=a.subtitles,
                           subtitle_langs=a.subtitle_langs, thumbnail=a.thumbnail,
                           playlist=a.playlist, cookies_from_browser=a.cookies_from_browser)
        else:
            options.update(connections=a.connections)
            if kind == "file": options["sha256"] = a.sha256
            if kind == "torrent": options["seed"] = a.seed
        run_at = 0.0
        if a.at:
            hh, mm = map(int, a.at.split(":"))
            t = time.localtime(); run_at = time.mktime((t.tm_year, t.tm_mon, t.tm_mday, hh, mm, 0, 0, 0, -1))
            if run_at <= time.time(): run_at += 86400
        urls = urls_from_source(a.source)
        if not urls: raise Refused("لا روابط في المصدر")
        rc = 0
        for url in urls:
            validate_url(url)
            if a.queue or run_at:
                jid = Queue(default_db()).add(url, kind, a.outdir, options, run_at)
                print(f"أُضيف للقائمة #{jid}: {url}")
            else:
                rc = execute_job(kind, url, Path(a.outdir), options) or rc
        return rc
    except Refused as e:
        print(f"مرفوض: {e}", file=sys.stderr); return 2

if __name__ == "__main__":
    sys.exit(main())
