# Runner GT Android Fork Guide

Runner GT Android 是上游 [`yicheng47/runner-android`](https://github.com/yicheng47/runner-android) 的独立开源 fork，源码仓库位于 [`NewNoob2002/runner-android`](https://github.com/NewNoob2002/runner-android)，继续采用 GNU Affero General Public License v3.0（AGPL-3.0）许可并保留根目录 [`LICENSE`](../../LICENSE) 与上游版权署名。

该 fork 的目标是在与官方版 Runner Android 保持并存、独立发布更新并关闭上游遥测心跳的同时，尽量控制 diff 范围（保留 Kotlin 包名与 Gradle `namespace`），以便持续合并上游变更，并保持与官方 Runner 及 Runner GT 桌面端完全兼容。

## 1. 与上游 Runner Android 的差异表

| 维度 | 上游 Runner Android (`yicheng47/runner-android`) | Runner GT Android (`NewNoob2002/runner-android`) | 说明 |
|---|---|---|---|
| `applicationId` | `com.wycstudios.runner.android` | `com.newnoob.runnergt.android` | 支持与官方版同机并存安装，独立应用数据与 Keystore 隔离 |
| Kotlin 包名与 Gradle `namespace` | `com.wycstudios.runner.android` | `com.wycstudios.runner.android`（不变） | 最小化合并上游冲突；`AndroidManifest.xml` 中相对类名解析到 `namespace`，`Makefile` 的 `MAIN_ACTIVITY` 显式指向 `$(APP_ID)/com.wycstudios.runner.android.MainActivity` |
| 应用显示名 | `Runner` / `Runner Android` | `Runner GT` | 桌面图标、About 页面、首次启动标题及更新文案统一显示为 Runner GT |
| 并存隔离（Provider / Action / 权限） | `${applicationId}.fileprovider`；硬编码 `com.wycstudios.runner.android.*` 内部 Action 与 Keystore alias；无自定义 `<permission>` | `com.newnoob.runnergt.android.fileprovider`；所有内部 Service/Broadcast/DeepLink Action 与 Keystore alias 均绑定 `BuildConfig.APPLICATION_ID`；无自定义 `<permission>` | 与官方版安装、Provider authority、通知动作及密钥库均不冲突 |
| 应用内更新仓库与外部链接 | `yicheng47/runner-android`（Stable、Nightly、回退标签页、Issues） | `NewNoob2002/runner-android`（Stable、Nightly、回退标签页、Issues、仓库页） | 两个通道（`production` / `nightly`）独立检查 fork 的 GitHub Releases |
| 发布 APK 文件名匹配 | `runner-android-vX.Y.Z.apk`、`runner-android-nightly.<sha>.<stamp>.apk` | `runner-gt-android-vX.Y.Z.apk`、`runner-gt-android-nightly.<sha>.<stamp>.apk` | workflow 产出名与客户端解析正则严格一致，避免误拉取上游资产 |
| 安装前完整性与身份校验 | 仅校验 `SHA256SUMS.txt` | 保留常量时间 `SHA256SUMS.txt` 校验，并新增安装前 APK 包名（`packageName`）与签名证书（`SigningInfo.apkContentsSigners`）一致性校验 | 在下载校验阶段与 `AndroidApkInstaller` 启动系统安装器前双重校验，不匹配立即删除缓存 APK 并中止安装 |
| 每日活跃心跳 (`https://runnersh.dev/api/heartbeat`) | 正式/Nightly 签章构建默认开启（可选项关闭） | 编译期常量 `BuildConfig.ENABLE_HEARTBEAT = false` 整体关闭 | `TelemetryStore` 与 `OkHttpTelemetryHttpClient` 均受编译期常量拦截；Settings 与 Privacy 页面如实显示已在 Runner GT 中禁用，不生成也不发送 Install ID |
| 配对协议、Deep Link 与默认中转 | Companion v1（Noise + CPace）、`runner://pair`、`runner://hub/sign-in`、`https://runner.yeelinks.com.cn` | 完全保持不变 | 可同时配对并连接官方版与 GT 版桌面端（同机并存时外部点击 `runner://` 链接由 Android 系统选择器分发） |
| Release / Nightly CI 签名策略 | `release.yml` 缺 secrets 时退化为未签名构建；`nightly-on-merge.yml` 合并后总是触发 `nightly.yml` | `release.yml` 与 `nightly.yml` 仅从 GitHub Secrets 读取签名并在缺失时显式失败；`nightly-on-merge.yml` 在未配置 secrets 时直接跳过并成功退出 | 防止 fork 在配置好 secrets 前每次合并 `main` 都触发红色失败，同时保证手动或 tag 发布绝不会静默产出未签名包 |

## 2. 本地生成签名 Keystore

Android 要求同一 `applicationId` 的覆盖升级必须使用完全一致的签名证书。正式版（Stable）与 Nightly 通道共享同一把发布签名密钥，才能互相平滑升级并保留已配对主机与密钥库数据。

> [!CAUTION]
> 请务必将生成的 keystore 文件、keystore 密码、key alias 以及 key 密码妥善备份到加密密码管理器或受保护的离线存储中，切勿丢失，也绝对不要提交到 Git 仓库（`.gitignore` 已忽略 `*.jks`、`*.keystore` 与 `keystore.properties`）。一旦丢失发布 keystore，后续新版本将无法覆盖安装，所有已安装用户只能卸载重装并重新配对主机。

### 2.1 生成 PKCS12 Keystore

建议在仓库目录之外的安全目录生成发布密钥（示例使用 RSA 4096、SHA256withRSA、有效期 10000 天）：

```sh
mkdir -p ~/.secrets/runner-gt-android
chmod 700 ~/.secrets/runner-gt-android

keytool -genkeypair \
  -v \
  -storetype PKCS12 \
  -keystore ~/.secrets/runner-gt-android/runner-gt-release.jks \
  -alias runner-gt-release \
  -keyalg RSA \
  -keysize 4096 \
  -sigalg SHA256withRSA \
  -validity 10000

chmod 600 ~/.secrets/runner-gt-android/runner-gt-release.jks
```

### 2.2 记录证书指纹并生成 Base64 编码

生成后立即核对并记下证书 SHA-256 指纹，便于后续发布校验与用户核验：

```sh
keytool -list -v \
  -keystore ~/.secrets/runner-gt-android/runner-gt-release.jks \
  -alias runner-gt-release
```

将 keystore 编码为单行 Base64 字符串，用于配置 GitHub Secret `RUNNER_KEYSTORE_BASE64`（不要把输出保存到仓库中）：

```sh
# Linux
base64 -w 0 ~/.secrets/runner-gt-android/runner-gt-release.jks

# macOS
base64 -i ~/.secrets/runner-gt-android/runner-gt-release.jks | tr -d '\n'
```

如需在本地执行签名构建（`make release`），可在工作区根目录创建已被 `.gitignore` 忽略的 `keystore.properties`，或通过环境变量传入 `RUNNER_KEYSTORE_PATH`、`RUNNER_KEYSTORE_PASSWORD`、`RUNNER_KEY_ALIAS`、`RUNNER_KEY_PASSWORD`：

```properties
storeFile=/absolute/path/to/runner-gt-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=runner-gt-release
keyPassword=YOUR_KEY_PASSWORD
```

## 3. 所需 GitHub Actions Secrets

在 fork 仓库的 **Settings → Secrets and variables → Actions → Repository secrets** 中配置以下 4 个机密（名称必须完全一致）：

| Secret 名称 | 用途 |
|---|---|
| `RUNNER_KEYSTORE_BASE64` | 发布 keystore（`.jks` / `.keystore`）的单行 Base64 内容 |
| `RUNNER_KEYSTORE_PASSWORD` | keystore 存储密码（`-storepass`） |
| `RUNNER_KEY_ALIAS` | 签名密钥别名（例如 `runner-gt-release`） |
| `RUNNER_KEY_PASSWORD` | 私钥密码（PKCS12 格式下通常与 keystore 密码相同） |

在全部 4 个 secrets 配置完成前，`nightly-on-merge.yml` 在每次合并到 `main` 时会自动检测到缺少 secrets 并直接跳过分发（workflow 保持绿色），不会造成误报失败；而推送 `v*` 标签或手动触发 `release.yml` / `nightly.yml` 时，若缺少任意一个 secret，workflow 会立即明确报错并列出缺失的 secret 名称。

## 4. 发版步骤

### 4.1 发布前本地验证

在发布前先在本地使用 JDK 21 与 Android SDK 跑通构建、单测、Lint、16 KB 对齐与 APK 元数据检查：

```sh
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

./gradlew --max-workers=4 :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
bash scripts/verify-16k-apk.sh app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/37.0.0/aapt2" dump badging app/build/outputs/apk/debug/app-debug.apk | grep -E '^(package:|application-label:|launchable-activity:)'
```

确认输出中的 `package` 为 `com.newnoob.runnergt.android`、`application-label` 为 `Runner GT`。

### 4.2 发布正式版（Stable）

1. 确认 `main` 分支已包含待发布提交、CI 为绿色，且 4 个签名 secrets 已在 `NewNoob2002/runner-android` 配置完毕。
2. 创建并推送严格语义化版本标签 `vX.Y.Z`（例如 `v0.1.2`；客户端 Stable 通道仅接受 `vMAJOR.MINOR.PATCH` 正式版本，不接受带 `-rc` 后缀的预发布标签）：

```sh
git checkout main
git pull --ff-only origin main
git tag -a v0.1.2 -m "Runner GT Android v0.1.2"
git push origin v0.1.2
```

3. 推送 `v*` 标签会自动触发 `.github/workflows/release.yml`：校验 4 个签名 secrets、跑单测、构建签名 Release APK、执行 `apksigner verify` 与 `verify-16k-apk.sh`、打包 `runner-gt-android-v0.1.2.apk` 与 `SHA256SUMS.txt`、在 `if: always()` 中清理临时 keystore，并创建/更新对应的 GitHub Release。
4. 如需只验证发布流程而不创建 GitHub Release，可在 Actions 页面对 `Release APK` 执行手动 `workflow_dispatch`（会构建签名 APK 并上传为 workflow artifact）。

### 4.3 发布 Nightly 预发布版

- **自动发布：** 4 个签名 secrets 配置完毕后，每当非纯文档变更的 PR 合并到 `main`，`.github/workflows/nightly-on-merge.yml` 会等待 10 分钟静默期并自动触发 `.github/workflows/nightly.yml`。
- **手动发布：** 在 Actions 页面选择 `Nightly APK` 并对 `main` 分支执行 `workflow_dispatch`。
- `nightly.yml` 会构建签名 `runner-gt-android-nightly.<short_sha>.<YYYYMMDD.HHMM>.apk`，校验签名与 16 KB 对齐，先上传 APK 再上传 `SHA256SUMS.txt`，更新滚动 prerelease 标签 `nightly`（不会影响 `releases/latest`），并在公网下载校验通过后仅保留最新 2 个 Nightly APK。

### 4.4 发布后核验

下载刚发布的 APK 与 `SHA256SUMS.txt` 后，在本地核对摘要与证书指纹是否与备份记录一致：

```sh
sha256sum -c SHA256SUMS.txt
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs runner-gt-android-v0.1.2.apk
```
