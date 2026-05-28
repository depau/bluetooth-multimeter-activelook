# AI Agents Documentation - Multimeter Telemetry Bridge

This document details the architectural decisions and implementation history made by Antigravity to build this telemetry bridge.

## Architectural Decisions

### 1. `LogStateFlow` Console Feed
To convert the system console from a single line to a scrollable event history log without updating dozens of connection callbacks:
- Implemented `LogStateFlow` which implements `StateFlow<String>` and delegates to an underlying `MutableStateFlow`.
- Intercepts writes on the `value` property, prepends timestamp, logs to Android Logcat, appends to a 30-line rotating history buffer, and publishes the joined string.
- The Compose `ConsoleLog` component uses `LaunchedEffect(message)` to automatically scroll down to the newest log entries.

### 2. Watch Centering & Rendering Math
- **Font Constraints**: Built-in ROM fonts (`0x00`, `0x0A`) support alphanumeric characters, while custom flash fonts (`0x07`, `0x03`) only support numbers, minus signs, and dots.
- **Font Upgrades**: Swapped numbers to font `0x03` (64px) and shifted their baseline to $Y=145$ to align vertically in the top half. Status icons are shifted up to $Y=230$ and units to $Y=60$ using font `0x00` (24px) for full letter support.
- **DMM Text Center**: Text displays like "Auto" or "EF" are rendered centered as a single string using font `0x03` instead of numeric split formatting.

### 3. Connection Schedules
- Replaced unstable `Handler.postDelayed(Runnable, Object, long)` (API level 28+) with `Handler.postAtTime` combined with `SystemClock.uptimeMillis()` to guarantee backwards compatibility and clean memory releases back to Android 1.0.
