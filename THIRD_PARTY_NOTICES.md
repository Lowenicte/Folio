# 第三方组件与许可

Folio 自有应用整体发行采用 AGPL-3.0-or-later，原 Apache 文件保留原许可与版权，具体范围见 LICENSE-SCOPE.md。第三方组件保持各自许可。未修改 alphaTab、alphaSkia、Bravura 或 Leland；Audiveris 的适配与资源排除记录随源码提供。

| 组件 | 固定版本 / 来源 | 许可与源码 |
| --- | --- | --- |
| alphaTab | `net.alphatab:alphaTab:1.6.1` | MPL-2.0；Copyright Daniel Kuschny and Contributors。[对应源码](https://github.com/CoderLine/alphaTab/tree/v1.6.1)，[Maven 源码包](https://repo.maven.apache.org/maven2/net/alphatab/alphaTab/1.6.1/alphaTab-1.6.1-sources.jar) |
| alphaSkia / Android binding | 3.5.147（显式固定，支持 16 KiB 内存页） | BSD-3-Clause；Copyright Daniel Kuschny。包含 Skia、FreeType 等上游许可。[源码与许可](https://github.com/CoderLine/alphaSkia) |
| Bravura / BravuraText | alphaTab 随附字体；保留实际文件中的 Steinberg 2016 声明 | SIL Open Font License，Copyright Steinberg Media Technologies GmbH。[字体源码](https://github.com/steinbergmedia/bravura) |
| Audiveris Bravura / Leland | Bravura 1.392 / Leland 0.77 | OFL-1.1；分别保留字体内的 Steinberg 2021 / MuseScore BVBA 2021 版权与全文，见 `OMR-Bravura-OFL.txt`、`OMR-Leland-OFL.txt`；与 alphaTab 字体版本分开记录 |
| Noto Sans / Serif / Sans Mono | 固定文件 SHA-256 见 `omr-mobile/vendor/fonts/PROVENANCE.json` | OFL-1.1；The Noto Project Authors；完整 OFL 随 APK 提供 |
| Liberation Sans | PDFBox 3.0.6 随附 2.1.5 字体 | OFL-1.1；Google 2010 / Red Hat 2012；原 PDFBox LICENSE 包含授权全文 |
| AndroidX Core / ExifInterface / RecyclerView / AppCompat 及传递组件 | Gradle 固定依赖图 | Apache-2.0，Android Open Source Project。[源码](https://android.googlesource.com/platform/frameworks/support/) |
| Kotlin stdlib / kotlinx-coroutines | alphaTab 与构建依赖图 | Apache-2.0，JetBrains。[Kotlin](https://github.com/JetBrains/kotlin)，[协程](https://github.com/Kotlin/kotlinx.coroutines) |
| desugar_jdk_libs | 2.1.5 | 上游 OpenJDK / Android 许可；GPLv2 with Classpath Exception 等保留在发行包。[源码与许可](https://github.com/google/desugar_jdk_libs) |
| JUnit / AndroidX Test | 仅测试 | EPL-1.0 / Apache-2.0，不打入应用运行时 |
| 节拍声音 | Ludwig Peter Müller，Metronomes.zip（2020-12） | CC0-1.0；包内 Credits.txt 明确授权。[源文件](https://stash.reaper.fm/40824/Metronomes.zip)、[上游署名](https://github.com/helio-fm/helio-sequencer#license-and-credits)。仅取 6 个音频样本，未使用 Helio 应用代码。转换及哈希记录在 assets/metronome/provenance.json |
| CameraX | 1.4.2 | Apache-2.0，Android Open Source Project。[源码](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/camera/) |
| MediaPipe Tasks Vision | 0.10.35 | Apache-2.0，The MediaPipe Authors。[源码与许可](https://github.com/google-ai-edge/mediapipe)。模型资产的固定来源、模型卡与校验值单列于 `assets/models/provenance.json`、`assets/licenses/MEDIAPIPE-MODELS.txt` |
| Gradle Wrapper | Gradle 9.4.1 | Apache-2.0，仅构建工具 |
| Audiveris | 5.11.0，随 APK 打包，在 Android 子进程执行 | AGPL-3.0-or-later；[官方源码与许可](https://github.com/Audiveris/audiveris/tree/5.11.0)。原始源码、分类器及字体位于 `omr-engine/src/upstream`；序列化修正与引擎适配层同样保留 AGPL。源码交付与 APK 同版提供 |
| Android OpenJDK | 21.0.1 / OpenJDK `060c4f7589e7f13febd402f4dac3320f4c032b08` | GPL-2.0 with Classpath Exception，附加组件保留自身条款。运行时来自 [FCL 固定提交](https://github.com/FCL-Team/FoldCraftLauncher/tree/72739538b8b682ff678c2f436de88c207c5f4f04)，运行时核心源码及 Android 构建补丁随源码交付，剔除不参与运行时构建的演示/测试素材，详见 `docs/CORRESPONDING-SOURCE.md`；未使用 FCL 启动器应用代码 |
| OpenJDK 所带 FreeType | Android 上游构建脚本默认 2.10.0；二进制构建对应关系仍需补证 | This software is based in part on the work of the FreeType Team；保留 `OpenJDK-FreeType-FTL.txt` 与通知，[对应版本源码](https://github.com/freetype/freetype/tree/VER-2-10-0)，不与 alphaSkia 的 FreeType 版本混同 |
| JavaCPP / Tesseract / Leptonica | 1.5.13 / 5.5.2 / 1.87.0，Android ARM64 与 x86_64 | Apache-2.0 / Apache-2.0 / BSD-2-Clause 等原上游条款；[JavaCPP](https://github.com/bytedeco/javacpp/tree/1.5.13)、[Presets](https://github.com/bytedeco/javacpp-presets/tree/1.5.13)、[Tesseract](https://github.com/tesseract-ocr/tesseract/tree/5.5.2)、[Leptonica](https://github.com/DanBloomberg/leptonica/tree/1.87.0)。二进制 URL 与 SHA-256 在 `omr-mobile/RUNTIME-LOCK.json` |
| Audiveris Java 依赖 | 原固定版本，含 iText、PDFBox、ImageJ、JAXB、JGraphT、JFreeChart、ProxyMusic 等 | 保留各自 AGPL、LGPL、EPL、Apache、BSD、CDDL/GPL 例外等条款，不能视为统一 Apache。APK 内 `OMR-*` 许可文件与依赖 JAR 自带声明保留；源码交付附 51 份对应依赖源码及 `SOURCE-LOCK.json`。已排除无引用的旧非自由 JAI |
| Tesseract 英文数据 | 固定 `eng.traineddata` 哈希 | Apache-2.0，来自 [官方 tessdata](https://github.com/tesseract-ocr/tessdata)，随 APK 离线提供；不在识谱时下载 |
| 自有 Android Java 启动器 | `omr-mobile/src/main/cpp/launcher.c` | Apache-2.0，由 NDK 27.2.12479018 构建；所附 libc++ 保留 LLVM Apache-2.0 WITH LLVM-exception 等原条款 |

许可全文位于 `app/src/main/assets/licenses/`，随 APK 分发并可离线查看。依赖包中自带的版权和许可文件保留。完整源码交付包含获取依赖源码所需的版本和链接；发布修改过的 MPL 文件时应同步公开对应修改源码。

默认 OCR 已使用 Tesseract，不再链接 ML Kit。MediaPipe Tasks 的输入在本地处理，但官方隐私说明另列向 Google 发送性能和使用指标；首次启动模型前需单独同意，可在翻页配置中撤回，详见 SDK-PRIVACY.txt。关闭 OCR 不会移除 MediaPipe 或 DataTransport。

不再分发的可选资源：Audiveris 的 Primus、JazzPerc、MusicalSymbols、FinaleJazz、FinaleJazzText，以及原 JRE 的 8 个 Lucida 字体。实际字体白名单及哈希见 docs/APPROVED-FONTS.json。原始未清理输入只用于本地构建准备，不进入 APK、公开仓库导出或完整源码交付。

体验谱与设备测试中的旋律 / MusicXML 由本项目原创，采用 CC0-1.0。应用不内置 IMSLP、piaScore、Newzik、Guitar Pro 商业曲库的谱面或图标。相关产品名称仅用于描述兼容场景，不代表关联或背书。
