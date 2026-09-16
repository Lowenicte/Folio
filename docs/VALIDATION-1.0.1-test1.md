# 1.0.1-test1 验证记录

验证日期：2026-09-14。代码与安装包版本：1.0.1-test1 / versionCode 6。

## 结果

| 验证 | 结果 |
| --- | --- |
| JVM 单元测试 | 25 通过：原有 18 + 新增 7 |
| Android 回归 | 26 通过：DeviceTest 8、IterationTest 3、AudioTest 5、ReleaseTest 5、DiagnosticsTest 5 |
| 1080 × 2400 / density 420 手机诊断页 | 1 个界面测试通过，并检查截图 |
| 最终非 debuggable 升级 APK | 覆盖安装成功；2 份已有测试乐谱保留 |
| 最终 APK 相机管线与日志关联 | 2 个测试通过；导出中有 wink_frame、wave_frame、camera_frame、page_turn |
| 实际 SAF 导出 | 从首页菜单进入 → 标记眨眼未触发 → 系统保存器保存 ZIP；重新读取成功 |
| 导出解析工具 | 可读取实际保存的 ZIP，识别会话、问题标记、模型记录、推理耗时和页码事件 |
| Release lint | 0 errors / 45 warnings，主要是项目已有的国际化、原生 Switch 建议等；新诊断界面也有同类提示 |
| 签名 | 正式证书与原 1.0.0 一致；upgrade 证书与旧开发版本一致 |
| Android 16 KiB | 10 个 64 位原生库 ELF 对齐验证通过；upgrade APK zipalign -P 16 通过 |

## 新增测试覆盖

- 闭眼评分 0.38 的刻意单眼闭合可以在低阈值下触发；保持闭合不能重复翻页。
- 双眼同时闭合、另一眼未充分睁开、丢失脸部和过长帧间隔不触发。
- 快速连续三点挥手，以及中途才确认张掌、单帧张掌分类丢失能够使用连续轨迹。
- 未确认张掌、单次大跳变、手部跟踪丢失后出现另一只手不会拼接触发。
- 日志轮转容量上限、保留最新记录、JSONL 完整行、关闭后不再采集、清空及导出。
- 异常摘要过滤消息中的路径，导出配置不含蓝牙地址。
- Java 崩溃归档写入路径独立于日志工作线程，导出与清空可以处理归档。这里调用归档函数验证，不宣称已模拟所有真实崩溃场景。
- 输入来源与实际翻页前后位置对应。

## 测试环境与限制

Android API 35 x86_64 模拟器 FolioTablet，平板 2560 × 1600 / density 320；另外验证手机 1080 × 2400 / density 420。前摄为模拟器 emulated 模式，无真人输入。

因此本轮验证的是模型运行、事件链路、规则行为、日志和 UI；没有测定实机眨眼/挥手成功率，也没有连接 FP-30X / P-525。8 MiB 日志上限通过同实现的小容量轮转测试验证；没有进行长时间满负载/磁盘写满测试。未执行本测试版 no-OCR 构建；提供的测试安装包含 OCR。

初次构建测试因 Android Java API 不包含 Files.readString，已改为 readAllBytes。初次设备命令误包含 JVM 测试类 InputTest；随后不恰当的测试类顺序使 ReleaseTest 写入的双页偏好影响 DeviceTest 的共用演示谱。按原回归顺序使用干净的专用模拟器测试数据重新运行，26 项全部通过。这两项运行问题记录在本地日志中。

## 可复查的本地记录

构建与执行输出留在项目 `.work/`（不加入开源源码包）：

- `test1-release-build.log`、`test1-final-debug.log`
- `test1-device-final.log`、`test1-phone.log`、`test1-release-camera.log`
- `test1-formal-signing.log`、`test1-upgrade-signing.log`、`test1-native-pages.log`
- `test1-ui-export.zip`、`test1-ui-export-summary.json`
- `test1-camera-export.zip`、`test1-camera-summary.json`
- `test1-diagnostics-final.png`、`test1-diagnostics-phone.png`

安装与反馈操作见 [测试版指南](TEST-1.0.1-test1.md)。
