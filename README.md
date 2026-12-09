# Echo Vision v2

Echo Vision helps blind and low-vision students listen to their Arabic, English, or mixed-language study pages. It reads captured pages and PDFs on the device, announces a page overview, and lets students move through blocks and captured pages. Android also offers guided camera capture, ruled-table extraction, and a limited offline line-chart detector. Optional online descriptions use an analysis server you configure.

## Run on Android

Install Android Studio or the Android command-line tools, JDK 17, Android SDK Platform 36, Build-Tools 35.0.0, and Platform-Tools. Set `JAVA_HOME` and `ANDROID_HOME`. For installation from the command line, put the SDK's `platform-tools` directory on `PATH` and connect an Android 8 or later device with USB debugging enabled.

```sh
./run.sh build
./run.sh check
adb devices
./run.sh install
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` and choose your device in Android Studio. You can also run `gradlew.bat :app:installDebug`, then open Echo Vision on the phone. With an emulator or device connected, run `./gradlew :app:connectedDebugAndroidTest` for the native OCR and table tests.

The first build downloads dependencies. Once installed, capturing, OCR, navigation, and speech with installed voices work offline. The universal debug APK includes native libraries for multiple CPU architectures.

## Run on iPhone

Use macOS, Xcode, and XcodeGen. A physical phone is required for the VisionKit scanner. The simulator can build the app and open imported page images.

```sh
brew install xcodegen
xcodegen generate --spec ios/project.yml
open ios/EchoVision.xcodeproj
```

For a simulator build, run `./run.sh ios`. To run on a phone, choose your development team in Signing & Capabilities, select the device, and press Run. Xcode may require a bundle identifier unique to your signing team. The app needs iOS 17 or later.

## Optional visual analysis server

The app starts with local analysis. To request an online description, run the service using Python 3.10 or later and a Gemini model that supports image inputs and structured output. Keep the model key on the server.

```sh
export GEMINI_MODEL='your-supported-model-id'
export ECHO_ACCESS_TOKEN="$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')"
./run.sh server
```

Supply `GEMINI_API_KEY` through your hosting service's secret manager or your local shell environment before starting. Use HTTPS and forward only `POST /v1/analyze` to the service at `127.0.0.1:8765`. Set the reverse proxy body limit to 3 MB, allow streaming without buffering, and keep request-body logging disabled. `ECHO_HOST`, `ECHO_PORT`, and `ECHO_HOURLY_LIMIT` can be set through the server environment. The service defaults to 30 requests per hour and two simultaneous jobs. [Gemini structured output](https://ai.google.dev/gemini-api/docs/structured-output)

In the app, open **Analysis server** settings and provide your full HTTPS endpoint and the app access token. Choose **Describe visuals online** on the most recent capture and confirm the upload when prompted. Use your own or shareable materials until your organization has reviewed the configured provider's terms for student data. No provider account is needed for local reading.

## Project documents

- [Research and decisions](docs/research.md)
- [Architecture and interaction design](docs/architecture.md)
- [Evaluation report](docs/evaluation.md)
- [Accessible user guide](docs/user-guide.md)
- [Demo script](docs/demo.md)
- [Known limitations and roadmap](docs/roadmap.md)
- [Accessibility improvements and student pilot](docs/improvement-plan.md)

The bundled English and Arabic trained data come from Tesseract tessdata_fast 4.1.0. Its Apache 2.0 license is included with the models. [Upstream model release](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0)
