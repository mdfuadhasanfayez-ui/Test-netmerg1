# NetMerge (Android Kotlin Project)

Parallel **Wi-Fi + Mobile Data** downloader using Android's `ConnectivityManager.requestNetwork()` to keep both interfaces active and split HTTP `Range` downloads across both connections simultaneously.

## How to Build the `.apk`
1. Extract `NetMergeAndroid.zip`.
2. Open the `NetMergeAndroid` folder in **Android Studio** (Koala / Ladybug or newer).
3. Wait for Gradle Sync to finish.
4. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
5. Your installable APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

## Notes
- Both **Wi-Fi** and **Mobile Data** must be switched on in Android Settings for dual-path merging.
- If a server does not support HTTP `Accept-Ranges: bytes` (or only one network is active), the app automatically falls back to a single-path download.
- This project merges downloads inside the app without root or a remote VPN server.
