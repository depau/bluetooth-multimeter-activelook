# Bluetooth DMM ActiveLook Telemetry Bridge

A modern, premium Android application that connects to a Bluetooth Digital Multimeter (DMM) and streams real-time measurements directly to ActiveLook AR glasses.

## Features
- **GATT DMM Client**: Automatically scans and connects to Bluetooth DMM devices. Decodes parsed measurement values, units, and active display state indicators in real-time.
- **ActiveLook Integration**: Connects to ActiveLook AR smart glasses and renders values, units, and status indicators in high-fidelity.
- **Robust Background Operation**: Uses a Foreground Service with `connectedDevice` type and `WakeLock` to keep streaming measurements and logging events even when the phone screen is off.
- **Auto Reconnect**: Automatically recovers GATT connections for both DMM and glasses on unexpected disconnections using safe handler schedules.
- **Material 3 UI**: Clean, modern dark-themed dashboard mimicking a professional digital multimeter LCD, with badge states and a neon console log displaying live system feed events.

## Tech Stack
- Jetpack Compose
- Kotlin Coroutines & Flow
- ActiveLook SDK
- Android Bluetooth Low Energy APIs

## Setup & Deployment
1. Run `./gradlew assembleDebug` to build the application package.
2. Install the resulting `app-debug.apk` to a physical Android device.
3. Grant Bluetooth and notification permissions.
4. Turn on the DMM and glasses, then tap "Connect".
