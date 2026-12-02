"""PC Remote - desktop app (Windows). Run:  python app.py"""
import json
import os
import queue
import secrets
import socket
import sys
import tkinter as tk
import webbrowser
from tkinter import messagebox

if sys.platform != "win32":
    sys.exit("This version of PC Remote runs on Windows only.")

import ctypes
import winreg

from server import RemoteServer, TCP_PORT
from tray import TrayIcon
from winput import WindowsBackend, mac_for_ip

CONFIG_DIR = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), "PCRemote")
CONFIG = os.path.join(CONFIG_DIR, "config.json")
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"
# same design language as the phone app
BG, PANEL, KEY, EDGE = "#12151c", "#1c212c", "#2b3242", "#0a0c11"
FG, MUTED, AMBER, AMBER_EDGE, MINT = "#eef1f6", "#8992a6", "#ffb224", "#9c6a0c", "#3dd6a0"
AUTHOR_URL = "https://github.com/Raawvie"
WIDTH, HEIGHT = 820, 500

TEXT = {
    "running": "Ready for your phone", "code": "Pairing code",
    "code_help": "Enter these 8 digits in the phone app", "copy": "Copy", "copied": "Copied",
    "new_code": "New code", "ip": "This computer's IP address", "port": "Port",
    "offline": "Not connected to a network", "autostart": "Start with Windows",
    "activity": "Activity", "empty": "Nothing yet. Open the phone app and connect.",
    "background": "Run in background", "tray_tip": "PC Remote - running",
    "port_error": "Could not open the ports. Is the app already running?",
    "bad_code": "Wrong code from", "connected": "Phone connected:",
    "disconnected": "Phone disconnected:", "power": "Power command:", "bad_command": "Invalid command:",
}


def new_code():
    return "".join(secrets.choice("0123456789") for _ in range(8))


def load_config():
    try:
        with open(CONFIG, encoding="utf-8") as f:
            data = json.load(f)
        if not isinstance(data, dict):
            data = {}
    except (OSError, ValueError):
        data = {}
    if len(str(data.get("code", ""))) != 8:
        data["code"] = new_code()
    save_config(data)
    return data


def save_config(data):
    os.makedirs(CONFIG_DIR, exist_ok=True)
    with open(CONFIG, "w", encoding="utf-8") as f:
        json.dump(data, f)


def local_ips():
    ips = []
    try:  # the address used for the default route comes first (no packet is sent)
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("10.255.255.255", 1))
            ips.append(s.getsockname()[0])
    except OSError:
        pass
    try:
        ips += socket.gethostbyname_ex(socket.gethostname())[2]
    except OSError:
        pass
    return [i for i in dict.fromkeys(ips) if not i.startswith("127.")]


def launch_command():
    if getattr(sys, "frozen", False):
        return f'"{sys.executable}" --minimized'
    pyw = os.path.join(os.path.dirname(sys.executable), "pythonw.exe")
    exe = pyw if os.path.exists(pyw) else sys.executable
    return f'"{exe}" "{os.path.abspath(__file__)}" --minimized'


def autostart_enabled():
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, "PCRemote")
        return True
    except OSError:
        return False


def set_autostart(on):
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
        if on:
            winreg.SetValueEx(k, "PCRemote", 0, winreg.REG_SZ, launch_command())
        else:
            try:
                winreg.DeleteValue(k, "PCRemote")
            except FileNotFoundError:
                pass


