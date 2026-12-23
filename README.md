# Gesture Scroll

Gesture Scroll is an Android hands-free scrolling app prototype. It uses the front camera to detect hand movement and Android Accessibility gestures to swipe in the foreground app.

## Included
- CameraX front-camera analysis.
- MediaPipe Hand Landmarker.
- Camera foreground service so tracking can continue after leaving the app, when started while the app is visible.
- Movable floating GS control bubble; tap to pause/resume and drag to reposition.
- Accessibility Service swipe gestures for scrolling other apps.
- GitHub Actions debug APK build.

## Use
1. Install the APK and open Gesture Scroll.
2. Grant camera permission and the display-over-other-apps permission.
3. Open Android Accessibility settings and enable Gesture Scroll.
4. Return to the app and tap **Aktifkan kontrol tangan**.
5. Switch to another app. Show an open hand to arm tracking, move your hand up to scroll down or down to scroll up. Make a fist to pause.
6. Tap the floating GS bubble to pause/resume. Drag it to reposition.
7. Tap **Matikan kontrol** in Gesture Scroll to stop the camera service.

## Privacy and platform limits
Camera frames are processed on-device by MediaPipe; this project does not upload camera frames. Android shows an ongoing foreground-service notification while camera tracking is active. Camera access in the background is restricted by Android: start the service from the visible app, and the OS or device vendor may still stop it under battery or privacy controls. Some secure screens and apps that block accessibility gestures cannot be controlled.

The Accessibility Service is used only to dispatch the requested swipe gestures. The user must explicitly enable it in Android Settings.

## Build
GitHub Actions runs assembleDebug on pushes to main or manual workflow dispatch. The MediaPipe hand model is downloaded during the build and packaged into the APK.