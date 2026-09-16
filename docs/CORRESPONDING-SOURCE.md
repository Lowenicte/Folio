# 1.5 / build 20 对应源码与构建输入

与 APK 一起提供 `folio-1.5-open-source-source.zip`。它包含自有代码、Audiveris 原代码及适配、51 份固定依赖源码、JDK 运行时源码、Android 补丁/构建说明，以及已经清理和校验的离线运行组件。GitHub 自动生成的 Source code ZIP 不含所有这些附件。

| 二进制/资源 | 对应材料 | 校验与修改 |
| --- | --- | --- |
| Android 宿主/启动器 | `app`、`omr-mobile/src` | Gradle 9.4.1 / JDK 17；自有启动器 NDK 27.2.12479018 |
| Audiveris 5.11.0 | `omr-engine/src/upstream`、`src/main`、`src/compat` | `UPSTREAM.json` / `BACKEND-LOCK.json`；序列化修正、适配和资源排除显式记录 |
| Audiveris Java 依赖 | `omr-engine/vendor/sources/*.jar` | `SOURCE-LOCK.json` 的 51 项 URL / SHA-256；原许可随 JAR 保留 |
| Android OpenJDK 21.0.1 | `omr-mobile/vendor/public-sources/openjdk21-source.zip` | 基础提交 `060c4f7589e7f13febd402f4dac3320f4c032b08` 与两 ABI 的 release 文件吻合 |
| Android JDK 构建补丁 | `omr-mobile/vendor/public-sources/android-openjdk-build-source.zip` | 上游提交 `484926dc8e6e8785dbd4928554ca12c328e16a3f`；含构建配置和 Android patch |
| JDK 分发层字体替换 | `omr-mobile/tools/prepare_runtime.py`、`src/main/resources/fontconfig.properties`、`MobileRuntime` | 不修改 JVM 共享库；移除 Lucida，加入 Noto，安装时写入实际字体路径 |
| JavaCPP / Tesseract / Leptonica | Maven wrapper 源码 + 下方原生库源码链接 | 1.5.13 / 5.5.2 / 1.87.0；Android 二进制 URL / SHA 在 RUNTIME-LOCK |
| Noto 字体 | `omr-mobile/vendor/fonts` | 原文件未改；PROVENANCE.json 校验每个文件，OFL 全文附带 |
| APK 其余字体 | `docs/APPROVED-FONTS.json` | alphaTab Bravura/BravuraText、Audiveris Bravura/Leland、PDFBox Liberation Sans；均保留 OFL |
| MediaPipe 与模型 | 固定 Maven 0.10.35、assets/models/provenance.json | 原开源运行库/模型；SDK 指标使用独立同意控制，不改模型 |

原生代码与构建材料：

- [JavaCPP Presets 1.5.13](https://github.com/bytedeco/javacpp-presets/tree/1.5.13)，[JavaCPP](https://github.com/bytedeco/javacpp/tree/1.5.13)。
- [Tesseract 5.5.2](https://github.com/tesseract-ocr/tesseract/tree/5.5.2)，[Leptonica 1.87.0](https://github.com/DanBloomberg/leptonica/tree/1.87.0)。
- [FreeType 2.10.0](https://github.com/freetype/freetype/tree/VER-2-10-0)，[CUPS 2.2.4](https://github.com/apple/cups/tree/v2.2.4)，[termux-elf-cleaner v2.2.0](https://github.com/termux/termux-elf-cleaner/tree/v2.2.0)。这三项由原 Android JDK 构建脚本引用，不能把 JavaCPP wrapper 源码当作它们的 C/C++ 源码。
- [alphaTab 1.6.1 源码](https://repo.maven.apache.org/maven2/net/alphatab/alphaTab/1.6.1/alphaTab-1.6.1-sources.jar)，其余 Android 依赖由 Gradle 的固定版本坐标解析；对应项目和许可见 THIRD_PARTY_NOTICES.md。

## 公开包与私有构建输入的区别

`vendor/inputs` 原下载包不再进入 Release：其中 JRE universal 包和 Android 构建包带有 Lucida。普通 Git 检出可运行 `fetch_inputs.py` 获取上游输入；`prepare_runtime.py` 在打包前剔除旧字体并加入 Noto，公开分发只使用此清理后的组件。

`prepare-public-sources.py` 生成可分发的 JDK 源码附件：核心 `src`/`make` 与 Android 代码补丁保持不变，排除 `test/`、`src/demo/` 以及可选字体资产。原因是其中存在未明或非商业字体元数据，而它们不参与运行时识谱。派生包的输入/输出哈希及全部移除项在 `vendor/public-sources/SOURCE-MANIFEST.json`；这是明确标记的运行时源码分发，不冒称完整未修改的上游仓库。

源码 ZIP 内预生成的 `vendor/runtime` 直接供 Android Gradle 构建；修改引擎后应重新获取构建输入并生成组件，不要沿用旧 payload。执行步骤见 AUDIVERIS-MOBILE.md。Windows 普通 APK 构建不需要重编译 OpenJDK。

## JDK 重建验证边界

基础提交、补丁版本、编译参数和依赖来源已对应列出；提供的是上游二进制的源码材料和原构建流程，**本轮没有从零重编译 Android OpenJDK，也未声称逐字节可复现**。当前主机未配置可用 WSL Linux 发行版，重新编译需 Linux x86_64、NDK r21、bootstrap JDK 20、FreeType/CUPS 及上游脚本所列系统头文件。采用此流程时须固定源码提交、严格检查 patch 应用结果，并由 Folio 的 prepare_runtime.py 完成最终字体清理。

本轮已实测的是：从源码编译 Audiveris/启动器、Android APK 构建、24 页识谱回归和 OCR/隐私控制。不要把这些结果说成整个 JVM 已重编译，或把附件存在等同于无条件的法律保证。