class Window:
    """The whole window is drawn on one canvas, in 96-dpi units multiplied by `scale`."""

    def __init__(self, root, server, config):
        self.root, self.server, self.config = root, server, config
        self.history = []
        self.autostart = autostart_enabled()
        self.copied = False
        self.hide_cb = lambda: None   # set by main(): sends the window to the system tray
        self.scale = max(1.0, root.winfo_fpixels("1i") / 96)
        self.canvas = tk.Canvas(root, width=self.px(WIDTH), height=self.px(HEIGHT), bg=BG,
                                highlightthickness=0)
        self.canvas.pack()
        self.clicks = 0

    def t(self, key):
        return TEXT[key]

    def px(self, v):
        return int(round(v * self.scale))

    # ---------- drawing primitives ----------
    def box(self, x, y, w, h, r, fill, tags=()):
        x1, y1, x2, y2 = (self.px(v) for v in (x, y, x + w, y + h))
        r = self.px(r)
        points = [x1 + r, y1, x1 + r, y1, x2 - r, y1, x2 - r, y1, x2, y1, x2, y1 + r, x2, y1 + r,
                  x2, y2 - r, x2, y2 - r, x2, y2, x2 - r, y2, x2 - r, y2, x1 + r, y2, x1 + r, y2,
                  x1, y2, x1, y2 - r, x1, y2 - r, x1, y1 + r, x1, y1 + r, x1, y1]
        return self.canvas.create_polygon(points, smooth=True, fill=fill, outline="", tags=tags)

    def write(self, x, y, text, size=10, color=FG, bold=False, anchor="center", tags=(), underline=False):
        style = " ".join(s for s, on in (("bold", bold), ("underline", underline)) if on) or "normal"
        font = ("Segoe UI", -self.px(size * 4 / 3), style)   # negative = pixels
        return self.canvas.create_text(self.px(x), self.px(y), text=text, fill=color, font=font,
                                       anchor=anchor, tags=tags)

    def clickable(self, tag, command):
        self.canvas.tag_bind(tag, "<Button-1>", lambda e: command())
        self.canvas.tag_bind(tag, "<Enter>", lambda e: self.canvas.config(cursor="hand2"))
        self.canvas.tag_bind(tag, "<Leave>", lambda e: self.canvas.config(cursor=""))

    def key(self, x, y, w, h, text, command, active=False):
        self.clicks += 1
        tag = f"key{self.clicks}"
        self.box(x, y + 3, w, h, 9, AMBER_EDGE if active else EDGE, tag)
        self.box(x, y, w, h, 9, AMBER if active else KEY, tag)
        self.write(x + w / 2, y + h / 2, text, 10, BG if active else FG, True, tags=tag)
        self.clickable(tag, command)

    # ---------- layout ----------
    def draw(self):
        self.canvas.delete("all")
        self.canvas.config(cursor="")
        self.clicks = 0

        # header
        self.box(24, 20, 44, 44, 14, AMBER)
        self.canvas.create_arc(self.px(35), self.px(32), self.px(57), self.px(54), start=125, extent=290,
                               style="arc", outline=BG, width=self.px(4))
        self.canvas.create_line(self.px(46), self.px(28), self.px(46), self.px(42), fill=BG,
                                width=self.px(4), capstyle="round")
        self.write(82, 42, "PC Remote", 18, bold=True, anchor="w")
        self.key(396, 24, 152, 34, self.t("background"), lambda: self.hide_cb())
        self.box(560, 24, 236, 36, 18, PANEL)
        self.canvas.create_oval(self.px(578), self.px(37), self.px(588), self.px(47), fill=MINT, outline="")
        self.write(688, 42, self.t("running"), 10, MINT, True)

        # pairing code, one keycap per digit
        self.box(24, 84, 484, 214, 22, PANEL)
        self.write(266, 112, self.t("code"), 13, bold=True)
        self.write(266, 136, self.t("code_help"), 9, MUTED)
        for i, digit in enumerate(self.server.code):
            x = 44 + i * 55 + (14 if i >= 4 else 0)
            self.box(x, 160, 47, 66, 10, EDGE)
            self.box(x, 156, 47, 66, 10, KEY)
            self.write(x + 23.5, 189, digit, 24, AMBER, True)
        self.key(142, 244, 118, 34, self.t("copied" if self.copied else "copy"), self.copy, self.copied)
        self.key(272, 244, 118, 34, self.t("new_code"), self.regenerate)

        # address
        self.box(524, 84, 272, 104, 22, PANEL)
        self.write(660, 108, self.t("ip"), 9, MUTED)
        ips = local_ips()
        self.write(660, 138, ips[0] if ips else self.t("offline"), 18 if ips else 11, bold=True)
        others = "   ".join(ips[1:3])
        self.write(660, 168, others or f"{self.t('port')} {TCP_PORT}", 9, MUTED)

        # settings
        self.box(524, 198, 272, 100, 22, PANEL)
        self.write(544, 248, self.t("autostart"), 10, anchor="w", tags="auto")
        self.box(732, 236, 44, 24, 12, MINT if self.autostart else KEY, "auto")
        knob = 756 if self.autostart else 735
        self.canvas.create_oval(self.px(knob), self.px(239), self.px(knob + 18), self.px(257),
                                fill=FG, outline="", tags="auto")
        self.clickable("auto", self.toggle_autostart)

        # activity
        self.box(24, 312, 772, 142, 22, PANEL)
        self.write(44, 334, self.t("activity"), 12, bold=True, anchor="w")
        if not self.history:
            self.write(410, 392, self.t("empty"), 10, MUTED)
        for i, (event, detail) in enumerate(self.history[-4:]):
            self.write(44, 364 + i * 23, f"{self.t(event)} {detail}"[:100], 10,
                       FG if event == "connected" else MUTED, anchor="w")

        # credit: one baseline, pieces laid out left to right and centred as a whole
        import tkinter.font as tkfont
        parts = [("Developed with", MUTED, False), ("\u2665", "#FF4D5E", False),
                 ("by", MUTED, False), ("Raawvie", AMBER, True)]
        gaps = [6, 10, 6]   # space after each piece (px at 100%); the heart gets the wider one
        fonts = [tkfont.Font(family="Segoe UI Symbol" if t == "\u2665" else "Segoe UI",
                             size=-self.px(9 * 4 / 3), weight="bold" if b else "normal", underline=(t == "Raawvie"))
                 for t, _, b in parts]
        widths = [f.measure(t) for f, (t, _, _) in zip(fonts, parts)]
        total = sum(widths) + sum(self.px(g) for g in gaps)
        x = self.px(448) - total / 2
        for i, (t, color, bold) in enumerate(parts):
            tags = "author" if t == "Raawvie" else ()
            self.canvas.create_text(x, self.px(478), text=t, fill=color, font=fonts[i],
                                    anchor="w", tags=tags)
            x += widths[i] + (self.px(gaps[i]) if i < len(gaps) else 0)
        self.clickable("author", lambda: webbrowser.open(AUTHOR_URL))

    # ---------- actions ----------
    def copy(self):
        self.root.clipboard_clear()
        self.root.clipboard_append(self.server.code)
        self.copied = True
        self.draw()
        self.root.after(1500, self.reset_copy)

    def reset_copy(self):
        self.copied = False
        self.draw()

    def regenerate(self):
        self.config["code"] = self.server.code = new_code()
        save_config(self.config)
        self.server.disconnect_all()
        self.draw()

    def toggle_autostart(self):
        set_autostart(not self.autostart)
        self.autostart = autostart_enabled()
        self.draw()


