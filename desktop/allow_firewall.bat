@echo off
rem Right-click this file and choose "Run as administrator"
net session >nul 2>&1 || (echo Please run as administrator. & pause & exit /b 1)
netsh advfirewall firewall delete rule name="PC Remote TCP" >nul 2>&1
netsh advfirewall firewall delete rule name="PC Remote UDP" >nul 2>&1
netsh advfirewall firewall add rule name="PC Remote TCP" dir=in action=allow protocol=TCP localport=50505 remoteip=localsubnet
netsh advfirewall firewall add rule name="PC Remote UDP" dir=in action=allow protocol=UDP localport=50506 remoteip=localsubnet
pause
