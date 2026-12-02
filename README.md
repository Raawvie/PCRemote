<div align="center">

<img width="256" height="256" alt="icon" src="desktop/icon.png" />

# PC Remote

**Control your Windows PC from your Android phone over Wi-Fi.**
Use your phone as a touchpad, keyboard, volume and media remote, and power button. No cloud, no account, no internet needed.

![Python](https://img.shields.io/badge/Python-3.9%2B-3776AB?logo=python&logoColor=white)
![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Platform](https://img.shields.io/badge/PC-Windows-0078D6?logo=windows&logoColor=white)
![Dependencies](https://img.shields.io/badge/Dependencies-none-brightgreen)

</div>

---

## Features

- **Touchpad** with natural gestures:
  - one finger moves the pointer, a tap is a left click
  - double-tap and hold to drag
  - two fingers scroll, a two-finger tap is a right click
  - three-finger tap is a middle click
  - dedicated left / middle / right mouse buttons below the pad, and an adjustable pointer speed
- **Keyboard** with two modes: a full PC layout (Esc, F1-F12, Tab, Ctrl, Win, Alt, arrows, PrtSc and more, with working shortcuts like `Ctrl+C`) and your phone's own keyboard for typing in any language
- **Remote page** with volume down / mute / up, previous / play-pause / next, and a big power button
- **Power controls:** shut down, restart, sleep, lock and cancel a pending shutdown. Dangerous actions ask for confirmation first
- **Wake-on-LAN:** turn the PC on from the phone. The app saves the PC's MAC address the first time you connect
- **Automatic discovery:** one tap finds your PC on the network, so you do not have to type its IP address
- **Pairing code:** the desktop app shows an 8-digit code, you enter it once on the phone. You can generate a new code at any time
- **Desktop app** with the pairing code, the PC's IP address, an activity log and a "Start with Windows" switch
- **Runs in the background:** the **Run in background** button (and the window's X button) hides the app in the system tray. It disappears from the taskbar and from `Alt+Tab`, but your phone keeps working. Click the tray icon to open it again, or right-click it for **Open PC Remote** / **Quit**. With "Start with Windows" the app starts straight in the tray
- **Auto-reconnect** when the connection drops or the app returns to the foreground
- **Local network only:** the PC rejects connections from outside your private network
- **Secure pairing:** the code is never sent over the network (a challenge-response signature is used), and 5 wrong tries lock that device out for a minute
- **No dependencies** to run the desktop app from source: it only uses Python's standard library

### How it works

| Part | Details |
|------|---------|
| Control | TCP port `50505`, newline-delimited JSON |
| Discovery | UDP port `50506` |
| Phone to PC | Mouse, keyboard, text, media keys and power commands |
| Wake-on-LAN | Magic packet sent from the phone |

---

## Getting started

### 1. Download the apps

Every push to `main` builds both apps automatically with GitHub Actions. Open the **Releases** page of this repository and download:

- `PCRemote.apk` for your phone
- `PCRemote.exe` for your Windows PC

To install the APK, allow "install unknown apps" for your browser or file manager when Android asks.

### 2. Start the desktop app

Run `PCRemote.exe`. It shows an 8-digit pairing code and your PC's IP address.

When you are done setting up, click **Run in background**. The window goes to the system tray (near the clock, you may need to click the `^` arrow), and your phone can still control the PC. To close the app completely, right-click the tray icon and choose **Quit**.

**First time only:** right-click `desktop/allow_firewall.bat` and choose **Run as administrator**. It opens the two ports (TCP `50505`, UDP `50506`) for your local network only.

### 3. Connect the phone

1. Make sure the phone and the PC are on the same Wi-Fi network
2. Open the phone app, go to **Settings**, tap **Find PC on this network** (or type the IP address)
3. Enter the 8-digit code and tap **Connect**

That's it. Use the **Remote**, **Touchpad** and **Keyboard** tabs to control your PC.

### Run the desktop app from source

Requires **Python 3.9 or newer** on Windows. Tkinter is included with the installer from [python.org](https://www.python.org/downloads/).

```bash
cd desktop
python app.py
```

On Windows you can also just double-click **`desktop/run.bat`**.

### Build the desktop `.exe` yourself

Double-click **`desktop/build_exe.bat`**. It installs PyInstaller and builds the program. When it finishes, you will find it at:

```
desktop/dist/PCRemote.exe
```

Equivalent manual command:

```bash
pip install pyinstaller
pyinstaller --onefile --noconsole --name PCRemote --icon icon.ico --add-data "icon.ico;." app.py
```

### Build the Android app yourself

Requires JDK 17, the Android SDK and Gradle 8.9 (or just open the `android` folder in Android Studio).

```bash
gradle -p android assembleDebug
```

The APK is created at `android/app/build/outputs/apk/debug/app-debug.apk`.

---

## Project structure

```
PCRemote/
├── desktop/                 # Windows app (Python + Tkinter)
│   ├── app.py               # main window, pairing code, autostart
│   ├── server.py            # TCP control server + UDP discovery + authentication
│   ├── winput.py            # Windows input: mouse, keyboard, media keys, power
│   ├── tray.py              # system tray icon (background mode)
│   ├── icon.ico / icon.png  # app icon
│   ├── run.bat              # run from source
│   ├── build_exe.bat        # one-click .exe build
│   └── allow_firewall.bat   # open the ports for the local network
├── android/                 # Android app (Java, no libraries)
│   └── app/src/main/java/ir/pcremote/
│       ├── MainActivity.java    # screens: remote, touchpad, keyboard, settings
│       ├── RemoteClient.java    # connection, pairing, discovery, Wake-on-LAN
│       ├── TouchpadView.java    # touchpad and gestures
│       ├── KeyboardPanel.java   # PC keyboard and phone keyboard input
│       ├── PowerButton.java     # custom power button
│       └── Ui.java              # shared colors and UI helpers
└── .github/workflows/build.yml  # builds APK + EXE and publishes a release
```

---

## Limitations

- The PC app runs on **Windows only**. The phone app is **Android only**
- The phone and the PC must be on the **same local network**. There is no remote access over the internet
- Wake-on-LAN needs to be enabled in your PC's BIOS and network adapter settings, and usually works over Ethernet more reliably than over Wi-Fi
- The phone needs to have connected to the PC once so it can learn the PC's MAC address
- On the phone's PC keyboard, long-press the Win key to send it alone (a short tap only works as a modifier, for shortcuts like `Win+D`)
- The APK from GitHub Actions is a **debug build**, signed with a debug key
- Generating a new pairing code disconnects every connected phone, and each phone has to enter the new code

---

<div align="center">

Developed with ❤️ By [Raawvie](https://github.com/Raawvie)

</div>
