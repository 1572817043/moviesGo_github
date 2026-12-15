@echo off

set PATH=C:\Program Files\nodejs;%PATH%

echo ========================================
echo   在线电影购票系统 - 前端启动
echo ========================================

if not exist "%~dp0frontend\node_modules" (
    echo First run: installing dependencies...
    cd /D "%~dp0frontend"
    call npm install
    cd /D "%~dp0"
)

echo Starting Frontend (port 5173)...
start "Frontend" cmd /k "cd /D %~dp0frontend && set PATH=C:\Program Files\nodejs;%%PATH%% && npm run dev"

echo ========================================
echo Done. Open http://localhost:5173 when ready.
echo Admin login: Admin / 123456
echo Backend: cd backend ^&^& mvn spring-boot:run
echo ========================================
pause
