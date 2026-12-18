"""Check real Linux transport with two synthetic editors on an owned private Xvfb."""
import contextlib
import json
import multiprocessing
import os
from pathlib import Path
import secrets
import select
import struct
import subprocess
import sys
import tempfile
import time


TEXT = "Humming offline test"
SENTINEL = "QA clipboard sentinel"
TEST_DIR = Path(__file__).resolve().parents[1] / "src-tauri"


@contextlib.contextmanager
def child(args, **opts):
    process = subprocess.Popen(args, **opts)
    try:
        yield process
    finally:
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=3)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=3)


def command(args, env):
    return subprocess.check_output(args, env=env, timeout=5, text=True).strip()


def authority_file(path):
    # Xauthority fields are big-endian length-prefixed bytes. This wildcard-family
    # cookie is scoped to a fresh directory with no other cookies or live displays.
    fields = (b"", b"", b"MIT-MAGIC-COOKIE-1", secrets.token_bytes(16))
    record = struct.pack("!H", 65535) + b"".join(struct.pack("!H", len(x)) + x for x in fields)
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as output:
        output.write(record)


@contextlib.contextmanager
def owned_display(path):
    env = dict(os.environ)
    for key in ("DISPLAY", "XAUTHORITY", "WAYLAND_DISPLAY", "HUMMING_PRIVATE_X11_DELIVERY_DIR"):
        env.pop(key, None)
    auth = path / "Xauthority"
    authority_file(auth)
    env["XDG_CONFIG_HOME"] = str(path / "config")
    env["XDG_DATA_HOME"] = str(path / "data")
    read_fd, write_fd = os.pipe()
    try:
        # Query only this child's private pipe, not caller-specified display/session
        # data. TCP is disabled and the process stays owned through all assertions.
        args = ["Xvfb", "-displayfd", str(write_fd), "-auth", str(auth), "-nolisten", "tcp",
                "-noreset", "-screen", "0", "1024x768x24"]
        with child(args, env=env, pass_fds=(write_fd,)) as xvfb:
            os.close(write_fd)
            write_fd = None
            if not select.select([read_fd], [], [], 8)[0]:
                raise RuntimeError("owned Xvfb did not report a display")
            display = os.read(read_fd, 32)
            if (not display.endswith(b"\n") or not display[:-1].isdigit()
                    or len(display) > 6 or xvfb.poll() is not None):
                raise RuntimeError("owned Xvfb failed to start")
            safe = env | {"DISPLAY": f":{int(display)}", "XAUTHORITY": str(auth), "XDG_SESSION_TYPE": "x11"}
            # A read-only handshake must succeed before either fixture is started.
            command(["xprop", "-root"], safe)
            if xvfb.poll() is not None:
                raise RuntimeError("owned Xvfb exited before test")
            yield safe
    finally:
        os.close(read_fd)
        if write_fd is not None:
            os.close(write_fd)


def await_value(what, check, process, timeout=12):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        status = process.poll() if hasattr(process, "poll") else process.exitcode
        if status is not None:
            raise RuntimeError(f"process exited ({status}) waiting for {what}")
        value = check()
        if value:
            return value
        time.sleep(0.04)
    raise RuntimeError(f"timed out waiting for {what}")


def editor(role, path, env):
    import tkinter as tk
    # Called only by an owned fixture process, after authenticated Xvfb startup.
    os.environ.clear()
    os.environ.update(env)
    window = tk.Tk(className="HummingQA" + role)
    window.title("Humming external editor " + role)
    box = tk.Text(window, width=40, height=4)
    box.pack()
    window.update()
    box.focus_set()
    (path / f"ready{role}").touch()

    def poll():
        request = path / f"request{role}"
        if request.exists():
            kind = request.read_text()
            request.unlink()
            if kind == "seed":
                box.delete("1.0", "end")
                if role == "A":
                    window.clipboard_clear()
                    window.clipboard_append(SENTINEL)
                value = True
            elif kind == "inspect":
                try:
                    clipboard = window.clipboard_get()
                except tk.TclError:
                    clipboard = None
                value = {"text": box.get("1.0", "end-1c"), "clipboard": clipboard}
            else:
                raise RuntimeError("unknown fixture operation")
            output = path / f"response{role}"
            temporary = output.with_suffix(".tmp")
            temporary.write_text(json.dumps(value))
            temporary.rename(output)
        window.after(20, poll)

    window.after(20, poll)
    window.mainloop()


