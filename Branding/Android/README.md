# 发了吗 · Android 图标资源

- [启动图标图层](flm-adaptive-art-432.png) 为 432 × 432 px 的满版图，对应 108 dp 的 xxxhdpi 素材。FLM 字样居中放在蒙版安全区内，圆形及圆角剪裁由 Android launcher 施加。接入时可将图片作为 adaptive icon 的背景层并搭配透明前景层。
- [商店图标](flm-store-icon-512.png) 为 512 × 512 px 的满版图。保留纸面与 FLM 字样，可供后续 Android 工程接入。
- 启动图标已接入 `android/app/src/main/res/` 的自适应图标资源。Android launcher 的最终蒙版和显示随 Android 17 平板端实机/模拟器验收。
