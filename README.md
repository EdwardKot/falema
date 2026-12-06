# 发了吗（Falema）

面向摄影师的原生双端本地拼图工作台（macOS 27.2 + Android 17 平板），100% 离线运行，无需账号、订阅或云端上传，原图严格只读。

默认内置**小红书 3:4（`1440 × 1920`）**与**微信朋友圈 1:1（`1920 × 1920`）**分发预设，支持自由编排、多页暂存审阅与整批高保真导出。

## 核心特性

- **无裁切完整画幅与双端共享几何**：自动处理 EXIF 方向，按完整画幅等比适配，绝不拉伸或裁切原图；预览与导出共享同一套浮点几何计算，切换平台预设保留全部页面顺序与照片。
- **多版式与自由编排**：内置上下双图、单张满宽、错落、网格与自由编排五种版式；自由模式支持吸附参考线、四角等比缩放控制点、双指捏合缩放、方向键微调、多选对齐/等距，以及可跨工程复用的自定义版式模板。
- **柔和底色与纸张纹理**：支持从画布照片按实际渲染面积提取主导色相生成莫兰迪/暗调柔和底色、画布吸管取色，以及纯色 / 细纸纹 / 棉纸 / 帘纹纸无缝平铺质感与强度调节。
- **高效选片与整批工作流**：本地文件夹 / 外接读卡器直读，缩略图实时显示待渲染使用次数角标并支持一键回编原页；支持随机配图、端侧智能配对、大图批量审阅、完整撤销/重做及 `.flmproject` 工程文件保存。
- **高保真 JPEG 与 HDR Gain Map 输出**：
  - **macOS**：静态链接 MozJPEG 4.1.5（质量 100、4:4:4 色度采样、渐进扫描、嵌入 sRGB ICC），支持保留真实 HDR 照片的 ISO Gain Map 导出。
  - **Android 17 平板**：基于 `WindowSizeClass` 的横屏/竖屏/分屏自适应布局、AGSL GPU 实时纸纹、硬件位图零堆解码缓存、有界并发导出及 Ultra HDR / ISO 21496-1 `Gainmap` 输出。

## 客户端与文档

| 范围 | 目录 | 说明与入口 |
| --- | --- | --- |
| macOS 27.2（Apple Silicon） | `macos/` | [构建与使用说明](macos/README.md) |
| Android 17 平板（API 37） | `android/` | [构建与使用说明](android/README.md) · [架构与技术选型](android/ARCHITECTURE.md) |
| 双端共享文档 | `/` | [双端产品规格](PRODUCT_SPEC.md) · [JPEG 画质与 HDR 边界](JPEG_COMPRESSION.md) |

## 快速开始

### macOS

需要 macOS 27.2+ 与 Xcode 27.2+（Apple Silicon）：

```sh
cd macos
xcodebuild -project CollageWorkspace.xcodeproj -scheme CollageWorkspace -destination platform=macOS,arch=arm64 -derivedDataPath .build build
open '.build/Build/Products/Debug/发了吗.app'
```

更多说明与测试命令见 [macos/README.md](macos/README.md)。

### Android 17 平板

需要 JDK 21 与 Android SDK（`compileSdk = 37` / `minSdk = 35`），并在 `android/local.properties` 中填写本机 `sdk.dir`：

```sh
cd android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

更多构建与签名说明见 [android/README.md](android/README.md)。

## 许可协议与使用条款

本项目采用 **[PolyForm Noncommercial License 1.0.0](LICENSE)**（SPDX: `PolyForm-Noncommercial-1.0.0`），并附带 [NOTICE](NOTICE)。

- **免费个人使用**：允许个人学习、研究、日常使用及非商业项目免费使用。
- **允许 Fork 与二次开发**：允许基于本仓库进行非商业目的的 Fork、修改、二次开发与再分发。
- **必须保留署名**：在 Fork、二次开发或任何形式的分发中，必须保留 [LICENSE](LICENSE) 与 [NOTICE](NOTICE) 中的署名声明，明确注明原作者 **EdwardKot** 及原仓库地址 `https://github.com/EdwardKot/falema`。
- **禁止商业用途**：未经作者事先书面授权，**不得将本项目或其衍生作品用于任何商业用途**（包括但不限于商业产品集成、付费服务、企业内部商业运营或转售）。

> This project is licensed under the **PolyForm Noncommercial License 1.0.0** ([LICENSE](LICENSE)). Free for personal and noncommercial use, forking, and modification, provided that you retain attribution to **EdwardKot** (`https://github.com/EdwardKot/falema`) as stated in [NOTICE](NOTICE). **Commercial use is not permitted** without separate written permission from the author.

### 第三方开源组件

- **MozJPEG / libjpeg-turbo**（macOS 端静态库）：遵循 IJG、Modified 3-clause BSD 与 zlib 协议，完整声明见 [macos/Vendor/MozJPEG/Notices/](macos/Vendor/MozJPEG/Notices/)。This software is based in part on the work of the Independent JPEG Group.
