@echo off
cd /d "%~dp0"
py -m pip install -q minecraft-launcher-lib
py launcher.py
