# 发了吗（Falema）

**面向摄影师的原生双端本地拼图工作台（macOS 27.2 + Android 17 平板）。**

> 拍完一组片，修完图，最耗神的往往不是调色，而是“发哪几张、怎么配对、怎么拼完发出去不被压糊”。

## 为什么做「发了吗」

市面上的拼图工具大多围绕套模板、加贴纸或强行裁切构图设计，用起来像做海报，而不是给摄影作品排一组安静的接触印相表。

「发了吗」的初心很简单：**为摄影师快速发布小红书和微信朋友圈，做一个顺手的本地拼图工作台**——按作者本人日常挑片、配对、排一整组图的手感打磨：

- **顺手，不打断选片节奏**：左栏直接浏览本地文件夹、系统图库或外接读卡器，一眼看到每张照片在待渲染队列里的使用次数；点一下或拖一下直接上画布，拖出纸面即可移出，跨页互换、回编原页与完整撤销全部即时响应。
- **为小红书与朋友圈做比例与像素优化**：默认内置**小红书 3:4（`1440 × 1920`）**与**微信朋友圈 1:1（`1920 × 1920`）**分发预设，像素尺寸、外边距与中缝都针对平台展示节奏做过取舍；切换预设时保留整批页面顺序与照片，一套选片快速出两个平台。
- **尽力守住平台二次压缩后的画质**：所有照片先处理 EXIF 方向，再按完整画幅等比适配，绝不拉伸或裁切原图。双端 SDR 成片统一采用 **MozJPEG 4.1.5（质量 100、`4:4:4` 全色度采样、渐进扫描、嵌入标准 sRGB ICC）**，减少平台二次压缩时的色度发糊与边缘振铃；支持 HDR 照片的端到端 **ISO Gain Map / Ultra HDR** 保留导出。
- **安静、纯本地**：无需账号、无需订阅、不上传原图、不修改原始文件；平时完全离线运行，仅在手动点击「检查更新」时连接 GitHub Releases。

## 下载与更新

预编译安装包发布在 **[GitHub Releases](https://github.com/EdwardKot/falema/releases)**：

- **macOS（Apple Silicon）**：用浏览器下载最新的 `FLM-v*.dmg`，拖入「应用程序」即可使用。安装包未经苹果公证，首次打开若提示无法验证开发者，到「系统设置 → 隐私与安全性」点「仍要打开」。后续可在菜单栏 `发了吗 → 检查更新…` 手动检查，新版本同样交给浏览器下载。
- **Android 17 平板（`arm64-v8a`）**：下载最新的 `FLM-Android-v*.apk` 安装；后续可在顶栏右上角 `设置 → 应用更新` 手动检查、校验 SHA-256 并覆盖安装。

## 核心特性

- **双端共享几何与完整画幅**：在输出像素空间以浮点计算布局并保留到绘制阶段，预览与成片严格一致；支持预设自定义保存与跨工程复用。
- **五种版式与直觉化自由编排**：提供上下双图、单张满宽、错落、网格与自由编排。自由模式支持边缘/中心吸附参考线、四角等比缩放控制点、双指捏合缩放、方向键微调、多选对齐/等距与自定义版式模板。
- **克制的画廊底色与纸张质感**：支持按画布各照片实际渲染面积加权提取主导色相，生成不发灰的柔和底色（macOS 为无纹理的 OKLab 柔和渐变，再点一次切换深浅）；支持画布吸管取色，以及纯色 / 细纸纹 / 棉纸 / 帘纹纸无缝平铺纹理与强度调节。
- **整批暂存、审阅与高保真导出**：支持随机配图、端侧智能配对（比较整个文件夹，打开文件夹后在后台预分析）、大图批量审阅、有界并发整批导出、按原批次编号重试与 `.flmproject` 工程文件保存。
- **交给 AI（可选）**：把当前画布交给 Claude / Codex，用自制 skill「照片选片台」（`photo-editing-desk`）拼成真实的选片台 / 相纸散落场景。macOS 把照片（sRGB JPEG）、`brief.md` 与 `manifest.json` 打包到你选的文件夹；Android 复制一段说明文字，照片在 Agent App 里自己附上。App 本身不调用任何模型、不联网。
- **原生双端体验**：
  - **macOS 27.2**：SwiftUI + AppKit 原生三栏工作台、Image I/O + Core Graphics / Core Image 渲染管线、静态链接 MozJPEG 4.1.5 与 ISO Gain Map 导出。
  - **Android 17 平板**：Jetpack Compose + Material 3 Adaptive（`WindowSizeClass` 横屏/竖屏/分屏自适应）、本机相册直读 / 系统图库 / SAF 外接读卡器三路导入、AGSL GPU 纸纹、硬件位图缓存、NDK 裁剪版 MozJPEG 4.1.5（16 KB 页对齐）与 Ultra HDR（ISO 21496-1）输出。

## 客户端与文档

| 范围 | 目录 | 说明与入口 |
| --- | --- | --- |
| macOS 27.2（Apple Silicon） | `macos/` | [构建与使用说明](macos/README.md) |
| Android 17 平板（API 37） | `android/` | [构建与使用说明](android/README.md) · [架构与技术选型](android/ARCHITECTURE.md) |
| 双端共享文档 | `/` | [双端产品规格](PRODUCT_SPEC.md) · [JPEG 画质与 HDR 边界](JPEG_COMPRESSION.md) |

## 从源码构建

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

- **MozJPEG / libjpeg-turbo**（macOS 静态库与 Android NDK 原生库）：遵循 IJG、Modified 3-clause BSD 与 zlib 协议，完整声明见 [macos/Vendor/MozJPEG/Notices/](macos/Vendor/MozJPEG/Notices/) 与 [android/app/src/main/assets/notices/MOZJPEG_LICENSE.md](android/app/src/main/assets/notices/MOZJPEG_LICENSE.md)。This software is based in part on the work of the Independent JPEG Group.
