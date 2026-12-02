@echo off
rem Optional: builds dist\PCRemote.exe (needs internet once, for PyInstaller)
cd /d "%~dp0"
python -m pip install pyinstaller || (pause & exit /b 1)
python -m PyInstaller --onefile --noconsole --name PCRemote --icon icon.ico --add-data "icon.ico;." app.py
pause
