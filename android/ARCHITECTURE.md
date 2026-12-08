# 发了吗 · Android 17 平板端架构与技术栈选型

面向 **Android 17（API 37）平板电脑** 的高性能、低包体积、强硬件资源调动能力技术方案。本文档记录核心技术选型依据、依赖边界与演进路径。

## 1. 设计目标与选型原则

摄影师在平板上会面对百张级高像素本地照片（含 USB-C 读卡器 / 外置存储 / 本机相册目录）、高频预览与整批无损感成片输出。技术栈围绕四项硬指标取舍：

| 指标 | 核心策略 | 量化目标 |
| --- | --- | --- |
| **先进** | Android 17（API 37.0）原生能力直连：AGP 9.2+ 内置 Kotlin、Compose 1.12（含广色域支持）+ Material 3 Adaptive、原生 `ImageDecoder` / `Gainmap`（ISO 21496-1）、AGSL `RuntimeShader` | 零旧版 View/AppCompat/Fragment/kapt 包袱 |
| **高性能** | `DocumentsContract` 游标批量扫描替代 `DocumentFile`、`ALLOCATOR_HARDWARE` 零 Java 堆缩略图、AGSL GPU 实时纸纹、有界协程并发 + 逐页释放软件缓冲 | 132+ 张图 120Hz 顺滑滚动，首屏缩略图 < 300 ms |
| **体积小** | 零重型 DI（手工构造注入）、无网络栈/ORM/重型图片框架、仅打 `arm64-v8a`、R8 Full Mode + 资源压缩、NDK 原生编码按需静态裁剪 | 基础 Release APK 控制在 **3–5 MB**；接入 MozJPEG NDK 后仍 **< 7 MB** |
| **资源调动强** | CPU 多核协程池 + GPU（Skia/AGSL/RenderNode）+ `HardwareBuffer` + HDR 屏幕 `COLOR_MODE_HDR` 感知 + SAF 外接 SD 卡直读（零拷贝原图） | 充分利用平板多核 CPU、GPU 与高动态范围屏幕 |

## 2. 推荐技术栈清单

### 2.1 SDK 与构建工具链

| 层次 | 选型 | 说明 |
| --- | --- | --- |
| **SDK 基线** | `compileSdk = 37`, `targetSdk = 37`, `minSdk = 35` | Android 17（API 37）为首要开发和验证目标；`minSdk = 35` 保证原生 ISO 21496-1 `Gainmap`、默认 Edge-to-Edge 与现代 `ImageDecoder`，同时彻底省去历史兼容库（如仅限 Android 17 设备可随时单行升至 `minSdk = 37`） |
| **构建系统** | Gradle 9.4.1 + AGP `9.2.1` + Version Catalog (`gradle/libs.versions.toml`) | 采用 **AGP 9 内置 Kotlin**，不再引入旧版 `org.jetbrains.kotlin.android` 插件，严禁 `kapt` |
| **语言与并发** | Kotlin `2.4.21` + `kotlinx.coroutines` + `kotlinx.serialization-json` | 纯 Kotlin 逻辑层（`Layout` / `Composition`）不依赖 Android Framework，可在 JVM 上毫秒级跑单测 |
| **优化与缩包** | R8 Full Mode + `isShrinkResources = true` + Baseline Profiles + `arm64-v8a` | 消除反射、裁剪未使用类与资源，AOT 预热首屏与滚动路径 |

### 2.2 UI、大屏自适应与输入体系

- **Jetpack Compose（BOM `2026.09.00`，Compose `1.12`，含广色域支持）+ Material 3 + Material 3 Adaptive（`1.3.0`）**
  - Android 17 对最小宽度 $\ge 600\text{ dp}$ 的大屏设备**彻底移除了方向锁定与不可调整大小豁免**（忽略 `screenOrientation`、`resizeableActivity="false"`、`minAspectRatio`/`maxAspectRatio`）。
  - 基于 `WindowSizeClass` 与 `ListDetailPaneScaffold` / 自定义三栏布局，一套 Compose 代码原生响应：
    - **横屏平板（Expanded）**：与 macOS 同构的三栏工作台（左栏文件夹与缩略图库、中央实体纸面画布与固定贴底工具条、右栏紧凑参数与待渲染队列），支持拖拽调宽与左右独立收展。
    - **竖屏平板 / 半屏分屏（Medium）**：主画布常驻，素材库与参数/待渲染切换为抽屉或可折叠底部/侧边面板。
    - **窄分屏 / 桌面小窗（Compact）**：单栏分区切换，保持状态不丢失。
  - **多模态输入**：同时支持触控手势（拖放、双指缩放、长按菜单）、手写笔（悬停预览与精准拖放）、以及外接键盘/鼠标（方向键选片、回车放入、⌘/Ctrl+Z 撤销、`PointerIcon` 边框缩放光标）。

