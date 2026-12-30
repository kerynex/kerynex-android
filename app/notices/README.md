# Android runtime notices

The catalog lists reviewed AAR and JAR files from the debug and release runtime classpaths. Each tab-separated line contains the Maven coordinate with its version, the notice source the SHA-256 digest of the unmodified archive and its scope. The release rows cover production dependencies. Debug rows cover additional tooling. A variant includes entries only for its resolved files. Multiple names may share a text, and a single name may have multiple texts.

| Source | What the application displays |
| --- | --- |
| archive | The archive’s own license and notice files under META-INF |
| apache | The [Apache 2.0 text](Apache-2.0.txt) for modules declaring that license in their POM or parent POM. This copy comes from META-INF/LICENSE.txt in jakarta.inject-api 2.0.1 |
| protobuf | The [upstream LICENSE](https://github.com/protocolbuffers/protobuf/blob/v36.0/LICENSE) for the protobuf-javalite and protobuf-kotlin-lite 4.36.0 artifacts |
| android-sdk, ml-kit | The terms name and URL from the module POM. These entries require a network connection to read the complete terms |
| camera | The archive license and the [libyuv license](https://android.googlesource.com/platform/external/libyuv/+/androidx-main/LICENSE). The camera-core 1.6.2 POM identifies libyuv. The [AndroidX build file](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/camera/camera-core/build.gradle) points to external/libyuv/LICENSE |

The build also reads third_party_licenses.json and third_party_licenses.txt wherever both are present. Names in that index describe other bundled components. They do not identify the license of the enclosing SDK.

## Updating a dependency

1. Run `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` and repeat for `debugRuntimeClasspath`. Review the resolved versions, including versions selected transitively.
2. Check each changed artifact against its repository and inspect its POM, parent declarations, licenses, notices and bundled components. Check the archive file itself before recording its SHA-256. Do not accept a new digest solely because it appears in a build error.
3. Update [runtime.tsv](runtime.tsv). Remove superseded rows only after both variants have stopped using the older version. Review the original text and attribution if a new dependency uses a different license or includes additional notices.
4. Rebuild both variants. Run the [release checks](../../README.en.md) on the APK and AAB and run the offline notice screen tests. Verify the name, version and text from the application.

The catalog covers identified runtime archives. Source distribution, attribution of artwork, native code and any separate terms still require review.
