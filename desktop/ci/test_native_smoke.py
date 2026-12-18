"""Regression tests for WebKitWebDriver startup; no Humming binary required."""
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, HTTPServer
from threading import Thread
from unittest import TestCase
from unittest.mock import Mock

import native_smoke


@contextmanager
def status_server(name, history, disconnect_first=False):
    class StatusHandler(BaseHTTPRequestHandler):
        def do_GET(self):
            history.append((name, self.path))
            if disconnect_first and history.count((name, self.path)) == 1:
                # Accept the request, then close without any status line just
                # like tauri-driver does when its proxy target isn't listening.
                self.close_connection = True
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"value":{"ready":true}}')

        def log_message(self, *args):
            pass

    with HTTPServer(("127.0.0.1", 0), StatusHandler) as server:
        thread = Thread(target=server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True)
        thread.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}"
        finally:
            server.shutdown()
            thread.join(timeout=2)


class NativeDriverStartupTests(TestCase):
    def test_waits_for_child_and_retries_disconnected_status(self):
        history = []
        process = Mock()
        process.poll.return_value = None
        with status_server("child", history) as child, status_server("proxy", history, True) as proxy:
            native_smoke.wait_for_driver(proxy, child, process)
        self.assertEqual(history, [
            ("child", "/status"),
            ("proxy", "/status"),
            ("proxy", "/status"),
        ])

    def test_exited_driver_is_reported_before_session(self):
        process = Mock(returncode=1)
        process.poll.return_value = 1
        with self.assertRaisesRegex(RuntimeError, "tauri-driver exited 1 waiting for WebKitWebDriver"):
            native_smoke.wait_for_driver("http://127.0.0.1:1", "http://127.0.0.1:1", process)
