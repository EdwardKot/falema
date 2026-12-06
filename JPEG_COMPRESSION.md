# JPEG 画质与 HDR 输出边界

## 已启用的 SDR 成片策略

目前默认是 MozJPEG 4.1.5、质量 100、4:4:4、渐进式 JPEG，嵌入 sRGB ICC。一页只编码一次。Imaging 按目标像素读取源照片、处理 EXIF 方向、换到 sRGB 后合成。JPEGEncoding 只处理最终 RGBX8 画布的压缩和色彩标记。Export 管理逐页写入、冲突、取消和文件发布。编码器来源和许可证见 [MozJPEG 依赖记录](macos/Vendor/MozJPEG/README.md)。

旧流程用 Image I/O 的有损质量 0.94，读回现有九张朋友圈成片全部是 4:2:0。对同一底图复测 0.96、0.98 和 0.99 仍是 4:2:0。本机 Image I/O 到 1.0 切为 4:4:4。高质量 JPEG 仍包含 YCbCr 转换、DCT 和舍入误差，源图已有的压缩损失也无法复原。[Apple Image I/O](https://developer.apple.com/documentation/imageio/cgimagedestination)

## 实拍与压力样本对照

本机 macOS 27.2.1。取 `0806` 八张照片成四对，覆盖树叶和细纹、暗部、彩色标识和建筑边缘。每对以两种预设渲染一次无损 PNG，形成八张参考画布。编码对照共享完全相同的像素。每张只统计照片区域，画布留白不计入质量指标。表中是八张的中位数，RGB PSNR 越高越接近参考，色度误差和亮度边缘误差越低越接近参考。

| 方案 | 色度 | 大小 KiB | RGB PSNR dB | 色度平均绝对误差 | 亮度边缘误差 |
| --- | --- | ---: | ---: | ---: | ---: |
| 旧 Image I/O 0.94 | 4:2:0 | 774 | 41.38 | 1.344 | 1.874 |
| Image I/O 0.99 | 4:2:0 | 824 | 41.75 | 1.318 | 1.677 |
| Image I/O 1.0 | 4:4:4 | 2,387 | 48.54 | 0.645 | 0.652 |
| libjpeg-turbo 98，优化 Huffman | 4:4:4 | 1,297 | 47.05 | 0.729 | 1.093 |
| libjpeg-turbo 100，优化 Huffman | 4:4:4 | 2,242 | 50.49 | 0.521 | 0.496 |
| MozJPEG 98 | 4:4:4 | 1,267 | 46.38 | 0.616 | 1.918 |
| **MozJPEG 100** | **4:4:4** | **1,865** | **50.80** | **0.508** | **0.495** |

MozJPEG 100 相对旧档，色度平均误差低约 62%，亮度边缘误差低约 74%，体积约 2.4 倍。对 Apple 1.0 则约小 22%。合成双色细线的色度平均误差从 43.502 降到 0.500。实拍中较明显的是绿白指示牌边缘的串色和暖色格栅的细线。无损合成参考、旧编码和新编码的局部对照在 `macos/.build/CompressionStudy/comparison.png`。渐进扫描与 Huffman 优化能降低编码开销，MozJPEG 的 trellis 也会调整系数，不能把它的体积收益全归为无损重排。[MozJPEG 项目与算法](https://github.com/mozilla/mozjpeg/blob/master/README.md)

正式 C 桥接对八张实拍参考的输出与该版本 MozJPEG 对照解码逐像素相同。八张均检出 4:4:4、渐进扫描和嵌入式 sRGB ICC，体积约 1.60–2.33 MiB。应用测试覆盖九张顺序渲染、照片边角、文件冲突以及 JPEG 采样与 ICC 标记。发布构建完成 arm64 与 x86_64 链接。Intel 构建有供应库的汇编平台标记及架构弃用警告，本机运行验收为 Apple Silicon。小红书和微信上传后的细节、色彩及平台二次压缩仍待实发。

## Jpegli 与未来 HDR Gain Map

Jpegli 接受 16 位和浮点输入，并提供浮点转换和自适应量化，适合继续作为 SDR 基底 JPEG 编码的候选。高精度输入只是减少中间舍入。公开的 Jpegli 编码接口提供 JPEG 像素压缩，整页 Gain Map 的生成及封装需要额外的 HDR 路径。本轮画质对照未跑 Jpegli，暂以已验证的 MozJPEG 作为普通 JPEG 默认。[Jpegli 编码器](https://github.com/google/jpegli/blob/main/README.md)

HDR 路径先在 Imaging 以高精度完成整页拼图和有意图的 SDR 映射。JPEGEncoding 的 HDR 实现接收对齐的两种画布，生成兼容 SDR 的基底、整页 Gain Map 和亮度元数据。首选验证系统 Core Image 的 JPEG `.hdrImage` 接口。若系统产生的基底经过实发验证仍有明显优化空间，可测 libultrahdr 的已压缩 SDR 基底输入。该接口可复用 MozJPEG 或 Jpegli 生成的普通 JPEG，并在原始 HDR 意图参与下生成和封装 Gain Map。最终需验证两个平台可读取的元数据和接收端表现。[Core Image HDR 图像选项](https://developer.apple.com/documentation/coreimage/ciimagerepresentationoption) · [libultrahdr 编码接口](https://github.com/google/libultrahdr/blob/main/ultrahdr_api.h) · [Android Ultra HDR 兼容元数据](https://developer.android.com/media/platform/hdr-image-format)

macOS 27.2.1 的独立合成探针已成功产出带 ISO Gain Map 的 JPEG，SDR 基底在质量 1.0 下读回为 4:4:4。线性高光读回从 SDR 的 0.7991 恢复到 HDR 的 3.1949，中灰约 0.1812。这个结果验证了本机 JPEG 封装和读回，素材的 HDR 合成、开关和平台实发仍待实现及验收。普通 JPEG 的 RGBX8 接口保留在 SDR 末端。

## v0.0.2 HDR JPEG 读回

开启“保留 HDR”并且页面含真正的 HDR 图像时，Imaging 输出 sRGB SDR 基底及高精度 HDR 画布，JPEGEncoding 由 Core Image 写入 ISO Gain Map。普通页面、关闭开关和显示预览均使用 SDR。以同两张 0806 实拍图输出两次，1440 × 1920 HDR JPEG 的 ISO 增益图存在且读回 headroom 约 3.0×，SDR JPEG 无增益图，读回 1.0×。合成素材测试额外覆盖混合 HDR 与 SDR 时仅 HDR 槽出现超白高光，底色始终保持 SDR。测试结果均为本地证据。
