# Android 本机 Audiveris

本版在安卓设备上离线运行 Audiveris 5.11.0 的原始识别流程，不依赖电脑、局域网或远端服务。实现方式是随 APK 打包 Android OpenJDK，在独立子进程中执行从源码编译的引擎。它不是把全部 Java2D/Swing 改写成 Android Canvas 的 Dex 版本。

## 数据流与边界

1. 阅读器继续使用 `PageSource`。PDF 由 Android `PdfRenderer` 渲染；图片沿用 EXIF 方向修正。分析图宽上限 1600，单页上限 360 万像素；逐页准备，不把整本位图留在内存。
2. `AudiverisAnalysis` 在工作线程准备 PNG 和 `job.json`。`MobileRuntime` 校验并解压 APK 中的组件到应用私有、不备份的目录。
3. APK 的原生库目录提供自有 `libfoliojava.so` 启动器，加载 Android OpenJDK 的 JLI。Java2D、字体、原分类器、自然样条和计算几何代码保留；OCR 改用同版本的 Android Tesseract/Leptonica 原生库。
4. `AndroidJob` 按上游 `ImageUtil` 转灰度，生成无损 TIFF，执行原始 LOAD→PAGE 全部 20 步和整书归并。上游明确判为无有效谱面的页跳过并保留页号；其他失败仍报错。全空白结果不替换用户数据。
5. `FolioStructureWriter` 读取保存后的 OMR，输出既有 schema 2 小节布局。它与 Python 导出器使用相同坐标规则，不读取 Slots；拍长来自 `expected`，不采用识别出的实际 duration。
6. 成功后才替换选定页范围的小节，并允许撤销、校对。取消或失败保留原配置。进程退出后清理临时 PNG、TIFF、OMR 和日志。

原版 `RunTable` 的唯一兼容修改仍是零维 run table 的 JAXB 反序列化修正，见 `omr-engine/serialization-compat.patch`。旧 `LayoutDetector` 已移到 `app/src/legacyTest`，只保留历史测试；生产构建不含旧识别器，也不会在失败时静默退回旧算法。`omr-core` / `omr-runtime` 是早期直接移植实验，不在生产依赖链中。

一次只执行一项分析。整谱最多 100 页，更长谱可逐页分析。首次安装组件至少需要 400 MB 可用空间；可用内存不足 600 MB 时提示重试。引擎堆按当前可用内存配置为 512–1200 MB；原生库还有额外内存开销。分析可能持续数分钟，建议保持应用在前台。当前未实现后台服务或中断续跑。

开启应用诊断后，记录运行组件 ID、ABI、页数、堆大小、完成阶段及耗时、退出码和脱敏异常堆栈。导出的诊断不含谱面图片或 OCR 文字。调试入口沿用翻页配置内的诊断导出。

## 兼容性

- 运行组件打包 `arm64-v8a`、`x86_64` 两种架构。应用最低 Android 8；目前完整设备测试为 API 35 的 x86_64 平板模拟器。ARM64 已交叉编译并打包，尚未在实体平板验证。
- **本机 OMR 暂不支持 16 KiB 内存页设备。** 自有启动器按 16 KiB 对齐，但固定的 OpenJDK 21.0.1 共享库仅有 4 KiB 对齐，不能把启动器的对齐当作整个运行时已兼容。应用在分析前明确提示；读谱和导入电脑分析文件仍可使用。商店广泛发布前需要升级/重编译运行时并补测。
- Android OpenJDK 保持该固定版本以复现实验，没有声称已经升级到最新安全版本。升级运行时、OCR 库或字体时，应重跑像素与布局对照。
- 对照的“一致”指同像素输入下的谱行、小节和最终阅读布局，不代表所有音高、音符关系和 MusicXML 字段完全一致。PDF 渲染器不同，像素也可能不同。

## 构建 APK

源码交付包包含预构建、带哈希清单的离线运行组件，解压后即可构建 APK，无需重新编译 OpenJDK。需要 JDK 17、Android SDK 36 和首次 Gradle 依赖下载；在 `local.properties` 配置 `sdk.dir`，或设置 `ANDROID_HOME`。

```sh
./gradlew :app:assembleDebug
```

`omr-mobile` 默认使用 `vendor/runtime`（源码交付包提供），否则使用 `build/generated/runtime`。构建前检查全部组件压缩包和两种 ABI 启动器的 SHA-256。可以用 `-PomrRuntimeRoot=/absolute/path/to/runtime` 指定另一套已生成组件。

## 修改引擎后重新生成组件

源码包包含 Audiveris 源码、许可明确的运行资源、固定依赖和清理后的组件。原始输入包不再分发；修改引擎或普通 Git 检出时，先运行下载脚本。脚本使用正常 TLS 与固定 SHA-256 校验，失败即停止，不在 App 内下载执行代码。

