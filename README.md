# Photo Swipe for Android

A small Android app for reviewing your gallery one photo at a time.

## Features
- Swipe left or tap **Keep** to keep a photo.
- Swipe right or tap **Delete** to mark it for deletion.
- Undo the last choice.
- Review the marked count.
- Press **Delete marked** to open Android's system confirmation. Nothing is permanently deleted merely by swiping.

## Build an installable APK
1. Open this repository in Android Studio.
2. Let Android Studio install the required Android SDK and sync Gradle.
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Find the APK at `app/build/outputs/apk/debug/app-debug.apk`.
5. Transfer the APK to your Android phone, open it, and allow installation when Android asks.

Or use the **Actions** tab and run **Build Android APK**. Download the `PhotoSwipe-debug-apk` artifact from the completed workflow.

Minimum Android version: Android 11 (API 30). Target SDK: 35.

## Permissions and privacy
Photo Swipe requests access to images on your device so it can display them. It has no internet permission and does not upload photos. Android displays a system confirmation before marked photos are deleted.
