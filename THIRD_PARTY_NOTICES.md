# Third-party notices

The [MIT license](LICENSE) covers OfflineScroll's original code and vector artwork. Third-party components retain their own licenses. The app exposes the license texts under Settings → Open-source licenses.

## Files distributed with the source

| Component | License and origin |
| --- | --- |
| DM Sans variable font, upright | [SIL Open Font License 1.1](app/src/main/assets/licenses/DM-Sans-OFL.txt) · Copyright 2014 The DM Sans Project Authors · [Google Fonts source revision](https://github.com/google/fonts/tree/7ff85c87f93ea6cca5f41c69f2e4edcb90240f26/ofl/dmsans) |
| Gradle Wrapper 8.13, including launch scripts and JAR | [Apache License 2.0](app/src/main/assets/licenses/Apache-2.0.txt) · [Gradle](https://github.com/gradle/gradle/tree/v8.13.0) · [official checksums](https://gradle.org/release-checksums/) |

The wrapper JAR retains its embedded license. The distribution checksum is pinned in [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties).

## App dependencies

Gradle resolves these components at build time. The following groups use the [Apache License 2.0](app/src/main/assets/licenses/Apache-2.0.txt).

- [AndroidX](https://android.googlesource.com/platform/frameworks/support/) includes Activity, Core, Compose, Material 3, Lifecycle, SavedState, Startup and supporting libraries.
- [AndroidX Media3](https://github.com/androidx/media) includes the local player, data sources, extractors and UI.
- [Kotlin](https://github.com/JetBrains/kotlin), [coroutines](https://github.com/Kotlin/kotlinx.coroutines), [serialization](https://github.com/Kotlin/kotlinx.serialization) and [JetBrains annotations](https://github.com/JetBrains/java-annotations).
- [Guava](https://github.com/google/guava), including failureaccess and listenablefuture, and [JSpecify](https://github.com/jspecify/jspecify).

[In-app notices](app/src/main/assets/licenses/NOTICES.txt) include the runtime inventory supplied with the source. To verify a new build, run `./gradlew :app:writeRuntimeInventory` and compare `app/build/reports/runtime-inventory.txt` with that list. Review upstream licenses and notices when dependencies change.

## Build and test dependencies

The [Android Gradle plugin](https://android.googlesource.com/platform/tools/base/), Kotlin plugins and AndroidX test libraries use Apache 2.0. The test suite also uses the following components.

| Component | Terms |
| --- | --- |
| [JUnit 4.13.2](https://github.com/junit-team/junit4/tree/r4.13.2) | [EPL 1.0](licenses/JUnit.txt) |
| [Robolectric 4.16.1](https://github.com/robolectric/robolectric/tree/robolectric-4.16.1) | [MIT and Apache 2.0 for designated files](licenses/Robolectric.txt) |
| [Hamcrest Core 1.3](https://github.com/hamcrest/JavaHamcrest/tree/hamcrest-java-1.3) | [BSD 3-Clause](licenses/Hamcrest.txt) |
