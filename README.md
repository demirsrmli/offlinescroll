# OfflineScroll

Swipe through videos stored on your Android device. Choose individual files or grant library access, filter by folder, and save favorites or private notes. The player works offline without an account. The app has English and Turkish interfaces.

**Android 8.0+ · Kotlin · Jetpack Compose · Media3**

<a href="https://play.google.com/store/apps/details?id=dev.offlinescroll.app"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get OfflineScroll on Google Play" width="200"></a>

## Choose a version

| Version | Android application ID | Installation |
| --- | --- | --- |
| [Google Play](https://play.google.com/store/apps/details?id=dev.offlinescroll.app) | `dev.offlinescroll.app` | Install the official release and receive updates through Google Play. |
| Community | `dev.offlinescroll.community` | Build from this repository. The launcher uses the open-source feed icon. |

Both versions can be installed side by side. Each keeps its own permissions, favorites, notes and history. Installing a community build leaves the Google Play installation in place.

## Run locally

Open the repository root in Android Studio. Install Android SDK Platform 36 and use JDK 21 for Gradle to run the full test suite. The build targets Java 17. The first sync downloads Gradle and dependencies.

| Task | macOS or Linux | Windows PowerShell |
| --- | --- | --- |
| Build a debug APK | `./gradlew :app:assembleDebug` | `.\gradlew.bat :app:assembleDebug` |
| Install on a connected device | `./gradlew :app:installDebug` | `.\gradlew.bat :app:installDebug` |
| Run unit and UI tests, then lint | `./gradlew :app:testDebugUnitTest :app:lintDebug` | `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug` |

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Debug and preview builds share the `.test` suffix and use the local debug key. Release builds are unsigned by default. No API credentials are needed.

## Privacy

The manifest removes internet and network state permissions. The app indexes accessible videos locally. Sharing grants the selected app temporary read access to one video. External links open in another app.

[Read the privacy policy in English or Turkish](https://demirsrmli.github.io/offlinescroll/OfflineScroll_Privacy_Policy%20%281%29.html). The same text is bundled with the app in [English](app/src/main/assets/privacy.txt) or [Türkçe](app/src/main/assets/privacy-tr.txt). Keep private media, notes, identifying logs and signing files out of issues and pull requests.

## License

The original source and project vector icons are available under the [MIT License](LICENSE). The community launcher icon adapts the feed icon. The license does not grant trademark rights or imply endorsement of forks.

See [third-party notices](THIRD_PARTY_NOTICES.md) for the font, libraries, build tools and test components.
