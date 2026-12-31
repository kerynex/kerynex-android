# Android runtime notices

The catalog lists reviewed AAR and JAR files from the debug and release runtime classpaths. Each tab-separated line contains the Maven coordinate with its version, the notice source the SHA-256 digest of the unmodified archive and its scope. The release rows cover production dependencies. Debug rows cover additional tooling. A variant includes entries only for its resolved files. Multiple names may share a text, and a single name may have multiple texts.

| Source | What the application displays |
| --- | --- |
| archive | The archive’s own license and notice files under META-INF |
| apache | The [Apache 2.0 text](Apache-2.0.txt) for modules declaring that license in their POM or parent POM. This copy comes from META-INF/LICENSE.txt in jakarta.inject-api 2.0.1 |
| glide | The [Glide 5.0.10 license and bundled third-party notices](https://github.com/bumptech/glide/blob/v5.0.10/LICENSE) for Glide, GIF decoder, disk cache and annotations |
| protobuf | The [upstream LICENSE](https://github.com/protocolbuffers/protobuf/blob/v37.1/LICENSE) for the protobuf-javalite 4.37.1 artifact |
| android-sdk | The terms name and URL from the module POM. These entries require a network connection to read the complete terms |
| camera | The archive license and the [libyuv license](https://android.googlesource.com/platform/external/libyuv/+/androidx-main/LICENSE). The camera-core 1.7.0 POM identifies libyuv. The [AndroidX build file](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/camera/camera-core/build.gradle) points to external/libyuv/LICENSE |

The build also reads third_party_licenses.json and third_party_licenses.txt wherever both are present. Names in that index describe other bundled components. They do not identify the license of the enclosing SDK.

The Rust notices in `native/index.tsv` cover the union of the four Android targets. The list follows `cargo tree --locked --target <triple> -e normal,no-proc-macro` in `lib_core`. Each row maps a crate version to the SHA-256 of a license text.

## Updating a dependency

1. Run `./gradlew :app:dependencies --configuration universalReleaseRuntimeClasspath` and repeat for `universalDebugRuntimeClasspath`. Review the resolved versions, including versions selected transitively.
2. Check each changed artifact against its repository and inspect its POM, parent declarations, licenses, notices and bundled components. Check the archive file itself before recording its SHA-256. Do not accept a new digest solely because it appears in a build error.
3. Update [runtime.tsv](runtime.tsv). Remove superseded rows only after both variants have stopped using the older version. Review the original text and attribution if a new dependency uses a different license or includes additional notices.
4. Rebuild both variants. Run the [release checks](../../README.en.md) on the APK and AAB and run the offline notice screen tests. Verify the name, version and text from the application.

The catalog covers identified runtime archives. Source distribution, attribution of artwork, native code and any separate terms still require review.

## Offline emoji

The two files under `app/src/main/assets/emoji` are self-contained. No download or generation step is needed for normal builds. The Noto PNGs and the Unicode index use the notices in `emoji.txt` and `Apache-2.0.txt`.

To refresh the pack, use Python 3.11 or later and the [pinned npm archive](https://registry.npmjs.org/emoji-datasource-google/-/emoji-datasource-google-16.0.0.tgz). Run `python scripts/package-emoji.py emoji-datasource-google-16.0.0.tgz` from the repository root. The script checks the archive digest. Copy both generated files together when updating another client.

Each UTF-8 TSV record stores the emoji, byte offset, PNG length and category icon. A dash in the last column marks a sequence only used inline. The pack concatenates original 64 × 64 PNGs. Android maps the uncompressed pack and reads individual images on demand.
