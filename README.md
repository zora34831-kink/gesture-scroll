# Gesture Scroll

Android app prototype for hands-free scrolling using the front camera.

## Included in this initial build
- Front-camera preview powered by CameraX.
- Hand landmark tracking with MediaPipe Hand Landmarker.
- Vertical hand movement mapped to swipe gestures.
- Android Accessibility Service integration for swipe gestures.
- GitHub Actions workflow that builds and uploads a debug APK artifact.

## Build
Push to `main` or manually run the **Android APK** workflow in GitHub Actions. The MediaPipe hand model is downloaded during the Gradle build and is not committed to this repository.

## Permissions
Camera permission is required for hand tracking. The Accessibility Service must be enabled manually in Android Settings before gestures can control the screen.

## Current limitation
This prototype tracks the hand while the app is open. App-wide background tracking with a camera foreground service and floating overlay is not implemented yet, so this is not yet the finished cross-app release.
