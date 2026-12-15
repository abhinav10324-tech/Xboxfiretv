VORK GAMEPAD — NATIVE ANDROID SOURCE PROJECT
This is a native Android project source, not a compiled APK.

What it includes:
- Landscape touchscreen gamepad UI: ABXY, D-pad, dual analog sticks, LB/RB/LT/RT, View/Menu.
- Android Bluetooth HID Device profile integration and a generic HID gamepad report descriptor.
- Pair selection from Android's already-paired Bluetooth devices.
- Press/hold reports and analog axis reports.

Important compatibility caveats:
- Android exposes BluetoothHidDevice from API 28, but the device manufacturer must implement/support the HID Device profile. A device can run Android 14 and still lack working HID Device support.
- This implementation sends a generic Bluetooth HID gamepad report, not a certified Microsoft Xbox controller identity. Fire TV / Xbox Cloud Gaming compatibility is not guaranteed until tested on the actual tablet and Fire TV.
- The app must remain in foreground: Android automatically unregisters the HID app when it is no longer foreground.
- Pairing procedure: open Fire TV Settings > Controllers & Bluetooth Devices > Other Bluetooth Devices, then pair VORK Gamepad when it appears. Exact menu labels vary by Fire OS.
- To build an APK, open this folder as a project in Android Studio (or a compatible Android IDE), install Android SDK 35 and JDK 17, then Build > Build APK. This environment has not compiled or device-tested the APK.
- This project uses Android Bluetooth HID Device APIs. It does not depend on the earlier Python HTTP remote server.
