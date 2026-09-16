# 1.0.1 验证记录

验证日期：2026-09-14。versionCode 7；正式签名与升级签名均为非 debuggable release 构建。原 1.0.0 和 1.0.1-test1 产物保留。

## 本轮依据

分析了用户放在工作区的首份诊断目录 `folio-diagnostics-20260914-224915`，结论和参数变化见 [更新说明](UPDATE-1.0.1.md)。原始反馈不放入开源源码包。特别发现 2448×2448 实际输入、约 110 ms 挥手采样间隔，以及设置窗口拦截实际翻页；因此没有把问题笼统归结为“动作不标准”。

## 自动验证

| 检查 | 结果 |
| --- | --- |
| JVM 单元测试 | 31 通过：CoreTest 9、InputTest 9、DiagnosticRulesTest 7、Camera101Test 6 |
| API 35 平板模拟器回归 | 30 通过：DeviceTest 8、IterationTest 3、AudioTest 5、ReleaseTest 5、DiagnosticsTest 5、Camera101DeviceTest 4 |
| 最终升级 release APK / 手机尺寸 | Camera101DeviceTest 4 项再次通过 |
| Release lint | 0 errors、46 warnings，主要为现有国际化、原生 Switch 建议等 |
| APK 签名 | 正式证书、升级证书分别与原安装系列一致 |
| 16 KiB | 10 个 64 位原生库 ELF 验证通过；APK zipalign -P 16 通过 |

新增覆盖：

- 左右眼分别校准基准；闭眼启动不能建立基准；长时间丢失脸部后重新校准。
- 双眼短暂自然眨眼不触发，停留闭合触发一次，持续闭眼不会连翻。
- 单眼模式允许另一眼部分闭合，仍要求左右差异。
- 快速双帧挥手需要两个张掌及一致手部证据；小幅位移、纵向跳变、证据不足不触发。
- 2448×2448 带行填充的 RGBA 输入只生成 640×640 图像，检查颜色和边缘像素。
- CameraX 分辨率候选过滤；无低分辨率时选择最小候选。
- 相机命令在翻页配置持有焦点时真正改变页码；暂停后仍拦截。
- `C:67:0 / C:66:0` 旧标准踏板绑定迁移并保留通道；再次打开不反复交换。模拟 CC67 输入实际下一页、CC66 实际上一页。

挥手位移门槛调整后，旧单元测试中原先应低于门槛的中间采样点相应改小，继续覆盖“位移不足不翻、达到门槛翻、收手后可再翻”。没有关闭旧测试来掩盖失败。

## UI 与保存路径

平板 2560×1600 / density 320，手机 1080×2400 / density 420。手机上实际操作：读谱菜单 → 翻页配置 → 滚动到问题反馈 → 标记 → 保存诊断 ZIP → Android 文件保存器；回到配置窗口后，将 ZIP 拉回解析成功。记录包括问题标记、输入来源与页码事件。

最终升级 APK 覆盖安装成功；versionName 1.0.1、versionCode 7，包标记无 DEBUGGABLE。诊断保存使用已有日志格式，通过 Activity Result API 与读谱页面原有导入导出共存。

本地证据（`.work/` 不进源码包）：

- `feedback1-updated-summary.json`
- `101-validation.log`、`101-device.log`、`101-release-build.log`、`101-release-device.log`
- `101-formal-signing.log`、`101-upgrade-signing.log`、`101-native-pages.log`
- `101-settings-footer.png`、`101-settings-export.zip`、`101-settings-export-summary.json`

## 验证范围

模拟器前摄为 emulated 模式。真实用户反馈说明上一版存在问题；本次使用其日志定位并改进，但尚未获得新版本在该平板上的识别率和耗时，不能宣称已实测解决所有快挥/轻闭问题。模拟器测试证明处理尺寸和规则行为，不等于实机性能基准。本轮没有重新实测物理电钢琴蓝牙链路，踏板协议及去重判定保留，验证了绑定迁移和收到 MIDI 消息后的方向。

本轮提供包含 OCR 的构建；没有新增 no-OCR 安装包。相机模型未更换，也未增加网络能力。
