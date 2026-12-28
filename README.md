# iPuay CarPlay

Full Android Box experience over **Android Auto** using **Shizuku (UID 2000 `shell`)** — runs real installed native Android apps on your car head unit **without rooting** (keeps Samsung **Knox `0x0`** intact).

## Features (v1.0.0)
- **CarPlay Native App Launcher**: Displays real icons of all installed apps on your phone (`Favorites` + `All Apps` tabs) inside a full-width dark automotive launcher.
- **Privileged Public VirtualDisplay (`CarPlayPrivilegedService`)**: Creates a locked-landscape public `VirtualDisplay` via Shizuku AIDL Binder and auto-scales DPI to Tablet Mode (`>= 620dp`) so YouTube and native apps render in landscape tablet layout with working Back navigation.
- **Low-Latency Touch & Key Injection**: Direct `InputManager.injectInputEvent` Binder injection (< 5ms) with continuous drag scrolling and `SOURCE_KEYBOARD` Back key support.
- **Auto-Disable YouTube PiP**: Automatically suppresses distracting YouTube PiP popups while projected to the car screen, and restores normal PiP behavior when disconnected.
- **Phone Companion App (`MainActivity`)**: 1-tap Shizuku permission grant, Car Screen DPI tuner, installed app search, favorite pinning (`★/☆`), and remote launch to car screen.

## Requirements & Setup
1. Install [Shizuku](https://github.com/RikkaApps/Shizuku/releases/latest) on your Android device and start it (via Wireless Debugging or ADB).
2. Enable multi-display resizable activities:
   ```bash
   adb shell settings put global force_resizable_activities 1
   adb shell settings put global enable_freeform_support 1
   ```
3. Build & install with Play Store as the installer package:
   ```bash
   adb install -r -i com.android.vending app/build/outputs/apk/debug/app-debug.apk
   ```
4. Enable **Developer Mode > Unknown sources** in Android Auto Settings on your phone.
5. Open **iPuay CarPlay** on your phone and grant Shizuku permission.
