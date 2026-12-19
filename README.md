# 发了吗（Falema）

发了吗是一款在本地处理照片的拼图工具，支持 macOS 和 Android 平板。

连续做几张拼图时，每拼一页就要回图库选一次照片。翻到后面，很难记清哪张用过、用在了哪一页。做这个工具，最初就是想省掉反复查找和核对的时间。

在 Mac 或 Android 平板上，打开素材文件夹后，就可以在素材库里浏览文件夹和子文件夹中的照片。缩略图上的数字表示这张照片在待渲染的拼图里用了几次。想接着挑片，可以只看未使用的照片。

如果只拼一两张，直接导出当前画布就行。做一组时，可以先把拼好的页面放进「待渲染」，暂时不生成文件。比如排到第五页，发现第一页的一张照片放在这里更合适，可以直接交换两页的照片。导出前打开整批预览，按顺序看一遍整组拼图，哪里不合适就回到那一页改。

照片按原比例完整放入画布。为减少大块留白对画面的干扰，智能填充会根据照片的颜色和明暗生成背景，让照片边缘的光色自然延伸到留白处。对带有受支持增益图的 HDR 照片，导出时可以保留高光层次。发布后能否看到 HDR，还取决于平台处理和观看设备。

内置两组根据日常发布效果选取的预设，兼顾画面比例和平台压缩后的清晰度。

| 平台 | 画幅 | 输出尺寸 |
| --- | --- | --- |
| 小红书 | 3:4 | 1440 × 1920 像素 |
| 微信朋友圈 | 1:1 | 1920 × 1920 像素 |

如果常用其他平台，可以按自己的实测结果调整画幅、像素尺寸和间距，保存为自己的预设。

## 后续方向

目前没有固定的发布计划。可能会继续尝试不同的画布材质和填充方式，也在考虑视频拼图，例如让三段视频在同一画布上同时播放，最后导出为一个视频文件。

## 下载与文档

从 [GitHub Releases](https://github.com/EdwardKot/falema/releases) 下载 Mac 版 DMG 或 Android 版 APK。公开仓库保留历史源码，最新安装包以 Releases 为准。

[macOS 构建说明](macos/README.md) · [Android 构建说明](android/README.md) · [JPEG 与 HDR 说明](JPEG_COMPRESSION.md)

本仓库采用 [PolyForm Noncommercial 1.0.0](LICENSE)，署名与分发要求见 [NOTICE](NOTICE)。

[macOS 第三方声明](macos/Vendor/MozJPEG/Notices/) · [Android 第三方声明](android/app/src/main/assets/notices/MOZJPEG_LICENSE.md)

This software is based in part on the work of the Independent JPEG Group.
