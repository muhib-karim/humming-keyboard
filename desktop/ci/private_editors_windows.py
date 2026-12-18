"""Private Win32 station, clipboard and two hidden EDIT controls; no global input."""
import ctypes as ct
from ctypes import wintypes as wt
import sys
import uuid


def run(actions):
    if sys.platform != "win32":
        raise SystemExit("Windows fixture requires Windows")
    u, k = ct.WinDLL("user32", use_last_error=True), ct.WinDLL("kernel32", use_last_error=True)
    H, W, D, P = wt.HANDLE, wt.LPCWSTR, wt.DWORD, ct.c_void_p

    def fn(dll, name, result, *params):
        f = getattr(dll, name)
        f.argtypes, f.restype = params, result
        return f

    def must(result, op):
        if not result:
            raise OSError(ct.get_last_error(), op)
        return result

    def check(value, message):
        if not value:
            raise RuntimeError(message)

    # Neither SwitchDesktop nor SetForegroundWindow is needed. A window station has
    # its own clipboard. Refuse all clipboard operations until both object handles
    # have been verified to match the newly created station and desktop.
    station_name = "HummingFixture-" + uuid.uuid4().hex
    create_station = fn(u, "CreateWindowStationW", H, W, D, D, P)
    set_station = fn(u, "SetProcessWindowStation", wt.BOOL, H)
    get_station = fn(u, "GetProcessWindowStation", H)
    create_desktop = fn(u, "CreateDesktopW", H, W, W, P, D, D, P)
    set_desktop = fn(u, "SetThreadDesktop", wt.BOOL, H)
    get_desktop = fn(u, "GetThreadDesktop", H, D)
    tid = fn(k, "GetCurrentThreadId", D)
    query = fn(u, "GetUserObjectInformationW", wt.BOOL, H, ct.c_int, P, D, ct.POINTER(D))
    def name(handle):
        out, length = ct.create_unicode_buffer(128), D()
        must(query(handle, 2, out, ct.sizeof(out), ct.byref(length)), "UOI_NAME")
        return out.value

    station = must(create_station(station_name, 0, 0x000F037F, None), "CreateWindowStation")
    must(set_station(station), "SetProcessWindowStation")
    check(name(get_station()) == station_name, "unexpected station")
    desktop_name = "Editors-" + uuid.uuid4().hex
    desk = must(create_desktop(desktop_name, None, None, 0, 0x000F01FF, None), "CreateDesktop")
    must(set_desktop(desk), "SetThreadDesktop")
    check(name(get_desktop(tid())) == desktop_name, "unexpected desktop")

    create = fn(u, "CreateWindowExW", H, D, W, W, D,
                ct.c_int, ct.c_int, ct.c_int, ct.c_int, H, H, H, P)
    send = fn(u, "SendMessageW", ct.c_ssize_t, H, wt.UINT, ct.c_size_t, ct.c_ssize_t)
    get_text = fn(u, "GetWindowTextW", ct.c_int, H, wt.LPWSTR, ct.c_int)
    destroy = fn(u, "DestroyWindow", wt.BOOL, H)
    parent = must(create(0, "STATIC", "", 0, 0, 0, 300, 100, None, None, None, None), "hidden parent")
    def edit(initial, lo, hi):
        window = must(create(0, "EDIT", initial, 0x40000000, 0, 0, 200, 20, parent, None, None, None), "EDIT")
        send(window, 0xB1, lo, hi)  # EM_SETSEL
        return window
    a, b = edit("before OLD after", 7, 10), edit("other KEEP!", 6, 10)

    open_cb = fn(u, "OpenClipboard", wt.BOOL, H)
    close_cb = fn(u, "CloseClipboard", wt.BOOL)
    empty = fn(u, "EmptyClipboard", wt.BOOL)
    set_cb = fn(u, "SetClipboardData", H, wt.UINT, H)
    get_cb = fn(u, "GetClipboardData", H, wt.UINT)
    alloc = fn(k, "GlobalAlloc", H, wt.UINT, ct.c_size_t)
    lock = fn(k, "GlobalLock", P, H)
    unlock = fn(k, "GlobalUnlock", wt.BOOL, H)
    free = fn(k, "GlobalFree", H, H)
    def board(value=None):
        check(name(get_station()) == station_name and name(get_desktop(tid())) == desktop_name,
              "lost private station or desktop")
        must(open_cb(parent), "OpenClipboard")
        try:
            if value is None:
                mem = must(get_cb(13), "CF_UNICODETEXT")
                addr = must(lock(mem), "GlobalLock")
                try:
                    return ct.wstring_at(addr)
                finally:
                    unlock(mem)
            raw = (value + "\0").encode("utf-16-le")
            mem = must(alloc(2, len(raw)), "GlobalAlloc")
            try:
                addr = must(lock(mem), "GlobalLock")
                ct.memmove(addr, raw, len(raw))
                unlock(mem)
                must(empty(), "EmptyClipboard")
                must(set_cb(13, mem), "SetClipboardData")
                mem = None  # station now owns this handle
            finally:
                if mem:
                    free(mem)
        finally:
            must(close_cb(), "CloseClipboard")
    def content(window):
        buf = ct.create_unicode_buffer(128)
        must(get_text(window, buf, len(buf)), "GetWindowText")
        return buf.value
    text, sentinel = "Humming café", "fixture sentinel"
    board(sentinel)
    seen = []
    try:
        for action in actions:
            if action == "paste:" + text:
                board(text)
                send(a, 0x0302, 0, 0)  # WM_PASTE only to the fixture's own editor
                seen.append("paste")
            elif action == "assert-original":
                check(content(a) == "before " + text + " after", "original selection")
                board(sentinel)  # independent switched-app case, not a clipboard-restore test
                seen.append("original")
            elif action == "assert-withheld":
                check(board() == sentinel, "unexpected clipboard mutation")
                seen.append("withheld")
            elif action == "copy:" + text:
                board(text)
                seen.append("copy")
            elif action == "assert-copied":
                check(board() == text, "recovery text")
                seen.append("copied")
            else:
                raise RuntimeError("Unexpected fixture operation")
            check(content(a) == "before " + text + " after", "duplicate or missing insertion")
            check(content(b) == "other KEEP!" and send(b, 0xB0, 0, 0) == (10 << 16 | 6), "other selection changed")
        check(seen == ["paste", "original", "withheld", "copy", "copied"], "missing or duplicated action")
    finally:
        destroy(parent)
        # This short-lived process owns both handles, released at process exit.


if __name__ == "__main__":
    run(sys.argv[1:])