### 2.3 本地文件与外置存储访问（`AssetLibrary`）

- **首选：Storage Access Framework（`ACTION_OPEN_DOCUMENT_TREE` + `takePersistableUriPermission`）**
  - 支持本机相册目录、下载目录及 **USB-C SD 读卡器 / 外置 SSD** 直读，源图严格只读、零复制。
  - **关键性能要求**：禁止在目录扫描中使用 `androidx.documentfile.provider.DocumentFile.listFiles()`（每个文件都会触发多次 Binder IPC）。直接使用 `ContentResolver.query` 配合 `DocumentsContract.buildChildDocumentsUriUsingTree(...)` 一次性投影 `COLUMN_DOCUMENT_ID`、`COLUMN_DISPLAY_NAME`、`COLUMN_MIME_TYPE`、`COLUMN_SIZE`、`COLUMN_LAST_MODIFIED`，在大目录上提速 10× 以上。
- **辅助入口：Android Photo Picker**
  - 供用户快速挑几张零散照片直接成图，无需整文件夹授权；底层统一抽象为只读 `ContentUri` 来源。

### 2.4 高吞吐图像处理与 GPU 渲染（`Imaging`）

- **为什么不默认引入 Glide / Fresco / 全家桶 Coil 网络栈**：
  - 本产品是 100% 本地离线摄影工具，不需要 HTTP 缓存、GIF 动图或复杂远程图加载框架；自研薄层管线直接掌控硬件位图、色彩空间、Gainmap、像素级目标尺寸和会话级取消，**包体积接近 0 增量**。
- **分层解码与缓存策略**：
  1. **元数据探测**：优先读 `ExifInterface` 与 `ImageDecoder.OnHeaderDecodedListener` 获取原图尺寸、方向、色域与是否包含 HDR Gainmap，不解码像素。
  2. **缩略图与画布预览**：使用系统 `ImageDecoder`（`ALLOCATOR_HARDWARE` + `setTargetSize` 按目标像素精确下采样），图像直接驻留 GPU / `HardwareBuffer`，不占用 ART Java 堆；配合按解码字节估算上限的 `LruCache` 与 `Dispatchers.IO.limitedParallelism(4)` 并发限流。离屏项通过协程取消及时停止解码。
  3. **实时纸张材质与画布合成**：预览阶段利用 Android **AGSL (`RuntimeShader`)** + `Canvas` / `RenderNode` 在 GPU 实时生成细纸纹、棉纸、帘纹纸并叠加合成，避免为每种纸纹强度重复分配高分辨率位图。
  4. **导出栅格化**：导出阶段在后台有界线程池中按输出分辨率解码原图（SDR 用 `RGBA_8888` + sRGB；HDR 用 `RGBA_F16` + `LinearExtendedSrgb` / 保留原图 `Gainmap`），在软件/离屏 `Canvas` 完成与 `Layout` 完全一致的浮点几何合成，单页编码完成后立即 `recycle()` 释放本地缓冲。

### 2.5 高画质 JPEG 与 Ultra HDR 编码（`JPEGEncoding`）

遵循双端 [JPEG_COMPRESSION.md](../JPEG_COMPRESSION.md) 的实证原则：

