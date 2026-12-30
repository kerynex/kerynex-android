<p align="center">
  <img src=".github/kerynex.svg" width="88" height="88" alt="Kerynex">
</p>

<h1 align="center">Kerynex Android</h1>

<p align="center">在 Android 上收发消息、管理联系人和群组。Kotlin 与 Jetpack Compose 构建界面，本地数据库和后台任务负责离线缓存与同步。</p>

<p align="center">简体中文 · <a href="README.en.md">English</a></p>

[快速开始](#快速开始) · [连接服务](#连接自己的服务) · [源码导览](#源码导览) · [贡献指南](CONTRIBUTING.md)

在聊天输入框中用 `/md 正文` 发送 Markdown。普通文字保持原样，回复和 @ 提及沿用文本消息格式。

## 快速开始

**开发环境** · JDK 21 · Android SDK 36 · Buf CLI

将依赖仓库放在同级目录 `../kerynex-proto/`。在 `kerynex-android/` 下执行以下命令。

```sh
./gradlew generateProtocol
./gradlew test assembleDebug assembleDebugAndroidTest
```

应用安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。构建测试 APK 不会自动执行设备测试。安装需要 Android 8.0（API 26）或更高版本。Windows 请用 `gradlew.bat`。

## 连接自己的服务

首次启动默认连接 `https://kerynex.codectn.com`，实时消息使用 `wss://kerynex.codectn.com/ws`。可使用邮箱和密码登录。服务开启邮件验证后，也可用邮箱验证码注册、登录或找回密码。

如需自建服务，在与 `settings.gradle.kts` 同级的 `local.properties` 中添加以下属性，保留已有的 SDK 设置。将示例域名换成设备可访问的服务地址，再重新构建。

```properties
kerynex.apiBaseUrl=https://api.example.invalid
kerynex.wsUrl=wss://gateway.example.invalid/ws
```

也可设置 `KERYNEX_API_BASE_URL` 和 `KERYNEX_WS_URL`。查找顺序为 Gradle 属性、环境变量、`local.properties`。模拟器中的 `localhost` 指向模拟器本身。设置会编入安装包，请勿嵌入凭据。

若能登录但收不到实时消息，先从设备侧确认网关域名、端口和 `/ws` 路径。更改构建配置后，重新安装调试包。

## 附件传输

下载遇到连接中断、限流或临时网关故障时，客户端会使用原链接从头重试，最多再试 3 次。只有在首分钟内、签名有效期还剩两秒以上时才会发起重试。若链接已过期，请重新点击下载。大文件重试会再次消耗流量。

上传遇到 429 时自动退避。若签名要求禁止覆盖，连接中断、408、502、503 或 504 也可触发最多 3 次重试。每次都使用原链接从头上传，所有重试合计最多 8 次，仅在首分钟且签名还剩两秒以上时发起。存储报告冲突时不会自动确认或发送消息。

## 可选的离线推送

未配置 Firebase 时，应用仍可通过实时连接和历史同步收取消息。若需要在应用离线时接收系统推送，请同时配置 Android 和服务端。

1. 在 Firebase 项目中注册 Android 应用，包名为 `io.github.kerynex.android`。在本地构建配置中提供下表四项，重新构建应用。这些值会进入应用资源。服务账号文件只能由服务端读取。
2. 在同一项目下配置服务端 worker 的 `fcm.enabled`、`fcm.project_id` 和服务账号凭据。检查设备包名与 `fcm.package_name` 一致。单机模板默认禁用推送。仅在服务就绪后，才允许已认证客户端访问 `PushService` 的三个接口，并从 `Kerynex-Disabled-Features` 中移除 `push`。
3. 在有 Google Play 服务的设备上登录并授予通知权限。将应用切到后台，用另一账号发送消息。核对通知点击、已读与回复，再退出或切换账号，确认旧通知和快捷方式已清除。

| 构建属性 | Firebase 设置 |
| --- | --- |
| `kerynex.firebaseApplicationId` | Firebase 应用 ID |
| `kerynex.firebaseApiKey` | Android 客户端 API 密钥 |
| `kerynex.firebaseSenderId` | 发件人 ID |
| `kerynex.firebaseProjectId` | 项目 ID |

客户端按 [Firebase 安装 ID 指南](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids)使用 `register()` 和 `onRegistered`。登录后会重新注册，服务明确禁用推送时跳过。不要把服务账号凭据放入客户端。设备测试可离线验证回调和通知界面，实际送达需单独测试。

## 运行设备测试

使用独立且未登录的模拟器。通知测试会写入测试状态并操作通知，请勿在日常使用的设备上执行。

```sh
./gradlew connectedDebugAndroidTest
```

建议覆盖 API 26、30、33 和 36。每次只连接待测模拟器，使用默认字号和 420 dpi。检查设备测试报告中的失败、错误和跳过数量。语言测试在 API 33 以下核对 AppCompat 和本地偏好，在更高版本核对系统的应用语言设置。Android 8.0 的气泡截图使用独立基准。

签名与可选推送配置见 [应用构建脚本](app/build.gradle.kts)。不要提交签名文件、私有属性或推送服务凭据。

## 检查发布包

在 Linux 或 macOS 上设置 `ANDROID_HOME` 并安装 Android SDK Build Tools 36.0.0 和 Python 3。下列命令会检查 APK 与 AAB 中的 Protobuf 消息类、反射方法和字段是否在 R8 优化后保留。还应在设备上用签名的发布包确认能加载登录方式、完成登录并收发消息。

```sh
./gradlew :app:assembleRelease :app:bundleRelease
python3 scripts/verify-release.py app/build/outputs/apk/release/*.apk app/build/outputs/bundle/release/*.aab
```

在「设置 → 关于 → 第三方声明」输入库名或 Maven 坐标，即可离线查阅随包声明。构建按归档摘要匹配[依赖清单](app/notices/runtime.tsv)，提取独立许可文件和按字节索引的第三方声明。部分组件只提供条款名称和链接，打开链接需要网络。更新依赖时请按[核对步骤](app/notices/README.md)同步清单。

## 源码导览

| 路径 | 用途 |
| --- | --- |
| [`app/src/main/`](app/src/main/) | 应用、界面和资源 |
| [`ui/screens/`](app/src/main/java/io/github/kerynex/android/ui/screens/) | 登录、会话、群组与设置页面 |
| [`protocol/`](protocol/) | 本地协议生成和 Kotlin 绑定 |
| [`app/src/test/`](app/src/test/) | JVM 测试 |
| [`app/src/androidTest/`](app/src/androidTest/) | Android 设备测试 |
| [`gradle/libs.versions.toml`](gradle/libs.versions.toml) | 依赖版本 |

## 版本发布

维护者推送新的稳定标签 `vMAJOR.MINOR.PATCH` 后，[工作流](.github/workflows/verify.yml)会在检查通过后创建 [GitHub Release](https://github.com/kerynex/kerynex-android/releases)。只公开验签通过的通用 APK 和 `android.json`。维护者须先配置 GitHub Actions 密钥 `ANDROID_KEYSTORE_BASE64`、`ANDROID_STORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 以及变量 `ANDROID_SIGNER_SHA256`（签名证书的 SHA-256 十六进制值，不含冒号）。请离线备份密钥库，后续版本沿用同一证书。版本号按主版本 × 1,000,000 + 次版本 × 1,000 + 补丁号生成 versionCode，次版本和补丁号均小于 1,000。

下载后可对照 `SHA256SUMS` 检查文件，或用下面的命令验证构建来源。

```sh
gh attestation verify ./FILE --repo kerynex/kerynex-android
```

## 参与项目

[贡献指南](CONTRIBUTING.md) · [行为准则](CODE_OF_CONDUCT.md) · [安全报告](SECURITY.md)

## 许可证

项目源码和文档采用 [Mozilla Public License 2.0](LICENSE)（MPL-2.0）。第三方组件遵循各自的许可证。

许可证不授予 Kerynex 名称或标志的商标权。发布衍生版本时，请清楚标明发布者，避免暗示获得官方认可。
