import hashlib, http.server, os, sys, tempfile, threading, unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent.parent / "src"))
import sayl

class Security(unittest.TestCase):
    def test_schemes(self):
        for bad in ["file:///etc/passwd", "javascript:alert(1)", "ftp://x/y", "https://u:p@x/y", "magnet:?xt=foo", "http://127.0.0.1/admin", "http://192.168.1.1/x"]:
            with self.assertRaises(sayl.Refused): sayl.validate_url(bad)
        sayl.validate_url("https://example.com/v")
        sayl.validate_url("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
    def test_safe_name_traversal(self):
        self.assertEqual(sayl.safe_name("../../etc/passwd"), "passwd")
        self.assertNotIn("/", sayl.safe_name("a/b\\c:d"))
        self.assertTrue(sayl.safe_name("CON.txt").startswith("_"))
    def test_no_flag_injection(self):
        args = sayl.ytdlp_args("https://example.com/watch?v=1", Path("/tmp"), sayl.MediaOptions())
        self.assertEqual(args[-2], "--")
        self.assertNotIn("--exec", args)
        with self.assertRaises(sayl.Refused):
            sayl.ytdlp_args("https://x/y", Path("/tmp"), sayl.MediaOptions(rate_limit="2M; rm -rf /"))
    def test_extract(self):
        self.assertEqual(sayl.extract_urls("شاهد https://a.b/c). و magnet:?xt=urn:btih:abc"),
                         ["https://a.b/c", "magnet:?xt=urn:btih:abc"])

class Download(unittest.TestCase):
    def setUp(self):
        self.data = os.urandom(3 * 1024 * 1024 + 123)
        data = self.data
        class H(http.server.BaseHTTPRequestHandler):
            def log_message(self, *a): pass
            def do_HEAD(self):
                self.send_response(200)
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Accept-Ranges", "bytes")
                self.send_header("Content-Disposition", "attachment; filename*=UTF-8''%D9%85%D9%84%D9%81.bin")
                self.end_headers()
            def do_GET(self):
                rng = self.headers.get("Range")
                if rng:
                    a, b = rng.removeprefix("bytes=").split("-")
                    a, b = int(a), int(b) if b else len(data)-1
                    chunk = data[a:b+1]
                    self.send_response(206)
                    self.send_header("Content-Range", f"bytes {a}-{b}/{len(data)}")
                else:
                    chunk = data; self.send_response(200)
                self.send_header("Content-Length", str(len(chunk)))
                self.send_header("Accept-Ranges", "bytes"); self.end_headers()
                self.wfile.write(chunk)
        self.srv = http.server.HTTPServer(("127.0.0.1", 0), H)
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()
        self.url = f"http://127.0.0.1:{self.srv.server_port}/x.bin"
    def tearDown(self):
        self.srv.shutdown(); import importlib; importlib.reload(sayl)
    def test_segmented_and_hash(self):
        sayl.validate_url = lambda u: u  # خادم اختبار محلي؛ حظر SSRF مختبر أعلاه
        with tempfile.TemporaryDirectory() as d:
            p = sayl.http_download(self.url, Path(d), connections=4,
                                   sha256=hashlib.sha256(self.data).hexdigest())
            self.assertEqual(p.read_bytes(), self.data)
    def test_wrong_hash_refused(self):
        sayl.validate_url = lambda u: u
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(sayl.Refused):
                sayl.http_download(self.url, Path(d), connections=1, sha256="0"*64)
    def test_queue_roundtrip(self):
        with tempfile.TemporaryDirectory() as d:
            q = sayl.Queue(Path(d)/"q.db")
            jid = q.add("https://example.com/a", "file", d, {"connections": 2})
            self.assertEqual(q.due()[0][0], jid)
            q.set(jid, "done"); self.assertEqual(q.due(), [])

if __name__ == "__main__":
    unittest.main(verbosity=2)
