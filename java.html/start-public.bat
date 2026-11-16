@echo off
chcp 936 >nul
title 烟雨阁-公网通道(5173 转 https)
cd /d "%~dp0"

echo ============================================================
echo   离恨烟 . 烟雨阁 -- 公网访问通道
echo ------------------------------------------------------------
echo   用途：把本机 http://127.0.0.1:5173 映射成公网 https 地址，
echo         任何人（不限网络）点开都能登录、注册，
echo         注册数据依旧写入本机 MySQL（库 boonie 表 app_user）。
echo   前提：先双击 start-all.bat，确认后端 9090 与前端 5173 在线。
echo   注意：地址每次启动都会变，关掉本窗口即断开公网通道；
echo         地址同时写入根目录「公网地址.txt」，方便复制。
echo ============================================================
echo.

netstat -ano | findstr /C:":5173 " | findstr "LISTENING" >nul 2>&1
if errorlevel 1 (
    echo [错误] 前端 5173 未运行，请先双击 start-all.bat
    echo.
    pause
    exit /b 1
)

where node >nul 2>&1
if errorlevel 1 (
    echo [错误] 未找到 node 命令，无法启动公网通道
    pause
    exit /b 1
)

node "%~dp0tools\public-tunnel.js"

echo.
echo [结束] 公网通道已退出。
pause
