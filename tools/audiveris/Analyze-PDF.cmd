@echo off
if "%~1"=="" (
  echo Drag one PDF onto this file to analyze it for Folio.
  pause
  exit /b 1
)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0analyze-score.ps1" -ScoreFile "%~1"
pause
