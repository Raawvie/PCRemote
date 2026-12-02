"""Windows input / power backend using only ctypes (no third-party packages)."""
import ctypes
import subprocess
import threading
from ctypes import wintypes

user32 = ctypes.WinDLL("user32", use_last_error=True)

ULONG_PTR = ctypes.c_size_t
INPUT_MOUSE, INPUT_KEYBOARD = 0, 1
KEYEVENTF_EXTENDEDKEY, KEYEVENTF_KEYUP, KEYEVENTF_UNICODE = 0x1, 0x2, 0x4
MOUSEEVENTF_MOVE, MOUSEEVENTF_WHEEL, MOUSEEVENTF_HWHEEL = 0x1, 0x800, 0x1000
BUTTONS = {"left": (0x2, 0x4), "right": (0x8, 0x10), "middle": (0x20, 0x40)}
NO_WINDOW = 0x08000000


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", wintypes.LONG), ("dy", wintypes.LONG), ("mouseData", wintypes.DWORD),
                ("dwFlags", wintypes.DWORD), ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", wintypes.WORD), ("wScan", wintypes.WORD), ("dwFlags", wintypes.DWORD),
                ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


class _U(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT)]


class INPUT(ctypes.Structure):
    _anonymous_ = ("u",)
    _fields_ = [("type", wintypes.DWORD), ("u", _U)]


user32.SendInput.argtypes = (wintypes.UINT, ctypes.POINTER(INPUT), ctypes.c_int)
user32.SendInput.restype = wintypes.UINT

VK = {
    "backspace": 0x08, "tab": 0x09, "enter": 0x0D, "shift": 0x10, "ctrl": 0x11, "alt": 0x12,
    "capslock": 0x14, "esc": 0x1B, "space": 0x20, "pageup": 0x21, "pagedown": 0x22,
    "end": 0x23, "home": 0x24, "left": 0x25, "up": 0x26, "right": 0x27, "down": 0x28,
    "printscreen": 0x2C, "insert": 0x2D, "delete": 0x2E, "win": 0x5B,
    ";": 0xBA, "=": 0xBB, ",": 0xBC, "-": 0xBD, ".": 0xBE, "/": 0xBF, "`": 0xC0,
    "[": 0xDB, "\\": 0xDC, "]": 0xDD, "'": 0xDE,
}
VK.update({f"f{i}": 0x6F + i for i in range(1, 13)})
VK.update({c: ord(c.upper()) for c in "abcdefghijklmnopqrstuvwxyz0123456789"})
EXTENDED = {0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2C, 0x2D, 0x2E, 0x5B,
            0xAD, 0xAE, 0xAF, 0xB0, 0xB1, 0xB2, 0xB3}
MEDIA = {"mute": 0xAD, "voldown": 0xAE, "volup": 0xAF, "next": 0xB0,
         "prev": 0xB1, "stop": 0xB2, "playpause": 0xB3}


class WindowsBackend:
    def __init__(self):
        self._held = set()
        self._lock = threading.Lock()

    def _send(self, *inputs):
        arr = (INPUT * len(inputs))(*inputs)
        user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT))

    @staticmethod
    def _mouse(flags, dx=0, dy=0, data=0):
        return INPUT(type=INPUT_MOUSE, mi=MOUSEINPUT(dx, dy, data & 0xFFFFFFFF, flags, 0, 0))

    @staticmethod
    def _kb(vk=0, scan=0, flags=0):
        return INPUT(type=INPUT_KEYBOARD, ki=KEYBDINPUT(vk, scan, flags, 0, 0))

    def _vk(self, vk, up=False):
        flags = (KEYEVENTF_EXTENDEDKEY if vk in EXTENDED else 0) | (KEYEVENTF_KEYUP if up else 0)
        return self._kb(vk, user32.MapVirtualKeyW(vk, 0), flags)

    def move(self, x, y):
        self._send(self._mouse(MOUSEEVENTF_MOVE, x, y))

    def scroll(self, x, y):
        if y:
            self._send(self._mouse(MOUSEEVENTF_WHEEL, data=y))
        if x:
            self._send(self._mouse(MOUSEEVENTF_HWHEEL, data=x))

    def button(self, name, action):
        down, up = BUTTONS[name]
        with self._lock:
            if action == "click":
                self._send(self._mouse(down), self._mouse(up))
                self._held.discard(name)
            elif action == "down":
                self._send(self._mouse(down))
                self._held.add(name)
            else:
                self._send(self._mouse(up))
                self._held.discard(name)

    def release_all(self):
        for name in list(self._held):
            self.button(name, "up")

    def text(self, s):
        for ch in s:
            if ch == "\n":
                self.key("enter", [])
                continue
            raw = ch.encode("utf-16-le", "ignore")
            for i in range(0, len(raw), 2):
                unit = int.from_bytes(raw[i:i + 2], "little")
                self._send(self._kb(scan=unit, flags=KEYEVENTF_UNICODE),
                           self._kb(scan=unit, flags=KEYEVENTF_UNICODE | KEYEVENTF_KEYUP))

    def key(self, name, mods):
        vk = VK.get(name.lower())
        if vk is None:
            return
        seq = [self._vk(VK[m]) for m in mods]
        seq += [self._vk(vk), self._vk(vk, up=True)]
        seq += [self._vk(VK[m], up=True) for m in reversed(mods)]
        self._send(*seq)

    def media(self, name):
        vk = MEDIA.get(name)
        if vk:
            self._send(self._vk(vk), self._vk(vk, up=True))

    def power(self, action):
        if action == "shutdown":
            subprocess.Popen(["shutdown", "/s", "/t", "10"], creationflags=NO_WINDOW)
        elif action == "restart":
            subprocess.Popen(["shutdown", "/r", "/t", "10"], creationflags=NO_WINDOW)
        elif action == "cancel":
            subprocess.Popen(["shutdown", "/a"], creationflags=NO_WINDOW)
        elif action == "lock":
            user32.LockWorkStation()
        elif action == "sleep":
            # args: hibernate=False, force=False, disableWakeEvents=False
            threading.Timer(1.0, lambda: ctypes.WinDLL("powrprof").SetSuspendState(0, 0, 0)).start()


def mac_for_ip(ip):
    """MAC address of the adapter that owns `ip` (needed by the phone for Wake-on-LAN)."""
    import ipaddress
    try:
        ipaddress.IPv4Address(ip)
        cmd = (f"(Get-NetAdapter -InterfaceIndex (Get-NetIPAddress -IPAddress '{ip}')"
               ".InterfaceIndex).MacAddress")
        out = subprocess.run(["powershell", "-NoProfile", "-Command", cmd], capture_output=True,
                             text=True, timeout=6, creationflags=NO_WINDOW).stdout.strip()
        if len(out.replace("-", "").replace(":", "")) == 12:
            return out.replace("-", ":")
    except (OSError, ValueError, subprocess.SubprocessError):
        pass
    return ""
