@echo off
setlocal
if exist "%LOCALAPPDATA%\Programs\Python\Python313\python.exe" (
    "%LOCALAPPDATA%\Programs\Python\Python313\python.exe" -X utf8 "%~dp0moblab.py" %*
) else (
    py -3.13 -X utf8 "%~dp0moblab.py" %*
)
exit /b %errorlevel%
