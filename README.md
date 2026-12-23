# Gesture Scroll

Gesture Scroll is an Android hands-free video navigation app. It uses the front camera to detect hand movement and Android Accessibility gestures to swipe in the foreground app. It also supports push-to-talk voice commands.

## Included
- CameraX front-camera analysis and on-device MediaPipe Hand Landmarker.
- Camera foreground service so tracking can continue after leaving the app, when started while the app is visible.
- Movable floating GS control bubble; tap to pause/resume and drag to reposition.
- Smoothed hand-position tracking with a deliberate movement threshold and cooldown to reduce accidental repeated swipes.
- Accessibility swipe gestures for navigating short-video feeds.
- Push-to-talk Voice Scroll using the microphone button.
- GitHub Actions debug APK build.

## Use hand tracking
1. Install the APK and open Gesture Scroll.
2. Grant camera permission and the display-over-other-apps permission.
3. Open Android Accessibility settings and enable Gesture Scroll.
4. Return to the app and tap **Aktifkan kontrol tangan**.
5. Switch to another app. Show an open hand to arm tracking, then move your hand up to go to the next video or down to return to the previous video. Make a fist to pause.
6. Tap the floating GS bubble to pause/resume. Drag it to reposition.
7. Tap **Matikan kontrol tangan** in Gesture Scroll to stop camera tracking.

## Use Voice Scroll
1. Tap **Mulai Voice Scroll**.
2. Grant microphone permission when Android asks.
3. Say **“Atas”** to return to the previous video, or **“Bawah”** to go to the next video.
4. Tap **Hentikan Voice Scroll** to stop listening.

Voice recognition uses the device's Android speech-recognition service. Recognition availability and accuracy depend on the installed speech service and device language settings. The microphone is only requested when the user starts Voice Scroll.

## Privacy and platform limits
Camera frames are processed on-device by MediaPipe; this project does not upload camera frames. Android shows an ongoing foreground-service notification while camera tracking is active. Voice commands are handled by the Android speech-recognition service and may use that service's own processing/privacy terms. Android may restrict camera use in the background or stop the service under battery/privacy controls. Some secure screens and apps that block accessibility gestures cannot be controlled. The Accessibility Service is used only to dispatch the requested swipe gestures; the user must explicitly enable it in Android Settings.

## Build
GitHub Actions runs `assembleDebug` on pushes to main or manual workflow dispatch. The MediaPipe hand model is downloaded during the build and packaged into the APK.
