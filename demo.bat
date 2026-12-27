@echo off
rem The filmed demonstrations of Kubo, all of them in one go. Double-click, start the recorder, nothing else to do.
rem F8 stops everything.
rem Options: demo.bat -Pfilm=power,house   demo.bat -Plang=fr   demo.bat -Ppace=1.2
rem          demo.bat -Ppick   to choose and start each film with a key
title Kubo demo
cd /d "%~dp0"
echo.
echo   Kubo demo: the whole screen is taken in a moment. F8 stops it.
echo.
call "%~dp0gradlew.bat" -q --console=plain :app:demo -PstopAfter %*
if errorlevel 1 (
  echo.
  echo   It did not start. What it said is just above.
  pause
)
