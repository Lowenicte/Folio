# 1.4.2-test1 启动诊断验证

日期：2026-09-16。此版用于定位小米 Pad 8 Pro / Android 16 的原生退出 134，尚未确定实机根因，不能作为“134 已修复”的正式版结论。证据和改动见 [DEBUG-134-20260916.md](DEBUG-134-20260916.md)。

## 已执行检查

- 原始引擎 jar 与双 ABI Android 启动器重新构建，运行组件重新生成成功。Audiveris 识别算法未修改；引擎入口只新增一条启动标记。
- `assembleRelease`、`assembleDebugAndroidTest`、`testDebugUnitTest`、`lintRelease` 成功。63 项单元测试通过，0 失败、0 跳过；Lint 0 错误、63 条已有警告。
- 专用 Android 16 / API 36 / x86_64 / 4 KiB 模拟器安装 release APK 成功。版本 `1.4.2-test1`，versionCode 14，minSdk 26，targetSdk 36，关闭 debuggable。
- `EngineFailureDeviceTest` 两项通过：相同参数的 JVM 在不读取谱面的情况下启动成功；真正以 SIGABRT 退出的测试子进程得到 134，关闭详细记录仍能保存并导出 `last-engine-failure.json`，清空记录后该摘要删除。
- `Structure14DeviceTest` 共 11 项，10 项通过、0 失败、1 项跳过。覆盖原创 PDF / JPEG 的真实 Audiveris 分析、分析取消后保留配置、编辑保存、跨页模型、播放和双页 / 半页显示。需要外部私人 PDF 夹具的 `actualAudiverisPdfImportAndPaperViewport` 因本模拟器未放入夹具而跳过；不将它计作通过。测试使用应用原创夹具，未把用户诊断包或私人谱面打入 APK / 源码。
- APK 中 3 个运行组件压缩包与 ARM64 / x86_64 两个启动器的 SHA-256 均符合内置 manifest。
- 签名证书 SHA-256 与 1.4.1 相同：`52e4e53f6aa4da4c126b27fea90b2fdeb85c9683f2b7dcc71ea5c086c02e562a`。旧 1.4.1 APK 文件未改动。

运行组件 ID：`a0660b03599af0518a76d563b334859f4c34694927f72b55d459c0b62bb0001d`。

APK：`folio-1.4.2-test1-upgrade.apk`，179000966 字节，SHA-256：`4a5386c05de5ffdafeb3a3854ed706c81b0e7028a770d4268acd07eb51e090bb`。

## 交付与边界

增量源码包 `folio-1.4.2-test1-source-update.zip` 需覆盖解压在原 `folio-1.4.1-source.zip` 上。它包含本轮全部源码改动以及变化的预构建运行组件；未变化的对应源码、依赖和运行库保留在基础包。源码打包排除项目根 `res` 的用户诊断输入。原始验证日志位于工作区 `res/audiveris-startup-20260916`，不进入源码包。

模拟器为 x86_64，不是用户的 ARM64 小米实体平板。系统版本相同不代表 CPU / 厂商系统环境相同；实机仍需覆盖安装后分析一页并导出诊断。平台日志权限可能限制 native logcat 内容，导出摘要会如实说明不可用。未完成相机、蓝牙硬件、16 KiB 内存页以及长时性能回归，本轮未修改这些算法或策略。
