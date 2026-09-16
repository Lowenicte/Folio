# Folio 1.1 验证记录

验证日期：2026-09-15。versionName 1.1，versionCode 8，minSdk 26、targetSdk 36。交付为本地发行产物；未上传应用商店或公开代码仓库。

## 依据与实现范围

阅读工作区 `sheet_review.md`，结合既有架构、相机诊断和在线找谱调研，选择适合当前单谱 / 单伴奏模型的功能。完整功能与暂缓项见 [更新与操作说明](UPDATE-1.1.md)。原始用户报告和诊断包不放入开源源码包。

保留已有 CameraX、MediaPipe、MidiManager、单 AudioTrack PCM 混音、ScoreImporter 和 LinkedDirectories 接口。手部模型从已记录来源的官方 Gesture Recognizer 包提取未经修改的 Hand Landmarker；删除发行包中的旧静态分类模型，保留模型来源、许可及 SHA-256。

## 已执行检查

| 检查 | 实际结果 |
| --- | --- |
| JVM 单元测试 | 42 通过：原有 31 + Iteration11Test 11；发布构建再次执行通过 |
| API 35 平板模拟器回归 | runner 报告 OK (40 tests)：37 项执行通过，DirectoryTest 1 项及旧 UpgradeTest 2 项因缺少指定前置夹具跳过 |
| 最终升级 release APK / 手机尺寸 | 13 项通过：Camera101DeviceTest 4、Iteration11DeviceTest 6、OnlineNetworkTest 1、ReleaseTest 的离线模型与相机生命周期 2 |
| 实际网络 | Android 上向 Mutopia 搜索 Chopin、检查分页、读取 id=1 作品许可与 PDF 版本，下载实际 PDF，经 ScoreImporter 导入并用原生 PageSource 渲染；调试版及最终升级发行包均通过 |
| 1.0.1 → 1.1 覆盖升级 | 先安装 dist/folio-1.0.1-upgrade.apk，在旧版写测试夹具，再 install -r 最终 1.1 升级包；Upgrade11Test 的 seed / verify 各 1 项通过 |
| 发布构建 | assembleRelease、bundleRelease、testDebugUnitTest、lintRelease 成功 |
| Release lint | 0 errors、55 warnings；包含现有字符串国际化、界面控件建议等，未宣称零警告 |
| 签名 / 版本 | 正式证书、早期安装兼容证书分别与 1.0.1 对应系列相同；两个 APK 均为 1.1 / 8，非 debuggable |
| 原生库 | 10 个 64 位 ELF 的 16 KiB load segment 对齐通过；APK zipalign -c -P 16 4 通过 |
| UI | 检查 2560×1600 平板横屏阅读 / MIDI 配置 / 在线入口，以及 1080×1920 手机在线入口截图，未见控件重叠或按钮文字截断 |

### 本轮新增覆盖

- 个体睁闭眼标定在小开合范围下仍能归一化；低对比样本不接受；闭合保持后只有重新睁眼才提交；自然短眨眼与丢脸不提交。
- 两帧侧向滑动不依赖 Open_Palm 分类，检查双方向、边缘起点、排除区域、换手与长帧间隔。
- CC 按下 / 松开 / 指定值（包括 0）、Note On / Note Off 与速度 0、Program Change、双次输入的通道隔离；实际 ReaderAction 能启停节拍器。
- 预备拍结束和 A–B 回绕的精确帧边界；实际 AudioTrack 预备拍期间伴奏位置不前进、变速和循环的位置有效；仅可视节拍保留节拍标记而不修改 PCM 样本。
- 新练习设置与在线来源字段的 JSON 往返及 saveReading 合并保留；老 JSON 使用兼容默认值。
- Mutopia HTML 解析的标题实体、许可、分页、A4 / Letter；实际 PDF 内容校验；网页收藏保存和在线界面启动。
- 覆盖升级保留谱名、BPM、位置、收藏、矢量笔迹、书签和伴奏翻页点，并把自定义 Note / CC 通道及 450 ms 双次窗口迁移成新规则。

## 可复现命令

仅在专用测试模拟器执行，常规回归会写入 / 清理测试谱库。私有签名配置不包含在源码中。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
adb -s <test-emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <test-emulator> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <test-emulator> shell am instrument -w -e liveNetwork true org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

网络检查默认跳过，显式传 `-e liveNetwork true` 才访问网站。升级检查显式选择 `-e class org.folio.score.Upgrade11Test`，在旧 1.0.1 上运行 `-e upgrade11Phase seed`，覆盖安装 1.1 后传 `-e upgrade11Phase verify`；测试 APK 需与升级签名兼容。

## 未覆盖与实机反馈重点

- 模拟器证明算法状态机、模型加载、帧处理和应用调用链正常，不证明实际演奏中的眨眼 / 挥手成功率。未使用真实眼型、光照和快速挥手视频计算召回率，也未训练眼部 CNN。
- FP-30X / P-525 的蓝牙连接、USB MIDI 枚举和实际按键 / 踏板输入仍需实机；此轮未新增 MIDI 输出或硬件时钟同步。
- AudioTrack 检查为位置与输出逻辑；保调听感、真实声卡 / 蓝牙音频延迟尚未做环回测量。
- 本次没有重新取得 SAF 测试目录授权，因此专用目录集成测试跳过；在线写入关联目录复用已存在的移动实现，仍应在用户目录中实测权限与同名处理。
- IMSLP / MuseScore 本版走官方网页，不承诺原生直下；Mutopia HTML 未来变动可能影响解析，一次成功不能代表所有网络和地区。
- 未进行 Android 8–16 实体设备矩阵、全面无障碍、持续数小时温升或超大谱库性能测试。API 兼容性以静态检查和当前 API 35 运行结果为界。

建议首次启用眨眼先进入“翻页配置”完成睁眼 / 闭眼 / 睁眼标定；需要反馈时先开启“记录调试信息”，测试后在同一配置页保存诊断包。记录数值与动作，不保存相机图像。

## 交付与开源准备

- `folio-1.1-upgrade.apk`：兼容早期测试 / 升级安装的签名，正式 release 代码，非调试应用。
- `folio-1.1.apk` / `.aab`：原正式发行证书签名；已安装正式签名系列时用 `.apk` 覆盖。
- `folio-1.1-source.zip`：源码、测试、文档、依赖与模型许可；排除私钥、签名配置、SDK、开发机缓存、构建目录和用户诊断。
- `SHA256SUMS.txt`：发行文件校验值。正式包与升级包 ZIP 内有效载荷一致，仅签名不同。

正式证书 SHA-256：`6e5e61768e9210dbf75b3e3785b903ef1d75d28c7c189e7ceaa21b028296f793`。

升级证书 SHA-256：`52e4e53f6aa4da4c126b27fea90b2fdeb85c9683f2b7dcc71ea5c086c02e562a`。
