@echo off
setlocal
cd /d "%~dp0"

echo.
echo === Public Complaint Intelligence - project launcher ===
echo.

REM Start WAMP and ensure its MySQL service is running before using this launcher.
REM This script deliberately does not start XAMPP or stop any MySQL service.
netstat -ano | findstr /R ":3306 .*LISTENING" >nul 2>&1
if errorlevel 1 (
    echo [ERROR] MySQL is not listening on port 3306.
    echo         Start WAMP, wait until its MySQL service is running, then retry.
    pause
    exit /b 1
)
echo [ok] MySQL is listening on port 3306. The backend will validate its configured schema.

REM Locate Maven without assuming one machine-specific installation path.
set "MVN="
for /f "delims=" %%M in ('where mvn.cmd 2^>nul') do if not defined MVN set "MVN=%%M"
if not defined MVN if exist "%USERPROFILE%\tools\apache-maven-3.9.11\bin\mvn.cmd" set "MVN=%USERPROFILE%\tools\apache-maven-3.9.11\bin\mvn.cmd"
if not defined MVN if exist "C:\Program Files\Apache\maven\bin\mvn.cmd" set "MVN=C:\Program Files\Apache\maven\bin\mvn.cmd"
if not defined MVN if exist "C:\apache-maven\bin\mvn.cmd" set "MVN=C:\apache-maven\bin\mvn.cmd"

REM Start the backend only if its health endpoint is not already responding.
netstat -ano | findstr /R ":8080 .*LISTENING" >nul 2>&1
if errorlevel 1 goto backend_start
curl -s -m 3 http://localhost:8080/api/health | findstr /C:"public-complaint-backend" >nul 2>&1
if not errorlevel 1 goto backend_ok
echo [ERROR] Port 8080 is occupied, but it is not the expected project backend.
echo         Stop the unrelated process or configure SERVER_PORT, then retry.
pause
exit /b 1

:backend_start
if not defined MVN (
    echo [ERROR] Maven was not found.
    echo         Install Maven or add mvn.cmd to PATH, then retry.
    pause
    exit /b 1
)
echo [start] Starting Spring Boot backend...
start "PC-Backend" /MIN cmd /c ""%MVN%" -f "%~dp0backend\pom.xml" spring-boot:run > "%~dp0backend\backend-run.log" 2>&1"
echo        Waiting for http://localhost:8080/api/health ...
set /a tries=0
:wait_backend
timeout /t 3 /nobreak >nul
curl -s -m 3 http://localhost:8080/api/health | findstr /C:"public-complaint-backend" >nul 2>&1
if not errorlevel 1 goto backend_ok
set /a tries+=1
if %tries% LSS 30 goto wait_backend
echo [ERROR] Backend did not become healthy - see backend\backend-run.log
echo         Check DB_URL, DB_USERNAME, DB_PASSWORD and database/schema_setup.sql.
pause
exit /b 1

:backend_ok
echo [ok] Backend is responding: http://localhost:8080/api/health

REM Serve the static frontend without browser caching during development.
netstat -ano | findstr /R ":50062 .*LISTENING" >nul 2>&1
if errorlevel 1 (
    echo [start] Starting frontend server on port 50062...
    start "PC-Frontend" /MIN python "%~dp0tools\noserve.py"
    timeout /t 2 /nobreak >nul
)
netstat -ano | findstr /R ":50062 .*LISTENING" >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Frontend server did not start. Verify Python is on PATH.
    pause
    exit /b 1
)
echo [ok] Frontend is serving on port 50062.

echo.
echo === Ready ===
echo   Frontend: http://localhost:50062/landing.html
echo   Backend:  http://localhost:8080/api/health
echo   Demo account guide: database\DEMO_ACCOUNTS.md
echo.
start "" "http://localhost:50062/landing.html"
endlocal
