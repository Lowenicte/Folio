# 0.2.0 验证记录

2026-09-14。使用项目专用 Android 15 / API 35 x86_64 模拟器，未在用户实体设备上测试。

## 已完成

- OCR / 无 OCR 两个变体均构建 APK，执行 6 项 JVM 测试和 Android Lint；不屏蔽 NewApi 等错误。
- 两个变体运行 8 组 Android 集成测试：原有导入、备份、音频、书写和导航，加上混合半页的像素与笔迹归属、文字层速度、PCM 采样幅值、旧元数据兼容。
- 音频测试覆盖单独节拍、开启伴奏、关闭伴奏而保留节拍，确认伴奏进度没有被独立节拍推进。OCR 构建额外从实际位图识别 `Tempo = 132`。
- 真实 SAF：通过系统 DocumentsUI 选择空白 `Documents/FolioDirectoryTests` 并持久授权，运行 `DirectoryTest`。递归发现 PDF、重复扫描去重、原生移动、复制校验后删除、同名冲突回滚、发现新增文件、书签和翻页点保留、备份写入均通过。没有用模拟 ContentResolver 代替实际提供方。
- 实际升级：安装交付过的 0.1 APK，创建奇数阅读位置、笔迹、书签、108 BPM 与奇数翻页点，然后 `adb install -r` 安装 0.2。数据库版本、数据保留及位置迁移验证通过。

最终设备结果：OCR `OK (8 tests)`，19.450 秒；无 OCR `OK (8 tests)`，17.513 秒。SAF 专项 `OK (1 test)`；升级的播种与验证各 `OK (1 test)`。最终 Lint 为 0 errors、32 warnings，主要为字符串国际化、控件建议与依赖版本提示。

两份交付 APK 均通过 apksigner v2 签名验证与 `zipalign -c -P 16 4` 检查。默认包 79,434,191 字节；无 OCR 包 35,439,901 字节。无 OCR 包未包含 ML Kit 资产，两个包均包含 6 个 CC0 PCM 样本。

## 视觉检查

- 2560×1600 平板：顶部/底部滑出后的全屏、菜单分组、纸面选择、深绿色批注状态和全屏提示、上下两份源页混排。
- 1080×2400 / 420 dpi 手机：阅读工具条、右上角锚定设置、文本换行、纸面比例。对话面板使用滚动容器，避免内容撑出屏幕。
- 色彩仅影响阅读画布。批注导出仍经过原有 `Ink.draw` 与 `PageSource` 路径。

截图来自实际模拟器，位于 `screenshots/*-v02.png`。开发过程里的测试笔迹只画在原创体验谱上。

## 本次修正的验证问题

1. Android 在触摸模式下吞掉首个方向键 DOWN，用于转入键盘导航。画布现在保持触摸模式焦点，窗口级按键路由可以收到首个踏板事件。
2. API 35 PDF 文字层可返回没有坐标边界的文本，也可能每个字形独占一行。现在支持无边界流及有条件的字形拼接，识别失败再回退 OCR。
3. 新半页组合需要各自载入笔迹，跨页切换也必须清理当前页的撤销栈，避免把上页的重做内容放到另一页。

## 仍需实机验证的范围

实体平板触控笔的压感与掌缘误触、各品牌文件提供方、蓝牙踏板、扬声器实际音色和蓝牙延迟，以及大型个人谱库的长时间使用。这里的采样幅度与时钟测试不等于实机听感评价。目录授权依赖系统文件提供方，遇到只读文件明确报错；当前目录关联不是双向同步，见 [更新说明](UPDATE-0.2.md)。

## 复现

常规设备测试只在空白专用模拟器运行：`DeviceTest` 的收尾会清理非体验谱测试数据。

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm clear org.folio.score
adb shell am instrument -w -e class org.folio.score.DeviceTest org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

目录测试需先从应用关联空白 `FolioDirectoryTests` 文件夹，再选择 `org.folio.score.DirectoryTest`；没有该授权时会跳过。升级测试先在 0.1 调用 `UpgradeTest#seedVersionOne`，再覆盖安装 0.2 调用 `UpgradeTest#verifyVersionTwo`。

无 OCR 构建传入 `-PwithOcr=false` 并先 `:app:clean`。两个变体应用 ID 相同，覆盖安装，不共存。
