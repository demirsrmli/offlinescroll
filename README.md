# OfflineScroll

Swipe through videos stored on your Android device. Choose individual files or grant library access, filter by folder, and save favorites or private notes. The player works offline without an account. The app has English and Turkish interfaces.

**Android 8.0+ · Kotlin · Jetpack Compose · Media3**

## Run locally

Open the repository root in Android Studio. Install Android SDK Platform 36 and use JDK 21 for Gradle to run the full test suite. The build targets Java 17. The first sync downloads Gradle and dependencies.

| Task | macOS or Linux | Windows PowerShell |
| --- | --- | --- |
| Build a debug APK | `./gradlew :app:assembleDebug` | `.\gradlew.bat :app:assembleDebug` |
| Install on a connected device | `./gradlew :app:installDebug` | `.\gradlew.bat :app:installDebug` |
| Run unit and UI tests, then lint | `./gradlew :app:testDebugUnitTest :app:lintDebug` | `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug` |

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The community build uses `dev.offlinescroll.community`. Debug and preview builds share the `.test` suffix and use the local debug key. Release builds are unsigned by default. No API credentials are needed.

## Privacy

The manifest removes internet and network state permissions. The app indexes accessible videos locally. Sharing grants the selected app temporary read access to one video. External links open in another app.

Read the in-app privacy policy in [English](app/src/main/assets/privacy.txt) or [Türkçe](app/src/main/assets/privacy-tr.txt). Keep private media, notes, identifying logs and signing files out of issues and pull requests.

## License

The original source and project vector icons are available under the [MIT License](LICENSE). The community launcher icon adapts the feed icon. The license does not grant trademark rights or imply endorsement of forks.

See [third-party notices](THIRD_PARTY_NOTICES.md) for the font, libraries, build tools and test components.
