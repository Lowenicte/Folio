# Folio 1.2.1 验证记录

2026-09-15 · versionName 1.2.1 / versionCode 10 · 数据库 schema 3。

## 覆盖范围

本次为九项浏览与界面修正，没有更换相机模型、标定算法、MIDI 映射或音频引擎。复用 LibraryStore、FolderBrowser、LibraryPickers 与 ReaderActivity，抽取 PickerPopup 共用定位逻辑。

- 目录含自身和三层子目录，排除其他根目录；“本机”覆盖私有与外部关联谱；与分类 / 收藏 / 最近 / 未分类交叉筛选。
- 父链循环不会使筛选卡死。
- 在线下载目的地的分类下拉可多选，搜索后保留选中，保存才提交，关闭取消本次修改，目录默认仍为空 ID（应用内存储）。
- 页签显示顺序为 MIDI、张嘴、挥手、眨眼；原校准模式 ID 不变。
- 主按钮与设置箭头上下边界一致；返回按钮只有箭头与分隔线。
- 下拉触控：拖动后松手、拖动再返回、收到 CANCEL 均不触发；正常轻点触发；实际原生 Spinner 拖动不打开，轻点打开。
- 原音频按钮、统一归零、缓存清理与播放输出测试继续通过。

## 已执行结果

| 检查 | 实际结果 |
| --- | --- |
| JVM | 48 项通过；最终发布构建再次执行 |
| 平板界面 | 首批 4 项通过，覆盖递归筛选、多选分类、页签和工具栏对齐 |
| 手机 debug | 5 项 UI + 6 项 AudioTest，共 11 项通过；修正嵌套弹窗位置后 UI 5 项再通过 |
| 最终发行包 | API 35 平板 release：Ui12Test 5、AudioTest 6、ReleaseTest 5、Organization12Test 3，共 19 项通过，0 失败 / 跳过 |
| 1.2 → 1.2.1 | 实际安装旧 1.2、写入夹具、install -r 最终 1.2.1；seed / verify 各 1 项通过，保留多分类、批注、页码、书签、翻页点、标定和踏板偏好 |
| 发布构建与 lint | clean / assembleRelease / bundleRelease / testDebugUnitTest / lintRelease 成功；0 errors、59 warnings |
| 签名 / 原生对齐 / 源码包 | 正式与兼容升级证书分别匹配既有系列；非 debuggable；10 个 64 位 ELF 的 16 KiB 对齐及两种 APK zipalign 通过；两种 APK 载荷一致，模型校验一致，源码排除检查通过 |

初次分类测试的文字定位器把同名搜索输入误当成复选框，已限定为非 EditText 标签并重测通过。发布 lint 检出了 setIsLaidOutInScreen 需要 API 29，补充版本判断后再构建；没有忽略 NewApi 错误。原生 TextView 的 AppCompatCustomView 建议仅在该自绘箭头构造器注明原生主题并局部抑制。

定位实现依据 Android 官方 [PopupWindow 文档](https://developer.android.com/reference/android/widget/PopupWindow#setIsLaidOutInScreen(boolean))：API 29+ 使用绝对屏幕坐标；API 26–28 保留平台默认的弹窗装饰布局方式。该版本判断由 lint 检查，旧系统视觉效果未做实体机验证。

## 复现

仅在专用测试模拟器操作。测试会创建及清理测试谱库，不要在真实用户数据上运行整套 instrumentation。

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb -s <test-emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <test-emulator> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <test-emulator> shell am instrument -w -e class org.folio.score.Ui12Test,org.folio.score.AudioTest org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

覆盖升级单独运行 Upgrade121Test：1.2 上 -e upgrade121Phase seed，覆盖安装 1.2.1 后 -e upgrade121Phase verify。测试 APK 与目标 APK 需签名兼容。常规测试未传阶段参数时跳过该项。

本轮不重复对网络内容抓取或钢琴硬件作验证；它们的实现没有修改。相机识别率继续以实际演奏反馈为准。

发行文件仍分正式签名与早期安装兼容签名两组；源码包排除私钥、本机配置、SDK、缓存和用户诊断。完整清单与 SHA-256 位于 dist/SHA256SUMS.txt。


截图记录：2560×1600 平板横屏与 1080×1920 手机竖屏，位于 docs/screenshots/v121；只使用自动生成的测试谱与测试分类，没有用户乐谱图像。