def resource_path(name):
    base = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
    return os.path.join(base, name)


def main():
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)
    except (OSError, AttributeError):
        pass
    try:  # own taskbar identity, so Windows shows our icon instead of Python's
        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("ir.pcremote.desktop")
    except (OSError, AttributeError):
        pass

    root = tk.Tk()
    root.title("PC Remote")
    try:
        root.iconbitmap(default=resource_path("icon.ico"))
    except tk.TclError:
        pass
    root.configure(bg=BG)
    root.resizable(False, False)
    config = load_config()
    events = queue.Queue()
    server = RemoteServer(WindowsBackend(), config["code"],
                          log=lambda event, detail: events.put((event, detail)), mac_lookup=mac_for_ip)
    try:
        server.start()
    except OSError as e:
        messagebox.showerror("PC Remote", f"{TEXT['port_error']}\n{e}")
        return

    window = Window(root, server, config)
    window.draw()
    seen_ips = local_ips()

    # ---------- background mode (system tray) ----------
    tray_events = queue.Queue()
    tray = TrayIcon(resource_path("icon.ico"), TEXT["tray_tip"], tray_events.put)
    tray_ok = tray.start()

    def hide():
        if tray_ok:
            root.withdraw()      # gone from the taskbar and from Alt+Tab, the server keeps running
        else:
            root.iconify()       # no tray available: fall back to a normal minimize

    def show():
        root.deiconify()
        root.lift()
        root.focus_force()

    def quit_app():
        tray.stop()
        server.stop()
        root.destroy()

    def poll_tray():
        while not tray_events.empty():
            event = tray_events.get()
            if event == "open":
                show()
            elif event == "quit":
                quit_app()
                return
        root.after(150, poll_tray)

    window.hide_cb = hide

    def drain():
        changed = False
        while not events.empty():
            window.history.append(events.get())
            changed = True
        if changed:
            del window.history[:-50]
            window.draw()
        root.after(300, drain)

    def watch_network():
        nonlocal seen_ips
        now = local_ips()
        if now != seen_ips:
            seen_ips = now
            window.draw()
        root.after(5000, watch_network)

    drain()
    watch_network()
    poll_tray()

    # the X button goes to the background; without a tray icon there would be no way back, so it quits
    root.protocol("WM_DELETE_WINDOW", hide if tray_ok else quit_app)
    if "--minimized" in sys.argv:
        hide()
    root.mainloop()


if __name__ == "__main__":
    main()
