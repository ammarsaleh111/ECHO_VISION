# Echo Vision v2

Echo Vision is a mobile page reader in development for blind and low-vision students. The first Android milestone guides the capture of single printed sheets in Arabic and English. It checks framing, lighting and sharpness, gives retake guidance, and crops accepted photos to the page. Page reading and iOS support are later milestones.

## Run the Android capture prototype

Use JDK 17, Android SDK platform 36, Android SDK build tools 35.0.0, and platform-tools. Set `ANDROID_HOME` to the Android SDK directory or open the repository in Android Studio and let it configure the SDK. Put the SDK's platform-tools directory on `PATH` for the install script. The Gradle wrapper downloads the pinned Gradle version and dependencies on its first run.

- Run `./run.sh build` to produce `app/build/outputs/apk/debug/app-debug.apk`.
- Run `./run.sh check` to run JVM tests and Android lint.
- Run `./run.sh install` with one Android 8 or later device connected and USB debugging enabled. On Windows, use `gradlew.bat :app:assembleDebug` or install from Android Studio.

The app uses the device language. An installed local TTS voice speaks guidance when TalkBack's touch exploration is off. TalkBack reads controls and status when enabled. The app uses system haptics and basic audio cues when the corresponding settings and hardware allow. Camera frames and photos are processed in memory.

## Try the capture flow

1. Put a printed page on a surface that contrasts with the sheet. Open Echo Vision and choose **Allow camera** if prompted.
2. Hold the back camera above the sheet. Follow the guidance. Use **Repeat guidance** to hear it again and **Turn light on** if available and the page is dark.
3. Choose **Capture page** once the page is framed. To try hands-free capture, turn on **Automatic capture** and hold position while the app checks for stability.
4. If the app asks for a retake, follow the spoken reason and try again. A failed shot turns automatic capture off. Turn it on again to retry hands-free. When it announces the photo was captured and cropped, choose **Take another photo** to start again.

## Research, design and scope

- [Research and decisions](docs/research.md)
- [Architecture, interaction and evaluation design](docs/architecture.md)

The universal debug APK is about 140 MB with native libraries for four CPU architectures. Capture thresholds are provisional. Bright white areas can trigger glare warnings and sparse pages can trigger sharpness warnings. The contour detector works best with the whole sheet visible. Test direction cues, automatic capture, accessibility focus, Arabic voices and the quality checks on real phones before relying on the prototype. The next implementation milestone adds bilingual printed text and simple reading order.
