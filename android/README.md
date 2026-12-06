# 发了吗 · Android 17 平板端

面向 **Android 17（API 37）平板** 的原生本地拼图应用，使用 Kotlin + Jetpack Compose + Material 3 Adaptive 构建。默认对齐小红书（`1440 × 1920`，3:4）与微信朋友圈（`1920 × 1920`，1:1）分发预设，源图全画幅无裁切适配，与 macOS 端共享 [双端产品规格](../PRODUCT_SPEC.md)。

- 技术栈选型与性能/体积架构：[ARCHITECTURE.md](ARCHITECTURE.md)

## 环境要求

- **JDK**：JDK 21（推荐 OpenJDK 21）或 JDK 17+
- **Android SDK**：Android 17 Platform（`platforms;android-37.0`）、Build-Tools `37.0.0`、NDK `30.0.16248370`、Platform-Tools

在 `android/local.properties` 中配置本地 SDK 路径（已加入 `.gitignore`，不提交）：

```properties
sdk.dir=/path/to/Android/sdk
```

## 构建与测试

进入 `android/` 目录执行：

```sh
# 运行纯 Kotlin 几何、预设与编辑逻辑单元测试（无需连接设备）
./gradlew :app:testDebugUnitTest

# 构建 Debug APK
./gradlew :app:assembleDebug

# 安装到已连接的 Android 17 平板或模拟器
./gradlew :app:installDebug

# 构建开启 R8 Full Mode 与资源压缩的未签名 Release 包
./gradlew :app:assembleRelease

# 使用自有 Release 密钥签名并安装到设备（密钥与密码请仅保存在本地安全位置，切勿提交到仓库）
"$ANDROID_HOME/build-tools/37.0.0/apksigner" sign \
  --ks /path/to/your-release.jks --ks-key-alias <your-alias> --ks-pass env:KS_PASS \
  --out app/build/outputs/apk/release/app-release.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

构建产物位于 `android/app/build/outputs/apk/`。

## 目录结构

```text
android/
├── ARCHITECTURE.md           # 技术栈选型、包体积与硬件调度方案
├── README.md                 # 构建、测试与环境说明
├── gradle/
│   ├── libs.versions.toml    # 统一版本目录（AGP 9.5 + Compose BOM + Adaptive）
│   └── wrapper/              # Gradle Wrapper 配置
├── build.gradle.kts          # 根构建脚本
├── settings.gradle.kts       # 工程配置
└── app/
    ├── build.gradle.kts      # App 模块配置（API 37 / R8 Full Mode / arm64-v8a）
    ├── proguard-rules.pro    # R8 规则
    └── src/
        ├── main/             # AndroidManifest、自适应图标资源、Kotlin 源码
        └── test/             # JVM 单元测试（共享几何与预设验收样例）
```
