# 1.4.2-test2 指针标签兼容验证

日期：2026-09-16。本轮依据 01:07 用户诊断中的 `Pointer tag ... was truncated` 与 VM Thread SIGABRT，加入独立识谱子进程的分配器兼容措施。不是单纯增加日志，也未修改 Audiveris 算法。直接触发原因、实现及内存保护取舍见 [排查记录](DEBUG-134-20260916.md)。

## 本轮结果

| 检查 | 结果 |
| --- | --- |
| 原生组件 | NDK 27.2 双 ABI 构建成功；ARM64 ELF 含 `mallopt@LIBC_O`、malloc/free，使用 NDK 公共接口 |
| Gradle | assembleRelease、assembleDebugAndroidTest、testDebugUnitTest、lintRelease 成功 |
| 单元测试 | 63 项通过，0 失败、0 跳过 |
| Lint | 0 错误、63 警告 |
| Android 16 / API 36 / x86_64 实际测试 | 3 项通过，0 失败、0 跳过：启动自检（含兼容阶段早于 JLI 的标记断言）、真实 SIGABRT 子进程摘要在关闭详细记录时保存/导出/清除、原创 PDF 的 Audiveris 分析/确认保存/取消 |
| 覆盖安装 | 在专用模拟器上覆盖 test1 成功；仍为 org.folio.score、相同升级签名，保留应用数据 |
| APK | 1.4.2-test2 / versionCode 15，minSdk 26、targetSdk 36，关闭 debuggable；3 个资源压缩包和两个启动器哈希均符合 manifest |

非 ARM64 分支会记录 `reason=non_arm64`，本机 x86_64 测试没有执行 ARM64 标签关闭逻辑。ARM64 实体机复测仍必需，不能把上述模拟器通过写成“小米设备已经通过”。ARM64 / API 31+ 的设备测试包含 `applied=1 tagged=0` 断言，后续连接该类测试设备时会实际检验。test1 的其他读谱回归记录保留，本轮没有重复全部 UI 或相机/MIDI 硬件测试。

APK：`folio-1.4.2-test2-upgrade.apk`，179001486 字节，SHA-256：`8350df4624a7be12559ea82c8cb299e2c17a181f63b0f0466249526fa43ffe5c`。

运行组件 ID：`05714ec819d9044e06b7ea2b4f465274af8879e1bff72a5c64c465b5f3f5cd2b`。升级签名证书 SHA-256：`52e4e53f6aa4da4c126b27fea90b2fdeb85c9683f2b7dcc71ea5c086c02e562a`。

增量源码包 `folio-1.4.2-test2-source-update.zip` 覆盖在原 1.4.1 完整源码包上使用，含 test1 及 test2 全部改动、对应源码与更新后的运行组件；无需先覆盖 test1 增量包。源码包不包含用户输入的诊断 ZIP / 谱面。原始日志位于工作区 `res/audiveris-startup-20260916`。

请在小米设备覆盖安装后先分析一页；若通过再分析整谱。若仍失败，导出 ZIP 并检查新时间戳的 `last-engine-failure.json`；其中应能看到 `stage=heap_compat ... applied=1 tagged=0`。这是当前运行库的兼容措施，尚未修复或定位运行库中具体丢失标签的指针操作；后续升级到兼容运行库应移除此措施。
