# 0.2.2 验证记录

2026-09-14。专用 Android 15 / API 35 x86_64 模拟器，未使用用户实体设备或个人谱库。

## 最终结果

| 项目 | 结果 |
| --- | --- |
| OCR APK | 79,466,959 字节；9 项 JVM 测试通过；Lint 0 errors、38 warnings |
| 无 OCR APK | 35,437,000 字节；9 项 JVM 测试通过；Lint 0 errors、38 warnings |
| OCR 平板集成测试 | `OK (16 tests)`，33.621 秒 |
| 无 OCR 平板集成测试 | `OK (16 tests)`，31.714 秒 |
| OCR 手机尺寸音频与按钮回归 | `OK (5 tests)`，4.789 秒；1080×2400 / 420 dpi |
| APK 校验 | 两包通过 v2 签名验证、ZIP 完整性、`zipalign -c -P 16 4`；包名 `org.folio.score`、versionCode 4、minSdk 26、targetSdk 36 |

两包签名证书与 0.2.1 相同，支持覆盖升级。无 OCR 包没有 ML Kit 资产，两包均保留 6 个 CC0 点击样本。本次没有增加第三方依赖。Lint 新增两项提示分别为磁盘可用空间 API 建议、仅在代码中创建的组合控件缺少 XML 构造器；其他主要是字符串国际化、依赖、控件与 RTL 提示，没有屏蔽错误检查。

## 音频关键验证

1. 对 22.05 / 44.1 / 48 kHz 的单、双声道 WAV 走真实平台解码链路，核对帧数、时长、左右声道和缓存复用。
2. 用 Android 原生编码器生成 44.1 kHz 立体声 AAC / M4A，再用应用解码器准备 PCM；核对采样率、时长范围和一秒位置的可读取非零内容。没有借用只在 JVM 上模拟的解码器。
3. 44.1 / 48 kHz、137 BPM、首拍偏移 275 ms，把伴奏拍点标记与实际 `PcmMixer` 输出逐帧比较；使用不对齐拍点的 317 帧分块，确认拍点不依赖缓冲块边界。中途接入时不会把接入时刻当新首拍。
4. JVM 拍点测试覆盖 22.05 / 44.1 / 48 / 96 kHz、20 / 80 / 137 / 299 BPM、负 / 零 / 正偏移及第 100000 拍，核对整数帧边界，没有逐拍累积误差。另检查叠加峰值与正负幅度不溢出。
5. 真实 ReaderActivity 中点击主按钮：独立节拍 → 加入伴奏 → 关 / 开节拍。核对实际 `AudioTrack` 与播放实例在伴奏中开关节拍时保持同一对象，音频继续推进。逐一打开、关闭三个详细设置面板，播放状态保留。
6. 跳转、循环、归零及独立音轨启停继续运行原有设备回归；新归零用例同时核对两个音频进度、第一页和按钮关闭状态。
7. 在解码任务被阻塞时先请求播放，再归零；解除阻塞后确认不会偷偷开始播放。
8. 从实际绑定结果入口尝试损坏 WAV，确认旧绑定与旧文件保留；随后绑定有效 44.1 kHz 单声道 WAV，确认使用已经准备的 PCM、替换成功且保持暂停。

原有 PDF / 图片包 / GP / MusicXML 导入、OCR、备份恢复、批注持久化、混合半页像素、缓存冷加载、120 个目录浏览和展示偏好测试继续通过。数据库与备份格式不变。目录移动和历史迁移的范围见 [0.2 验证](VALIDATION-0.2.md)，窗口缓存细节见 [0.2.1 验证](VALIDATION-0.2.1.md)。

## 实际界面与验证边界

检查平板 2560×1600 与手机 1080×2400：附着设置入口、深绿开启态、按钮组换行、批注快捷工具和详细设置的可见性。截图来自运行中的应用：

- [平板阅读工具栏](screenshots/reader-tablet-v022.png)
- [手机工具栏与批注开启态](screenshots/reader-phone-v022.png)
- [手机节拍器详细设置](screenshots/tempo-phone-v022.png)

验证证明应用内的混音帧坐标与控制状态一致，**不等于测量了实体扬声器、蓝牙或屏幕光标的端到端延迟**。未进行实体设备听感、长录音压力、多厂商解码器矩阵测试；本次音频格式实测为上述 WAV 与 AAC。固定 BPM 仍不能自动追随有自由速度的录音。PDF OMR 与逐小节光标没有实现，见 [调研记录](RESEARCH-PDF-CURSOR.md)。

## 复现

仅使用专用空白模拟器，`DeviceTest` 会清理非体验谱数据。

```sh
./gradlew :app:clean :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm clear org.folio.score
adb shell am instrument -w -e class org.folio.score.DeviceTest,org.folio.score.IterationTest,org.folio.score.AudioTest org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

无 OCR 构建加 `-PwithOcr=false` 并执行 clean。`AudioTest` 的所有音频与 PDF 夹具由测试生成，源码包不包含用户乐谱或伴奏。
