# Folio 1.3 验证记录

2026-09-15 · versionName 1.3 / versionCode 11 · 数据库 schema 3。

## 具体覆盖

- 纯 Java：两组钢琴谱表、单谱表、短符干干扰、双小节线、轻微倾斜、空白与取消；播放顺序中的反复、编号越界、错误区间、过长输入。
- 原创 PDF：每页两组、每组三小节，3 页得到 18 个候选；未确认不启用；确认后的顺序 / 坐标关闭重开保留；取消重新分析不清空旧结果。
- 原创排版练习谱：带 Bravura 谱号及拍号，每页 5 组、每组 4 小节，整首 3 页 60 小节。初次测试暴露谱号前导区多算小节，补充短前导区启发式后通过。该结果不等于扫描谱通用准确率。
- JPEG：将原创 PDF 渲染并以质量 85 压缩为图片，通过相同 PageSource / 分析流程得到预期 6 个小节。
- 时间模型：6/8、附点四分音符 = 60；0.75 四分音符拍长的弱起；反复出现、首拍偏移、开始前 / 结尾位置。JSON 往返和无效坐标拒绝。
- 播放：实际 PracticeTransport 时钟驱动跨页，手动翻页暂停；光标、纸色与双页原谱叠加显示。没有把纯计时测试当成端到端音画延迟测量。
- 半页动画：中间帧同时含滑出红色页和滑入蓝色页；另一半仍为原红色页；结束后旧帧释放、页码正确。原有双页最后一页、滑动一页和右页笔迹归属回归通过。
- 完整备份 / 恢复携带 `structure.json`，更换恢复后乐谱 ID 不影响原页坐标；旧分类与元数据合并仍通过。
- 目录窗口仅显示当前层名；“本机”只导航，选择按钮才提交；手机和平板可滚动。分类弹窗、触控取消、四个输入页签与工具栏对齐回归。

## 执行结果

| 检查 | 结果 |
| --- | --- |
| JVM | 54 项通过；发布构建包含 testDebugUnitTest |
| 发行包平板回归 | StructureDeviceTest 7、Ui12Test 6、AudioTest 6、ReleaseTest 5、Organization12Test 3；共 27 项 |
| 发行包手机竖屏 | StructureDeviceTest 7、Ui12Test 6；共 13 项 |
| 实际覆盖升级 | 先装 1.2.1，seed 后 install -r 1.3；seed / verify 各 1 项通过，保留多分类、笔迹、页码、书签、翻页点、标定与踏板映射 |
| 发布构建 / lint | clean、assembleRelease、bundleRelease、testDebugUnitTest、lintRelease 成功；0 errors、61 warnings |
| 发行校验 | 正式证书与旧系列一致；upgrade 证书与早期系列一致；两 APK 均非 debuggable、载荷相同；10 个 64 位 ELF 的 16 KiB 对齐、两 APK zipalign、模型校验与源码排除检查 |

运行环境为专用 API 35 x86_64 模拟器：平板 2560×1600 / density 320；手机视口 1080×1920 / density 420。检查后恢复视口。没有向用户实体设备安装或清理数据。

调试中还发现新引入 Java record 的 Android 测试运行时 RecordTag 兼容问题，改为与现有代码一致的普通不可变类后通过。分类保存测试曾在 AlertDialog 异步回调交付之前读取结果，补充等待主线程空闲后通过；未绕过产品行为或删掉断言。

## 复现

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb -s <test-emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <test-emulator> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <test-emulator> shell am instrument -w -e class org.folio.score.StructureDeviceTest,org.folio.score.Ui12Test,org.folio.score.AudioTest,org.folio.score.ReleaseTest,org.folio.score.Organization12Test org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

覆盖升级独立使用 Upgrade13Test，旧版运行 `-e upgrade13Phase seed`，覆盖安装后运行 `-e upgrade13Phase verify`。测试 APK 需要与目标 APK 签名兼容。整套 instrumentation 仅用于专用测试设备，包含创建和清理夹具。

## 未覆盖与实机反馈

没有大规模真实扫描语料的准确率数据，没有测量弹琴时的音画延迟、长期温升或低端平板分析耗时；没有重新验证实体钢琴 / 相机识别率。仍需用户用典型短谱确认小节、弱起、反复和首拍偏移是否实用。首版光标只提供小节内近似进度，不识别音符节奏或听奏跟随。

源码包排除 SDK、缓存、私钥、本机配置及用户研究 / 诊断资料；校验和见 `dist/SHA256SUMS.txt`。截图为原创测试谱与测试界面。
