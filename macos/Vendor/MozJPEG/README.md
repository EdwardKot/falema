# MozJPEG 4.1.5 静态依赖

两份 Homebrew 公开构建包内的 `libjpeg.a` 以 `xcrun lipo -create` 合成 `libCollageMozJPEG.a`。名称只用于在项目中区分依赖，库的实现沿用构建包。三个编译头来自同版本 arm64 构建包，已与 x86_64 构建包逐一对比。运行应用随包静态链接，无需安装 Homebrew 或执行任何压缩命令。

| 架构 | Bottle | SHA-256 |
| --- | --- | --- |
| arm64 | arm64_tahoe | `ae8b8e5b56ea7d13b5f68225ade34c5e8818d169d8df8a1aa8f12b445dfbe6ff` |
| x86_64 | sonoma | `fcb0583588eeba6f707aea5899ad93dd5eb49d2982019a4836d817ae0dfbb8bf` |

更新时核对 Homebrew 发布元数据、构建包哈希及源项目版本，更新两个架构和许可证，再重跑 [编解码验证](../../../JPEG_COMPRESSION.md)。[Homebrew 构建元数据](https://formulae.brew.sh/api/formula/mozjpeg.json) · [上游源码](https://github.com/mozilla/mozjpeg/tree/v4.1.5)

应用资源包含 [Notices](Notices/) 里的上游许可证与归属说明。This software is based in part on the work of the Independent JPEG Group.
