# 发了吗

macOS 本地拼图应用。小红书默认 1440 × 1920，微信朋友圈默认 1920 × 1920。两个预设沿用同批页面和照片，加在画布上的图片保持全画幅。普通 JPEG 使用高保真 4:4:4 压缩和 sRGB ICC。[压缩选型](../JPEG_COMPRESSION.md)

## 构建和启动

以 Xcode 27.2、macOS 27.2 为基线。打开 `CollageWorkspace.xcodeproj`，选择 `CollageWorkspace` scheme 和 My Mac，按 ⌘R。

命令行构建与启动：

```sh
xcodebuild -project CollageWorkspace.xcodeproj -scheme CollageWorkspace -destination platform=macOS,arch=arm64 -derivedDataPath .build build
open '.build/Build/Products/Debug/发了吗.app'
```

修改工程结构后，在有 XcodeGen 的环境运行 `xcodegen generate`，同步提交 `project.yml` 和生成的 Xcode 工程。正式改名时更新 [展示名配置](App/Brand.xcconfig)。

## 使用

1. 在左栏打开素材文件夹，可按「全部素材 / 未使用 / 已使用」筛选。选中缩略图后可用方向键浏览，回车或双击放入。已用照片保留次数角标，右键可直接打开使用它的待渲染页。
2. 点击画布下方的「随机配图」或「智能配对」，搭配直接放入当前页，可按 ⌘Z 撤销。图钉可保留一张。智能配对用本机 Vision 估计主题、场景和景别，结合画面特征及色调，在当前文件夹中未待渲染的照片里挑选，每次最多分析 36 张候选。运行时可点击进度取消。
3. 在右栏切到「自由」，直接拖动照片移动或拖动四角控制点、触控板双指捏合等比缩放，也可调整叠放顺序。按住 ⌘ 或 ⇧ 点选多张，或点「全选照片」统一对齐与等距排布。「版式模板」可把排法及照片位存到本机，换个工程继续用。单张满宽也可用「画布适应照片」调整整批输出比例。
4. 在右栏「背景」可直接手选色票/自定义颜色、点「智能填充」按画布面积提取主色生成同色调底色，或用吸管从画布取色；点击「纸张纹理」可展开查看纯色与细纸纹/棉纸/帘纹纸质感及强度。
5. 点「加入待渲染」继续下一页。点待渲染区的「批量审阅」查看按输出顺序排好的大缩略图，点任一页回到画布编辑。列表里可换位、重排或清空并撤销。点「渲染全部」选择目录，每批独立命名。成功后同一按钮显示张数和写入目录，点一下确认。
6. 用工具栏「工程」保存或打开 `.flmproject`。工程记录画布参数、草稿、待渲染页、版式、照片位置、选中页与素材授权。原图仍在素材目录。来源不可达时，可在同一菜单定位单张照片或选择新素材文件夹。换文件夹时按原相对路径匹配。


## 测试

```sh
xcodebuild -project CollageWorkspace.xcodeproj -scheme CollageWorkspace -destination platform=macOS,arch=arm64 -derivedDataPath .build -parallel-testing-enabled NO test
```

双端共享几何规格见 [PRODUCT_SPEC.md](../PRODUCT_SPEC.md)，JPEG 压缩与 HDR 实测边界见 [JPEG_COMPRESSION.md](../JPEG_COMPRESSION.md)。
