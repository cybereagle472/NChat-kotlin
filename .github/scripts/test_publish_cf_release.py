import http.server
import json
import tempfile
import threading
import unittest
from pathlib import Path

from publish_cf_release import publish_release


class _FakeWorkerHandler(http.server.BaseHTTPRequestHandler):
    requests_log = []
    next_status = {}

    def do_PUT(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        self.__class__.requests_log.append({
            "path": self.path,
            "auth": self.headers.get("Authorization"),
            "content_type": self.headers.get("Content-Type"),
            "size": len(body),
            "body": body,
        })
        status = self.__class__.next_status.get(self.path, 200)
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(json.dumps({"ok": status < 400, "prunedApks": 1}).encode("utf-8"))

    def log_message(self, format, *args):
        pass


class PublishCfReleaseTest(unittest.TestCase):
    def setUp(self):
        _FakeWorkerHandler.requests_log = []
        _FakeWorkerHandler.next_status = {}
        self.server = http.server.HTTPServer(("127.0.0.1", 0), _FakeWorkerHandler)
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def test_uploads_apk_first_then_publishes_manifest_with_bearer_auth(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "nchat-ui-lab.apk"
            apk.write_bytes(b"PK\x03\x04" + b"x" * 1024)
            manifest = Path(tmp) / "version.json"
            manifest.write_text(json.dumps({
                "versionCode": 87,
                "versionName": "1.0.79",
                "releaseTag": "nchat-v1.0.79",
                "apkUrl": "https://github.com/cybereagle472/NChat-kotlin/releases/download/nchat-v1.0.79/nchat-ui-lab.apk",
                "signingCertSha256": "429c0bb9664496faaa275638852d4e6b366bfb203c4e5c6d6b60101106e67912",
                "releaseNotes": "Hello 1.0.79",
            }), encoding="utf-8")

            publish_release(
                api_base=f"http://127.0.0.1:{self.port}/",
                secret="test-secret-token-123456",
                manifest_path=manifest,
                apk_path=apk,
            )

        self.assertEqual(len(_FakeWorkerHandler.requests_log), 2)
        first, second = _FakeWorkerHandler.requests_log
        self.assertEqual(first["path"], "/updates/release/apk/87")
        self.assertEqual(first["auth"], "Bearer test-secret-token-123456")
        self.assertEqual(first["size"], 1028)
        self.assertEqual(second["path"], "/updates/release/manifest")
        self.assertEqual(second["auth"], "Bearer test-secret-token-123456")
        sent_manifest = json.loads(second["body"].decode("utf-8"))
        self.assertEqual(sent_manifest["versionCode"], 87)
        self.assertEqual(sent_manifest["versionName"], "1.0.79")
        self.assertEqual(sent_manifest["releaseTag"], "nchat-v1.0.79")
        self.assertEqual(sent_manifest["releaseNotes"], "Hello 1.0.79")
        self.assertNotIn("apkUrl", sent_manifest)

    def test_aborts_before_manifest_if_apk_upload_fails(self):
        _FakeWorkerHandler.next_status = {"/updates/release/apk/87": 401}
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "nchat-ui-lab.apk"
            apk.write_bytes(b"PK\x03\x04" + b"x" * 1024)
            manifest = Path(tmp) / "version.json"
            manifest.write_text(json.dumps({
                "versionCode": 87,
                "versionName": "1.0.79",
                "releaseTag": "nchat-v1.0.79",
                "signingCertSha256": "429c0bb9664496faaa275638852d4e6b366bfb203c4e5c6d6b60101106e67912",
                "releaseNotes": "Hello",
            }), encoding="utf-8")

            with self.assertRaises(RuntimeError) as ctx:
                publish_release(
                    api_base=f"http://127.0.0.1:{self.port}",
                    secret="super-secret-never-print-me",
                    manifest_path=manifest,
                    apk_path=apk,
                )
            self.assertNotIn("super-secret-never-print-me", str(ctx.exception))

        self.assertEqual(len(_FakeWorkerHandler.requests_log), 1)


if __name__ == "__main__":
    unittest.main()
