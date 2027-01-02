@echo off
setlocal
where python >nul 2>nul
if errorlevel 1 (
    py -3 "%~dp0run-live.py" %*
) else (
    python "%~dp0run-live.py" %*
)
exit /b %errorlevel%

