<p align="center">
  <img src=".github/kerynex.svg" width="88" height="88" alt="Kerynex">
</p>

<h1 align="center">Kerynex Android</h1>

<p align="center">Chat, manage contacts and join groups on Android. The Kotlin client uses Kotlin-built Views and MVP for the UI, Rust and SQLite for local storage and WorkManager for background sync.</p>

<p align="center"><a href="README.md">简体中文</a> · English</p>

[Quick start](#quick-start) · [Connect your server](#connect-your-server) · [Repository guide](#repository-guide) · [Contributing](CONTRIBUTING.md)

Start a message with `/md ` to send Markdown. Replies and mentions keep their plain-text format.

## Quick start

**Toolchain** · JDK 21 · Android SDK 37 · NDK 28.2.13676358 · Buf CLI 1.76.0 · Rust 1.95.0 · cargo-ndk 4.1.2

Install the SDK and NDK in Android Studio. Install Buf and rustup on your PATH. The pinned protocol sources live in protocol/schema. The Android project can be checked out on its own. On Windows use the GNU Rust host toolchain or install the MSVC build tools.

```sh
rustup toolchain install 1.95.0 --profile minimal
rustup override set 1.95.0
rustup target add armv7-linux-androideabi aarch64-linux-android i686-linux-android x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
./gradlew generateProtocol
./gradlew :lib_core:testDebugUnitTest :app:testUniversalDebugUnitTest :app:assembleDebug :app:assembleUniversalDebugAndroidTest
```

The debug APK is at `app/build/outputs/apk/universal/debug/app-debug.apk`. Building the instrumentation APK does not run it. The app requires Android 8.0 (API 26) or later. On Windows use `gradlew.bat`.

Debug produces one universal APK. Release builds produce six APKs under app/build/outputs/apk, covering armeabi-v7a, arm64-v8a, x86, x86_64, both ARM architectures and all four architectures. Tagged releases publish only the universal APK. Settings → Manage cache lets users delete downloaded media without removing message history.

## Connect your server

The default endpoints are `https://kerynex.codectn.com` and `wss://kerynex.codectn.com/ws`. Sign in with your email and password. When email verification is enabled, you can also register, sign in or recover your password with an emailed code.

To use your own server, add the following properties to `local.properties` beside `settings.gradle.kts`. Preserve existing SDK settings, replace the reserved hosts with reachable addresses and rebuild.

```properties
kerynex.apiBaseUrl=https://api.example.invalid
kerynex.wsUrl=wss://gateway.example.invalid/ws
```

You can also set `KERYNEX_API_BASE_URL` and `KERYNEX_WS_URL`. Gradle properties take precedence over the environment, followed by `local.properties`. On an emulator, `localhost` points to the emulator itself. Keep credentials out of compiled settings.

If sign-in works but live updates fail, check the gateway host, port and `/ws` path from the device. Reinstall the debug build after changing its settings.

## File transfers

If the connection drops or storage returns a rate limit or temporary gateway error, downloads restart from the beginning using the same link. The client retries up to three times during the first minute while the link has more than two seconds left. If it expires, start the download again. Retrying large files uses additional bandwidth.

Uploads back off on HTTP 429. With a create-only signature, the client can also retry a lost connection or HTTP 408, 502, 503 or 504 up to three times. All retries reuse the original link and start at byte zero. The client allows at most eight retries in total, within the first minute and with more than two seconds left on the signature. A storage conflict stops the upload without confirming or sending it.

## Optional offline notifications

Live updates and history sync work without Firebase. Configure both Android and the server to receive system notifications while the app is offline.

1. Register the Android package `io.github.kerynex.android` in Firebase. Set the four build properties below locally and rebuild the app. These values become application resources. Keep service account credentials on the server.
2. Configure the worker with `fcm.enabled`, `fcm.project_id` and service account credentials for the same project. Match `fcm.package_name` to the app package. The single-host template disables push by default. Once delivery is ready, allow authenticated calls to the `PushService` registration and unregistration methods and remove `push` from `Kerynex-Disabled-Features`.
3. Sign in on a device with Google Play services and allow notifications. Move the app to the background and send a message from a second account. Check opening, marking as read and replying. Sign out or switch accounts and verify that old notifications and conversation shortcuts disappear.

| Build property | Firebase setting |
| --- | --- |
| `kerynex.firebaseApplicationId` | Firebase app ID |
| `kerynex.firebaseApiKey` | Android client API key |
| `kerynex.firebaseSenderId` | Sender ID |
| `kerynex.firebaseProjectId` | Project ID |

The app follows the [Firebase installation ID guide](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids) and uses `register()` with `onRegistered`. It registers again after sign-in and skips registration if the server explicitly disables push. Keep service account credentials out of the app. Offline device tests exercise callback dispatch and notification rendering. Test delivery separately.

### Push configuration for official APKs

Stable tags in the official repository use the following GitHub Actions secrets. Select the client matching the package name in the Android configuration downloaded from Firebase. The workflow checks all six APKs after resource shrinking and stops before signing or publishing if client values or messaging components are missing. Branch builds, pull requests and default local builds receive no official configuration.

| GitHub Actions secret | Field in google-services.json |
| --- | --- |
| `KERYNEX_FIREBASE_APPLICATION_ID` | `client_info.mobilesdk_app_id` |
| `KERYNEX_FIREBASE_API_KEY` | `api_key[].current_key` |
| `KERYNEX_FIREBASE_SENDER_ID` | `project_info.project_number` |
| `KERYNEX_FIREBASE_PROJECT_ID` | `project_info.project_id` |

All four values are readable in the distributed APK. Use only the Firebase Android client configuration. Only the worker needs service account credentials. Register the SHA-1 and SHA-256 fingerprints of the release certificate in Firebase and retain the same signing key for upgrades. Independent builds can omit all four settings or supply a complete configuration for a separate Firebase project.

## Run device tests

Use a dedicated, signed-out emulator. Notification tests change device state.

```sh
./gradlew connectedDebugAndroidTest
```

Run on API 26, 30, 33 and 36 with only the target emulator connected, the default font scale and 420 dpi. Check the report for failures, errors and skipped tests. Language tests check AppCompat and saved preferences below API 33 and system app locales from API 33 onward. Bubble screenshot tests check the tail direction and compare bubble pixels with and without the timestamp.

See the [app build script](app/build.gradle.kts) for signing and optional push configuration. Keep signing files, local properties and provider credentials private.

## Check release packages

On Linux or macOS, set `ANDROID_HOME` and install Android SDK Build Tools 36.0.0 and Python 3. These commands check both optimized packages for Protobuf message classes, reflective entry points and fields. Also test a signed release on a device to confirm that login options load, sign-in succeeds and messages travel in both directions.

```sh
./gradlew :app:assembleRelease :app:bundleUniversalRelease
python3 scripts/verify-abis.py app/build/outputs/apk
python3 scripts/verify-release.py app/build/outputs/apk/universal/release/*.apk app/build/outputs/bundle/universalRelease/*.aab
```

Search by library name or Maven coordinate under **Settings → About → Third-party notices**. The build matches each runtime archive to the [catalog](app/notices/runtime.tsv) by digest and collects standalone files and indexed notices for offline reading. Some entries only identify terms and link to them. Following those links requires a connection. Follow the [review steps](app/notices/README.md) when updating dependencies.

## Repository guide

| Path | Purpose |
| --- | --- |
| [`app/src/main/`](app/src/main/) | Application, UI and resources |
| [`lib_ktv/`](lib_ktv/) | Page stack, lifecycle and transitions |
| [`modules/`](app/src/main/java/io/github/kerynex/android/modules/) | Sign-in, conversations, groups and settings |
| [lib_core](lib_core/) | Rust transport, SQLite and Android integration |
| [`protocol/`](protocol/) | Java Lite messages and the Rust protocol descriptor |
| [`app/src/test/`](app/src/test/) | JVM tests |
| [`app/src/androidTest/`](app/src/androidTest/) | Android instrumentation tests |
| [`gradle/libs.versions.toml`](gradle/libs.versions.toml) | Dependency versions |

### Tracing a request

Kotlin passes requests through [KerynexNative](lib_core/src/main/java/io/github/kerynex/android/core/KerynexNative.java) to the [JNI entry point](lib_core/rust/android/src/lib.rs). The [Rust core](lib_core/rust/core/src/lib.rs) dispatches on `op`. The `rpc` handler sends Protobuf using [reqwest](lib_core/rust/core/src/network.rs), and `transfer` handles uploads and downloads. The [WebSocket gateway](lib_core/rust/core/src/gateway.rs) uses tokio-tungstenite and forwards the original push frame to the Android adapter.

A sent message appears in chat immediately. HTTP can supply the server ID first, or a WebSocket push can identify the pending message by conversation, sender and `client_message_id`. SQLite stores the confirmed message and removes the matching outbox entry in one transaction.

## Releases

Push a new stable `vMAJOR.MINOR.PATCH` tag to publish a [GitHub Release](https://github.com/kerynex/kerynex-android/releases) after the [workflow](.github/workflows/verify.yml) passes. Only the verified universal APK and `android.json` are public. Configure GitHub Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` and variable `ANDROID_SIGNER_SHA256` (hex certificate digest without colons). Keep an offline backup and reuse the same signing certificate for upgrades. The version code is major × 1,000,000 + minor × 1,000 + patch. Minor and patch must each be below 1,000.

Check the downloaded file against `SHA256SUMS` or verify its build provenance with the GitHub CLI.

```sh
gh attestation verify ./FILE --repo kerynex/kerynex-android
```

## Community

Project policies and issue forms are in Simplified Chinese.

[Contributing](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md) · [Security reporting](SECURITY.md)

## License

The source code and documentation are licensed under the [Mozilla Public License 2.0](LICENSE) (MPL-2.0). Third-party components retain their own licenses.

The license grants no trademark rights to the Kerynex name or logo. Please identify the publisher of any derivative distribution and avoid implying official endorsement.
