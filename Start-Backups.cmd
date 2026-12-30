@echo off
cd /d "%~dp0"
python -u receiver.py
if errorlevel 1 pause