```sh
python omr-mobile/tools/fetch_inputs.py
./gradlew -PwithAudiverisEngine=true -PengineJdk=/path/to/jdk-21-or-newer \
  :omr-engine:jar :omr-engine:serializationRegression
python omr-mobile/tools/prepare_runtime.py --ndk /path/to/android-ndk/27.2.12479018
./gradlew -PomrRuntimeRoot=/absolute/path/to/folio-android/omr-mobile/build/generated/runtime \
  :app:assembleDebug
```

Python 脚本需要 Python 3.11 或更新版本。Gradle 仍以 JDK 17 运行；`engineJdk` 只指定编译原始 Java 21 引擎所需的 JDK。不要漏掉最后一步的 `omrRuntimeRoot`：源码包中的预生成组件不会自动随着引擎源码变化而更新。

`prepare_runtime.py` 检查 `RUNTIME-LOCK.json` 中的输入，使用 NDK 27.2 编译自有启动器，并重新生成压缩包与清单。原始依赖中的旧 JAI 已没有识别代码引用，故不编译、不随 APK 或源码包分发；其旧基线哈希保留在 `BACKEND-LOCK.json` 的排除记录中。

## 运行时来源和对应源码

- Audiveris 5.11.0：`9e1e55cd2746037d059345881c53e6a6754bffbd`；完整上游 Java 源码与资源在 `omr-engine/src/upstream`，AGPL-3.0-or-later。
- Android OpenJDK 二进制取自 [FoldCraftLauncher 固定提交](https://github.com/FCL-Team/FoldCraftLauncher/tree/72739538b8b682ff678c2f436de88c207c5f4f04/FCL/src/main/jreAssets/app_runtime/java/jre21)，不包含 FCL 的启动器应用代码。
- 二进制 `release` 记录 OpenJDK 源码提交 `060c4f7589e7f13febd402f4dac3320f4c032b08`（jdk21.0.1）。对应源码压缩包随源码交付位于 `omr-mobile/vendor/public-sources/openjdk21-source.zip`。
- Android 构建脚本及补丁取自 [Android-OpenJDK-Build](https://github.com/FCL-Team/Android-OpenJDK-Build/tree/484926dc8e6e8785dbd4928554ca12c328e16a3f)，同目录提供该固定提交的源码压缩包。按其中 Linux 构建流程安装 NDK r21、bootstrap JDK、FreeType 和 CUPS，应用 `patches/jdk21u_android.diff` 后构建对应 ABI。上游脚本有下载步骤；重建时应把 OpenJDK checkout 固定到上述提交，保留原版权和例外条款。
- 本次验证使用已发布的固定运行时二进制，**未从这些脚本重新构建 OpenJDK，也未证明运行时二进制逐字节可复现**。自有启动器和 Audiveris 引擎均由本项目源码构建。
- JavaCPP 1.5.13、Tesseract 5.5.2、Leptonica 1.87.0 的 Android 库来自 Maven Central；`RUNTIME-LOCK.json` 列出精确 URL 和哈希。源码包的 `omr-engine/vendor/sources/SOURCE-LOCK.json` 列出取得的依赖源码及缺失项。

Folio 自有应用整体发行采用 AGPL-3.0-or-later，原 Apache 文件授权与版权头保留；OpenJDK 保留 GPL-2.0 with Classpath Exception 及各组件附加条款。分发 APK 时同时提供本版对应源码和所有原有许可；见 [第三方声明](../THIRD_PARTY_NOTICES.md) 与 [源码索引](CORRESPONDING-SOURCE.md)。

1.5 / build 20：公开组件已剔除五个可选音乐字体和 JRE Lucida，保留默认 Bravura/Leland，并以 Noto 替代逻辑文字字体。旧运行组件缺少 distributionPolicy=1 会被 Gradle 拒绝。APK、源码 ZIP 和公开 Git 导出均须通过 `tools/verify-release-resources.py` 的递归字体白名单及私有文件检查。

## 验证入口

- `omr-engine/tools/run_mobile_alignment.py`：Android 子进程执行同像素参考谱并导出阶段记录。
- `compare_reading_output.py`：检查每阶段布局与最终阅读格式；`compare_stages.py` 单独检查符号关系，不能混用结论。
- `evaluate_android_pdf.py`：按既有矢量参考标注评价 Android PDF 真实导入链路。
- `AudiverisAnalysisDeviceTest`：真实 PDF、实际进程取消、空白封面页与临时文件清理；真实 PDF 夹具需由测试者自行提供到 `/data/local/tmp/folio-native-pdf.pdf`，不随源码分发。
- `Structure14DeviceTest`：小节编辑、持久化、播放与翻页显示回归。

本版测试数据与限制见 [1.4.1 更新记录](UPDATE-1.4.1.md)。

## 1.5 宿主更新

引擎组件沿用已修复 ARM64 堆标签兼容和日志初始化的 test4 组件。自动分析仍按原普通分辨率运行，无候选时进行一次高清重试；新增可选精细分析直接使用 2400 宽／1000 万像素上限。高清阶段允许小尺寸图片按比例放大，使其达到识谱所需的谱线尺度；普通阅读不放大，不改变源文件。未修改 Audiveris 模型、阈值或默认 PDF 渲染。见 [1.5 更新](UPDATE-1.5.md)。
