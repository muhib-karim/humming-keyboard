"""Launch the actual Linux Tauri binary with WebKitWebDriver, no mic or IPC mocks.

Run under a disposable Xvfb and DBus session (see desktop-native-smoke.yml). The probe
checks rendered values filled by native IPC, not that a process stayed alive.
"""
import json
import os
import re
import signal
import socket
import subprocess
import sys
import time
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import ProxyHandler, Request, build_opener

HTTP = build_opener(ProxyHandler({}))  # loopback only, no proxy or service credentials


def request(server, method, path, value=None, timeout=5):
    data = None if value is None else json.dumps(value).encode()
    req = Request(server + path, data=data, method=method, headers={"Content-Type": "application/json"})
    try:
        with HTTP.open(req, timeout=timeout) as res:
            return json.load(res)["value"]
    except HTTPError as err:
        detail = err.read(4096).decode(errors="replace")
        raise RuntimeError(f"{method} {path}: HTTP {err.code}: {detail}") from err


def wait_for(description, deadline, probe, process):
    last = None
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"tauri-driver exited {process.returncode} waiting for {description}")
        try:
            value = probe()
            if value:
                return value
        except (ConnectionError, URLError, TimeoutError, RuntimeError) as err:
            last = err
        time.sleep(0.2)
    raise RuntimeError(f"Timed out waiting for {description}; last error: {last or 'none'}")


def wait_for_driver(server, native_server, process):
    deadline = time.monotonic() + 15

    def ready(origin):
        return request(origin, "GET", "/status", timeout=1).get("ready", False)

    # tauri-driver 2.0.6 can listen before its WebKit child has bound its port.
    # Probe the child first so an early request cannot be dropped by the proxy.
    wait_for("WebKitWebDriver /status", deadline, lambda: ready(native_server), process)
    wait_for("tauri-driver /status", deadline, lambda: ready(server), process)


def readiness(server, session, model_dir):
    handles = request(server, "GET", f"{session}/window/handles")
    for handle in handles:
        request(server, "POST", f"{session}/window", {"handle": handle})
        check = request(server, "POST", f"{session}/execute/sync", {"args": [], "script": """
          return {
            version: document.querySelector('#version')?.textContent || '',
            paths: document.querySelector('#paths')?.textContent || '',
            firstRun: document.querySelector('#status-pill')?.classList.contains('no_model') || false,
            modelRows: document.querySelectorAll('#model-list .model').length,
            micButtonDisabled: document.querySelector('#try-btn')?.disabled === true,
            dictationActive: document.querySelector('#tab-home')?.classList.contains('active') || false,
          };
        """})
        if (re.match(r"^v\d+\.\d+\.\d+.*\blinux\b", check["version"])
                and str(model_dir) in check["paths"] and check["firstRun"] and check["modelRows"] > 0
                and check["micButtonDisabled"] and check["dictationActive"]):
            return check["version"]
    return None


def smoke(application):
    app = Path(application).resolve(strict=True)
    if not os.access(app, os.X_OK):
        raise ValueError(f"Application is not executable: {app}")
    if not os.environ.get("DISPLAY") or not os.environ.get("DBUS_SESSION_BUS_ADDRESS"):
        raise ValueError("Use xvfb-run -a dbus-run-session -- python3 desktop/ci/native_smoke.py APP")
    # Pick separate local ports rather than relying on any existing driver's session.
    with socket.socket() as driver_port, socket.socket() as native_port:
        driver_port.bind(("127.0.0.1", 0))
        native_port.bind(("127.0.0.1", 0))
        driver, native = driver_port.getsockname()[1], native_port.getsockname()[1]
    server = f"http://127.0.0.1:{driver}"
    native_server = f"http://127.0.0.1:{native}"
    with TemporaryDirectory(prefix="humming-native-smoke-") as work:
        work = Path(work)
        config, data, cache, models = [work / x for x in ("config", "data", "cache", "empty-models")]
        settings = config / "app.humming.desktop" / "settings.json"
        settings.parent.mkdir(parents=True)
        data.mkdir()
        cache.mkdir()
        models.mkdir()
        settings.write_text(json.dumps({
            "auto_update": False, "launch_at_login": False, "local_api_enabled": False,
            "quick_start": False, "hotkey": "", "command_hotkey": "", "repaste_hotkey": "",
        }), encoding="utf-8")
        env = os.environ | {
            "XDG_CONFIG_HOME": str(config), "XDG_DATA_HOME": str(data), "XDG_CACHE_HOME": str(cache),
            "HUMMING_MODELS_DIR": str(models), "GDK_BACKEND": "x11",
        }
        proc = subprocess.Popen(["tauri-driver", "--port", str(driver), "--native-port", str(native)],
                                env=env, start_new_session=True)
        session = None
        try:
            wait_for_driver(server, native_server, proc)
            # A session launch is not idempotent; only the read-only probes retry.
            value = request(server, "POST", "/session", {"capabilities": {"alwaysMatch": {
                "tauri:options": {"application": str(app)},
            }}}, timeout=30)
            session = f"/session/{quote(value['sessionId'], safe='')}"
            version = wait_for("real first-run UI backed by IPC", time.monotonic() + 35,
                               lambda: readiness(server, session, models), proc)
            print(f"Native Linux WebKit smoke passed: {version}; first-run status, model list and config IPC rendered.")
        finally:
            if session is not None:
                try:
                    request(server, "DELETE", session, timeout=3)
                except (ConnectionError, URLError, TimeoutError, RuntimeError):
                    pass
            try:
                os.killpg(proc.pid, signal.SIGTERM)
                proc.wait(timeout=5)
            except ProcessLookupError:
                pass
            except subprocess.TimeoutExpired:
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
                proc.wait()


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit(f"usage: {sys.argv[0]} /absolute/path/to/humming-desktop")
    smoke(sys.argv[1])
