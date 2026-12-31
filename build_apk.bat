@echo off
rem Builds the phone APK (arm64-v8a) into dist\.
rem   build_apk.bat              optimised release build
rem   build_apk.bat debug        debug build
rem   build_apk.bat universal    release build that also runs on PC emulators (x86_64)
rem   build_apk.bat --stub ...   the same without llama.cpp and sherpa-onnx, for a quick look at the screens
setlocal EnableDelayedExpansion
cd /d "%~dp0"

set "STUB=false"
if "%~1"=="--stub" (set "STUB=true" & shift)
set "KIND=%~1"
if "%KIND%"=="" set "KIND=release"
if "%KIND%"=="release"   (set "TASK=assembleArm64Release"     & set "DIR=arm64\release"     & set "NAME=AssessForge_Pro_Edge_Release")
if "%KIND%"=="debug"     (set "TASK=assembleArm64Debug"       & set "DIR=arm64\debug"       & set "NAME=AssessForge_Pro_Edge_Debug")
if "%KIND%"=="universal" (set "TASK=assembleUniversalRelease" & set "DIR=universal\release" & set "NAME=AssessForge_Pro_Edge_Universal")
if not defined TASK (call :fail "unknown build '%KIND%'. Use release, debug or universal." & exit /b 1)

rem ---------- tools ----------
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java"
"%JAVA%" -version >nul 2>&1 || (call :fail "Java not found. Install JDK 17 or newer, for example from https://adoptium.net, and set JAVA_HOME." & exit /b 1)
set "JAVA_MAJOR=0"
for /f tokens^=2^ delims^=.^" %%v in ('""%JAVA%" -version 2^>^&1" ^| findstr /i "version"') do if "!JAVA_MAJOR!"=="0" set "JAVA_MAJOR=%%v"
if !JAVA_MAJOR! LSS 17 (call :fail "Java !JAVA_MAJOR! found, but the build needs 17 or newer." & exit /b 1)

if not defined ANDROID_HOME if defined ANDROID_SDK_ROOT set "ANDROID_HOME=%ANDROID_SDK_ROOT%"
if not defined ANDROID_HOME if exist "%LOCALAPPDATA%\Android\Sdk" set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
if not exist "%ANDROID_HOME%" (call :fail "Android SDK not found. Install Android Studio, or set ANDROID_HOME." & exit /b 1)

for /f "tokens=3" %%v in ('findstr /b /c:"ndk = " gradle\libs.versions.toml') do set "NDK=%%~v"
for /f "tokens=3" %%v in ('findstr /b /c:"cmake = " gradle\libs.versions.toml') do set "CMAKE=%%~v"
set "MISSING="
if not exist "%ANDROID_HOME%\ndk\%NDK%" set MISSING=!MISSING! "ndk;%NDK%"
if not exist "%ANDROID_HOME%\cmake\%CMAKE%" set MISSING=!MISSING! "cmake;%CMAKE%"
if defined MISSING (
  set "MANAGER="
  for /d %%d in ("%ANDROID_HOME%\cmdline-tools\*") do if exist "%%d\bin\sdkmanager.bat" set "MANAGER=%%d\bin\sdkmanager.bat"
  if not defined MANAGER (call :fail "missing: !MISSING!. Install them in Android Studio: SDK Manager, SDK Tools, Show Package Details." & exit /b 1)
  echo Installing !MISSING!
  call "!MANAGER!" !MISSING! || exit /b 1
)
if "%STUB%"=="false" (where git >nul 2>&1 || (call :fail "git not found. It is needed to fetch llama.cpp." & exit /b 1))

rem ---------- build ----------
set "SIGNED=release-signed"
for %%n in (KEYSTORE_FILE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD) do if not defined %%n set "SIGNED=debug-signed"
if "%KIND%"=="debug" set "SIGNED=debug-signed"
if "%SIGNED%"=="debug-signed" echo Signing with the public debug key. For your own key, see signing\README.md.

call gradlew.bat ":app:%TASK%" "-PUSE_STUB_NATIVE=%STUB%" || exit /b 1

if not exist dist mkdir dist
set "APK="
for %%f in ("app\build\outputs\apk\%DIR%\*.apk") do set "APK=%%f"
if not defined APK (call :fail "the build made no APK" & exit /b 1)
set "OUT=%NAME%_%SIGNED%.apk"
if "%STUB%"=="true" set "OUT=%NAME%_no-ai_%SIGNED%.apk"
copy /y "%APK%" "dist\%OUT%" >nul || exit /b 1
for /f "skip=1 delims=" %%h in ('certutil -hashfile "dist\%OUT%" SHA256') do if not defined HASH set "HASH=%%h"
set "HASH=%HASH: =%"
>"dist\%OUT%.sha256" echo %HASH%  %OUT%
echo Done: dist\%OUT%
echo SHA-256 %HASH%
exit /b 0

:fail
echo ERROR: %~1 1>&2
exit /b 1
