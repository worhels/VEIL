@echo off
node "%~dp0bridge.cjs" %1
if errorlevel 1 pause