1. **阶段 1（已完成）**：系统 `Bitmap.compress(Bitmap.CompressFormat.JPEG, 100, ...)` 在 Honor `YLE-W09` 实测成片读回为 `SOF0` Baseline 4:2:0（`[(1,2,2),(2,1,1),(3,1,1)]`），缺少 4:4:4 色度采样与渐进式/Trellis 压缩控制。
2. **阶段 2（已落地并实机读回验证）**：通过 NDK `30.0.16248370` + `android/scripts/build_mozjpeg_android.sh`（纯 `arm64-v8a` + NEON SIMD + ThinLTO + `--gc-sections` + **16 KB ELF 页对齐**）将裁剪版 **MozJPEG 4.1.5** 与 `android/native/mozjpeg_jni.c` 编译为 `app/src/main/jniLibs/arm64-v8a/libflm_mozjpeg.so`（`266 KB`，随 APK 压缩增量仅 **+0.3 MB**，总 Release APK **`3.0 MB`**，冷启动 `244 ms` 无回归）。通过 `AndroidBitmap_lockPixels` 零拷贝直读像素，按与 macOS 一致的 `JCP_MAX_COMPRESSION`、Q100、**4:4:4**、渐进式（`SOF2`）与嵌入 `3144 B` 标准 sRGB ICC（`assets/srgb.icc`）写出；上游许可证随包附在 `assets/notices/MOZJPEG_LICENSE.md`。
3. **阶段 3（已落地并实机读回验证）**：
   - 利用 Android 17 原生 `Gainmap`（ISO 21496-1 + Ultra HDR XMP + MPF）与多头室 `HdrGainmapRemap` LUT 归一化，在开启「保留 HDR」且含 HDR 源图时直接输出整页 Ultra HDR JPEG；关闭或纯 SDR 页走 MozJPEG 4.1.5 4:4:4。
   - 若后续双平台实发反馈 Ultra HDR 的 SDR 基底仍需 4:4:4 进一步提质，再评估接入 `libultrahdr` 复用 MozJPEG 4:4:4 基底。

### 2.6 状态管理、依赖注入与持久化

- **无框架手工构造注入（Manual DI / Composition Root）**：在 `app` 包的 `AppContainer` 中集中装配唯一 owner 实例，零注解处理器、零运行时反射、启动更快、编译更快、包更小。
- **单向数据流**：业务 owner 持有唯一可写状态，对外暴露不可变 `StateFlow<Snapshot>`；Compose UI 只读订阅并发送显式编辑命令（支持事务合并与撤销/重做栈）。
- **轻量持久化**：
  - 工程文件与自定义预设/版式模板：使用 `kotlinx.serialization`（JSON），几何字段与 macOS `.flmproject` 保持对齐；Android 授权 URI 独立存放在平台授权字段，不与几何混写。
  - 简单 UI 偏好（栏宽、上次预设等）：使用 `androidx.datastore:datastore-preferences` 或轻量加密/本地存储，不引入 SQLite/Room。

### 2.7 端侧取色与后续智能配对

- **`ColorAssist`**：基于低分辨率软件缩略图（如长边 $\le 160\text{ px}$）在 `Dispatchers.Default` 计算主色、智能填充底色与色系分类，零额外依赖。
- **`PairingAssist`（后续阶段）**：优先评估系统端侧视觉能力（LiteRT / ML Kit Image Labeling & Face Detection，或动态模块按需下发），严禁将数十 MB 的离线视觉模型直接塞进首版基础 APK。

### 2.8 手动应用更新（零新增第三方依赖）

- **`updater`（`AppUpdateManager` + 纯 Kotlin `ReleaseSelector`）**：不引入 OkHttp/Retrofit，直接使用标准库 `HttpURLConnection`（HTTPS）与既有 `kotlinx.serialization` 解析 GitHub Releases API（`/repos/EdwardKot/falema/releases?per_page=10`），自动跳过 macOS `.dmg`、草稿与预发布版本，仅筛选稳定 `.apk`。
- **安全与离线边界**：仅在用户于「设置」手动点击「检查更新」时联网，绝不在启动或后台轮询；逐跳校验重定向仅允许 `https://github.com` 与 `https://*.githubusercontent.com`；支持校验 `.apk.sha256` 伴随文件或 Release 正文中的 SHA-256，校验失败自动删除；安装包落入 `cacheDir/updates/`，经 `FileProvider` 移交系统安装器，并由 `CacheManager` 统一纳管清理。
- **权限增量**：仅新增 `INTERNET` 与 `REQUEST_INSTALL_PACKAGES`，Release APK 体积保持 `3.0 MB`。

## 3. 与 macOS 端的共享与隔离边界

| 维度 | 策略 |
| --- | --- |
| **共享** | [双端产品规格](../PRODUCT_SPEC.md) 中的画幅、分发预设初值（小红书 `1440×1920` / 微信朋友圈 `1920×1920`）、浮点几何规则、验收样例、交互术语与 [品牌图标](../Branding/Android/README.md) |
| **各自原生** | SwiftUI / AppKit / Image I/O / Core Graphics / Core Image（macOS）与 Jetpack Compose / SAF / ImageDecoder / AGSL / Gainmap（Android） |
| **代码复用策略** | 现阶段先用同一套输入输出与几何单元测试保证双端一致；仅当编排/几何/工程模型出现高频双端同步演进成本时，再评估是否抽取纯逻辑共享层（如 Kotlin Multiplatform 或共享 JSON 测试固件） |
