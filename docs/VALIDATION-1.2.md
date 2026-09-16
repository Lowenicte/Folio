# Folio 1.2 验证记录

验证日期：2026-09-15。versionName 1.2，versionCode 9，minSdk 26、targetSdk 36。交付为本地发行产物，没有上传商店或公开仓库。

## 反馈证据与判断

读取 res 中 2026-09-15 09:39:59 导出的诊断包。元数据表明导出时 recording=false；保留的 28,725 条事件主要是 MIDI 输入和决策，其中 midi_message / midi_decision 各 14,356 条，实际时间为 9 月 14 日 23:29–23:33（北京时间）。没有本次眨眼 / 挥手相机帧事件，因此不能从该日志推算本轮相机帧率或快速挥手漏检率。

保留设置包括单眼模式、150 ms 保持、85 阈值、个体眼部标定和 CC66 / CC67 方向。旧崩溃记录属于前一天 BluetoothMidi.connect 回调空对象，1.1 已有主要空值防护，本轮补充设备信息及端口附着异常处理。

结合用户描述与现有规则，确认强制左右差值和低于用户设置的重新睁眼阈值可能阻挡输入，针对这两处修改并增加测试。没有把原始诊断、设备信息或用户乐谱打入开源包。

## 已执行检查

| 检查 | 结果与范围 |
| --- | --- |
| JVM | 48 项通过，0 失败 / 错误 / 跳过；发布构建再次执行通过 |
| API 35 平板 debug 回归 | runner OK (47 tests)：42 项执行通过，5 项需专用夹具或升级阶段参数而跳过；该轮包含真实 Mutopia 网络检索 / PDF 下载导入 |
| 最终 upgrade release APK / 手机尺寸 | AudioTest 6、Organization12Test 3、Ui12Test 2、Camera101DeviceTest 4、Iteration11DeviceTest 6、ReleaseTest 5，共 26 个不同测试均有通过结果，见下文夹具修复记录 |
| 1.1 → 1.2 实际覆盖升级 | 旧 1.1 APK 写入 DB2 夹具，install -r 最终 1.2-upgrade APK 后验证 DB3；seed / verify 各 1 项通过 |
| 发布构建 | clean、assembleRelease、bundleRelease、testDebugUnitTest、lintRelease 成功 |
| Release lint | 0 errors、58 warnings；仍有现有字符串国际化、布局建议等，未宣称零警告 |
| 签名与 manifest | 正式 / 兼容升级证书与之前对应系列相同；1.2 / 9、非 debuggable；没有测试 DocumentsProvider 或授权 Activity |
| 原生库与 APK 对齐 | 10 个 64 位 ELF 的 16 KiB load segment 检查通过；两种 APK 的 zipalign -c -P 16 4 通过 |
| UI 截图 | 2560×1600 平板横屏与 1080×1920 手机竖屏：翻页页签、眨眼 / 嘴部设置、谱库、在线源选择与下载目的地；内容可滚动，未见控件重叠 |

最终发行包首轮 26 项中有 25 项通过，1 项在测试用 SAF 授权前置失败：NoDisplay Activity 正在结束时复用同一任务可能丢失新的 rootId，未进入该项文件操作断言。测试夹具改为每次独立授权任务，再运行 Organization12Test，3 项全部通过；这次只改 androidTest，没有修改发行 APK。音频缓存清理是 debug 全回归之后的最后一处产品改动，最终发行包的 AudioTest 已覆盖该改动及既有音频功能。

## 关键覆盖

- 阈值 85、一眼 90 / 另一眼 82 可分向触发；两眼同时过阈值不误判；额外差值选项仍有效。保持、重新睁眼提交和丢失输入的保护继续生效。
- 张嘴三段个体标定、幅度不足拒绝、保持后闭嘴提交一次。三分之一秒双点挥手轨迹规则通过；这不是实机视频识别率测试。
- 四个页签切换只显示对应设置；默认关闭相机；发行包模型加载、分析与暂停释放资源。
- CBZ 两页生成和渲染，A → B → 本机真实移动，多分类成员与书签保留；删除分类不删除谱面；默认移除谱库保留外部原件、显式删除才移除受管理原件。
- 未管理来源只复制；已管理但尚未扫描的源文件导入时实际移动；同名冲突拒绝覆盖，两个原件均保留；伪造未管理 sourceUri 拒绝外部删除。
- 多分类 JSON / saveReading 保留；完整备份恢复分类映射并放回私有存储；目录 × 分类交集筛选。
- 删除谱面同时清理原始伴奏与已解码 PCM；两个读取者仍持有缓存时延迟至最后 close 才清理。
- 覆盖升级保留普通旧分类的完整路径名、真实目录和源 URI、标题、BPM、批注、书签、翻页点及 85 阈值；真实目录不再隶属于虚拟分类。

## 复现

只在专用测试模拟器执行，测试会写入 / 删除测试谱库；不要对自己的谱库直接运行整套测试。

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb -s <test-emulator> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <test-emulator> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <test-emulator> shell am instrument -w -e liveNetwork true org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

实时网络检查只有显式 liveNetwork=true 才访问站点。专用目录夹具由测试 APK 提供，真实运行 DocumentsContract 文件 API；它不替代不同厂商 DocumentsProvider 的实测。

升级测试显式选择 org.folio.score.Upgrade12Test，在 1.1 上传 -e upgrade12Phase seed，覆盖安装 1.2 后传 -e upgrade12Phase verify。测试 APK 需要与目标包签名兼容；最终包测试使用兼容升级证书系列。

## 尚需实机验证

- 用户相机的实际采集尺寸、运动模糊、逆光、眼镜 / 琴架遮挡及演奏中眼型差异；未训练新的模型，也没有计算真实样本的精确率 / 召回率。
- 快速档会优先低分辨率采集，设备可以返回别的尺寸；同时开脸部检测时不会降到纯手部的小尺寸。建议先只开挥手比较，再组合开启。
- 张嘴先标定，首次可使用默认 75 / 350 ms；说话、打哈欠可能误触发。各输入均能独立关闭。
- FP-30X / P-525 真机蓝牙、外部存储提供商权限回收、断连和长时运行；现有测试没有连接实体钢琴。
- Android 8–16 实体设备矩阵、数小时温升、超大谱库和全量无障碍仍未覆盖。

反馈前在翻页配置开启记录，复现后在同处保存诊断。记录数值和规则原因，不保存相机照片。

## 交付

- folio-1.2-upgrade.apk：早期测试 / 升级安装兼容证书，正式 release 代码。
- folio-1.2.apk / .aab：正式证书系列；已装正式版使用该 APK 覆盖。
- folio-1.2-source.zip：源码、测试、文档、依赖与模型许可；排除 SDK、构建目录、密钥、本机配置、缓存和用户诊断。
- SHA256SUMS.txt：产物校验值。两种 APK 有效载荷相同，只有签名不同。

正式证书 SHA-256：6e5e61768e9210dbf75b3e3785b903ef1d75d28c7c189e7ceaa21b028296f793。

兼容升级证书 SHA-256：52e4e53f6aa4da4c126b27fea90b2fdeb85c9683f2b7dcc71ea5c086c02e562a。