@contextlib.contextmanager
def fixture(role, path, env):
    proc = multiprocessing.get_context("fork").Process(target=editor, args=(role, path, env))
    proc.start()
    try:
        yield proc
    finally:
        if proc.is_alive():
            proc.terminate()
            proc.join(3)
        if proc.is_alive():
            proc.kill()
        proc.join()


def request(path, editor_process, role, kind):
    target = path / f"request{role}"
    tmp = target.with_suffix(".tmp")
    tmp.write_text(kind)
    tmp.rename(target)
    response = path / f"response{role}"
    await_value(f"editor {role} response", response.exists, editor_process)
    value = json.loads(response.read_text())
    response.unlink()
    return value


def activate(role, env):
    ids = command(["xdotool", "search", "--onlyvisible", "--name", f"^Humming external editor {role}$"], env)
    window_id, = ids.splitlines()
    command(["xdotool", "windowactivate", "--sync", window_id], env)
    active = command(["xdotool", "getactivewindow"], env)
    assert active == window_id, f"wrong active window: {active} instead of {window_id}"


def run_case(path, ed_a, ed_b, env, switched):
    kind = "switched" if switched else "unchanged"
    scenario = path / kind
    scenario.mkdir()
    request(path, ed_b, "B", "seed")
    request(path, ed_a, "A", "seed")
    activate("A", env)
    assert request(path, ed_b, "B", "inspect") == {"text": "", "clipboard": SENTINEL}
    scoped = env | {"HUMMING_PRIVATE_X11_DELIVERY_DIR": str(scenario)}
    with child(["cargo", "test", "--locked", "--lib", "native_delivery_e2e::native_editor_delivery",
                "--", "--ignored", "--exact", "--nocapture"], cwd=TEST_DIR, env=scoped) as test:
        await_value("Rust start observation", (scenario / "captured").exists, test)
        if switched:
            activate("B", env)
            (scenario / "switched").touch()
        (scenario / "deliver").touch()
        await_value("production transport", (scenario / "delivered").exists, test)
        a = request(path, ed_a, "A", "inspect")
        b = request(path, ed_b, "B", "inspect")
        assert a["text"] == ("" if switched else TEXT) and b["text"] == "", (kind, a, b)
        assert a["clipboard"] == b["clipboard"] == SENTINEL, (kind, "clipboard not preserved", a, b)
        if switched:
            (scenario / "copy").touch()
            await_value("explicit recovery copy", (scenario / "copied").exists, test)
            assert request(path, ed_b, "B", "inspect") == {"text": "", "clipboard": TEXT}
        (scenario / "checked").touch()
        assert test.wait(timeout=8) == 0
    print(f"Native X11 {kind}: external text and clipboard checks passed.", flush=True)


def main():
    with tempfile.TemporaryDirectory(prefix="humming-native-delivery-") as name:
        path = Path(name)
        with owned_display(path) as env, child(["openbox", "--sm-disable"], env=env) as wm, \
             fixture("A", path, env) as ed_a, fixture("B", path, env) as ed_b:
            await_value("editor A", (path / "readyA").exists, ed_a)
            await_value("editor B", (path / "readyB").exists, ed_b)

            def ready():
                result = subprocess.run(["xprop", "-root", "_NET_SUPPORTING_WM_CHECK"],
                                        env=env, capture_output=True, text=True, timeout=3)
                return result.returncode == 0 and "window id #" in result.stdout

            await_value("window manager", ready, wm)
            run_case(path, ed_a, ed_b, env, switched=True)
            run_case(path, ed_a, ed_b, env, switched=False)


if __name__ == "__main__":
    if len(sys.argv) != 1:
        raise SystemExit("usage: python3 desktop/ci/native_delivery.py (no arguments)")
    main()
