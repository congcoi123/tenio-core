@echo off
setlocal
where python >nul 2>nul
if errorlevel 1 (
    py -3 "%~dp0run-benchmarks.py" %*
) else (
    python "%~dp0run-benchmarks.py" %*
)
exit /b %errorlevel%
