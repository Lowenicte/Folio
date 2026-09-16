# GitHub 开源准备检查 · 2026-09-16

> 本页记录整改前的检查结果。后续处理与当前状态见 [开源发行整改](OPEN-SOURCE-REMEDIATION.md)，不要把此页的历史待办当成新发行包现状。

检查对象：Folio 1.5 / code 19 工作树、完整源码 ZIP、APK 资源及主要上游许可。结论是可以整理为开源项目，但当前不能签署“许可证合规已全部确认”，不建议原样公开工作目录与 APK。这是工程与许可材料审阅，不是法律意见；未修改项目许可证、未上传 GitHub。

本轮已按下列 1–5 顺序复核，补充了许可范围、字体通知、SDK 指标说明和私有文件忽略规则。**变更仅在工作树，现有 `dist/folio-1.5.apk` 与源码 ZIP 未重新打包，不能认为旧包已包含这些补充。** 未移除字体、变更 OMR 算法或替换默认 OCR。

| 顺序 | 本轮结果 | 仍需解决 |
| --- | --- | --- |
| 1 · AGPL 边界 | 已核实文件 IPC 和 AGPL 适配层，补目录许可范围 | 组合发行是否继续 Apache 宿主，尚未形成充分结论 |
| 2 · 字体 | 15 个实际字体记录了哈希与元数据；补 OFL 通知 | 3 个旧音乐字体、8 个 Lucida 字体授权未明；Finale 两个版本仍需对应官方授权 |
| 3 · Google SDK | 验证无 OCR 依赖图；修正本地处理/联网说明 | MediaPipe 指标告知与必要同意流程未完整落地，未验证无 OCR 新 APK |
| 4 · 对应源码 | 117 个锁定输入、发布 ZIP 中 53 个源码文件全部通过哈希；JDK 提交匹配 | 实际 Android 补丁/配置及附加库的构建来源仍需补证 |
| 5 · 仓库与私有数据 | 私谱/诊断已忽略；候选文件模式扫描无密钥命中 | 尚需建立独立仓库，并在最终提交/历史与 Release 上重新验收 |

## 已具备的基础

- 自有代码 Apache-2.0；有 `THIRD_PARTY_NOTICES.md`、APK 离线许可入口、依赖固定版本和构建说明。
- Audiveris 原代码保留版权头和 AGPL；`AndroidJob` 等引擎适配代码标记 AGPL-3.0-or-later。宿主通过文件与子进程调用引擎，未在 Android 主进程直接链接 Audiveris Java 类。
- 最新完整源码 ZIP 含 51 份依赖 sources.jar、OpenJDK 源码包及 Android 构建补丁包；确认没有根目录 `res/` 私谱/诊断，也没有 `.jks` / `.keystore`。
- alphaTab 的 MPL-2.0、alphaSkia 的 BSD、Bravura 的 OFL、声音样本 CC0 已有材料。MPL 要求提供相关覆盖代码的源码获取方式，不自动要求所有独立文件采用 MPL。[Mozilla 官方 FAQ](https://www.mozilla.org/en-US/MPL/2.0/FAQ/)

这些证明已做源码与声明准备，不证明所有再分发权利及许可证组合已审核完毕。

## 发布前应解决的事项

### 1. 界定 AGPL 与宿主的组合边界

根 LICENSE 为 Apache-2.0，生产包却包含 Audiveris AGPL 引擎和 iText 等 AGPL 组件。独立宿主的 Apache 声明不当然错误；同样，使用子进程也不能自动证明它们仅为许可意义上的独立聚合。需结合通信语义、控制关系及专用适配代码评估，不能只看进程数。

GNU FAQ 对 exec、管道等和紧密数据通信作了区分；这不是本项目已获得的例外授权。[GNU FAQ](https://www.gnu.org/licenses/gpl-faq.en.html#MereAggregation)

Audiveris 修改和引擎适配层需要保留 AGPL，分发目标代码时需提供对应源码及必要构建脚本；若构成一个受约束的组合作品，还涉及整体许可要求。[Audiveris 5.11.0 许可证，第 5、6 节](https://github.com/Audiveris/audiveris/blob/5.11.0/LICENSE)

建议评估以 AGPL-3.0-or-later 作为自有应用整体发行许可的方案，保留第三方原许可；如果保留 Apache 宿主，则需补充组合边界依据。两者均不能取代字体与闭源 SDK 的独立审查。本次不擅自改许可证。

**复核证据：** `app/build.gradle` 只链接 `:omr-mobile`，Android 宿主未直接导入 Audiveris/iText 类。`MobileRuntime` 用 `ProcessBuilder` 启动嵌入 JDK；输入为 PNG 页面与 job JSON，进度、结果和错误通过文件交换。`AndroidJob`、`HeadlessEngine`、`FolioStructureWriter` 等专用适配保留 AGPL。文件协议虽支持进程隔离，仍与宿主生命周期、识别结果语义紧密配合，因此本次不把技术隔离直接认定为法律上的独立聚合。新增 `LICENSE-SCOPE.md` 明确生产与历史实验目录的许可范围；没有更改根 LICENSE。

### 2. 字体的授权链与声明不完整

实际在 `omr-engine/src/upstream/resources/res` 检出七个字体，不能仅以 Audiveris 的 AGPL 覆盖这些资产。

| 字体 | 本次取得的证据 | 待办 |
| --- | --- | --- |
| Bravura | 字体内部包含 OFL 及版权；应用另附 Bravura-OFL | 按各实际版本核对版权声明 |
| Leland | 字体内部 name 表包含 OFL、MuseScore 版权 | 在资产清单明确列出，便于查看 |
| FinaleJazz / FinaleJazzText | 本地字体 name 表带 EULA 文案；MakeMusic 官方说明 Finale Jazz / Jazz Text OpenType 为 OFL | 对应实际文件版本与官方授权，补齐 MakeMusic 版权和 OFL |
| JazzPerc | name 表仅发现 Sigler Music Fonts 1995 版权 | 未确认独立再分发许可，需补证或替换/移除 |
| Primus | name 表包含 Christof Schardt 2008 版权及保留权利 | 未确认独立再分发许可，需补证或替换/移除 |
| MusicalSymbols | name 表未提供有效许可说明 | 追溯来源和授权，不能把空声明当公有领域 |
| Lucida 系列 8 个 TTF | 本轮在实际 JRE 发现，版权为 Bigelow & Holmes 1999–2001；Android 补丁包 `jre_override/lib/fonts` 同样包含 | 未发现可适用的独立再分发许可；OpenJDK GPL 和补丁仓库公开可下载均不能代替字体授权 |

字体内嵌许可可能是有效保留方式，因此不能仅凭缺少单独文本文件就断言违规；但当前证据不足以批准所有字体的公开再分发。移除/替换字体前需要检查引擎模板依赖并做识别回归，避免影响现有效果。[MakeMusic 官方授权说明](https://makemusic.zendesk.com/hc/en-us/articles/1500013053461-MakeMusic-Fonts-and-Licensing-Information)、[OFL 原文](https://openfontlicense.org/open-font-license-official-text/)

**已补材料：** 从实际 Bravura 1.392 / Leland 0.77 的 name 表提取 OFL 全文，分别保存 `OMR-Bravura-OFL.txt` / `OMR-Leland-OFL.txt`；保留 alphaTab 原有 Bravura 通知，不混淆两个版本。从 MakeMusic 官方页面下载 OFL 附件，保存 `OMR-MakeMusic-OFL.txt`。本地 FinaleJazz 1.9（2022）与 FinaleJazzText 1.3（2021）仍带旧 EULA 元数据，因此附件的存在不能消除版本对应待办，也不覆盖 JazzPerc 1995。

15 个字体的 SHA-256、版权、版本及许可字段见 `open-source-inputs-20260916.json`；新增通知的来源和 SHA-256 见 `license-notice-provenance-20260916.json`。没有修改任何字体。Primus 的公开下载地址及其他字体的免费字体站页面不能作为再分发许可依据。

### 3. 默认 OCR 构建含 Google SDK

默认 APK 含 ML Kit OCR 及模型，适用 Google SDK 条款，不能笼统称为“所有组件均开源”或重新许可为 Apache/AGPL。单纯开源调用 SDK 的自有代码并不自动违规，但 SDK 分发、组合许可和用户告知需分别核查。

官方条款说明图像与结果在本地处理，同时 SDK 可能连接 Google 并发送性能/使用指标；原应用说明未完整覆盖指标告知。[ML Kit Terms & Privacy](https://developers.google.com/ml-kit/terms)

**依赖核验：** `:app:dependencies --configuration releaseRuntimeClasspath -PwithOcr=false --offline` 成功，解析图中没有 `com.google.mlkit` 或 Play Services，仍有 `com.google.mediapipe:tasks-vision:0.10.35` 及 Google DataTransport。MediaPipe 官方同样描述性能/使用指标，并要求依法取得知情同意。因此无 OCR 构建不能称为“无 Google SDK / 无遥测”。[MediaPipe Tasks 隐私说明](https://developers.google.com/edge/mediapipe/solutions/tasks#mediapipe_tasks_privacy_notice)

**本轮补充：** 新增离线 `SDK-PRIVACY.txt`，修正 `MEDIAPIPE-MODELS.txt` 的“INTERNET 仅用于找谱”表述，并在应用关于页告知两种 SDK 的指标行为。关于页的说明不等于已完成必要的事前知情同意流程，也不证明当前设备实际发送了哪些数据；本轮没有抓包。公开发行前应落实适用的告知/同意方案或核实并关闭相关指标实现。本轮仅核验无 OCR 依赖图，没有制作或认证新的无 OCR 安装包；默认 OCR 发行选择未更改。

### 4. OpenJDK 等二进制的对应源码还需逐件映射

已提供固定 OpenJDK 提交和 Android 补丁源码，不要求用“逐字节重建成功”作为唯一合规标准；但仍应核实实际 Android 二进制使用的补丁、配置、原生附加库与这些源码一致且材料足够。当前文档明确未从这些材料重建 OpenJDK，故不能仅凭放入源码 ZIP 就声称对应源码义务已无遗漏。

**本轮实际验证：**

- `RUNTIME-LOCK.json` 的 66 个输入加 51 个依赖源码，共 117 项，全部存在且 SHA-256 匹配。
- 已发布源码 ZIP 中的 51 个 sources.jar 与两个 JDK/补丁源码 ZIP，共 53 项，逐项哈希匹配。
- OpenJDK 源码 ZIP 的 Git 归档注释为 `060c4f7589e7f13febd402f4dac3320f4c032b08`；ARM64、x86_64 二进制 `release` 都记录 `SOURCE=".:git:060c4f7589e7+"`，基础提交吻合。`+` 表明含修改，不能据此确认全部修改就是随附补丁。
- 固定 Android 补丁 ZIP 含 NDK r21、bootstrap JDK 20、FreeType 默认 2.10.0、CUPS 2.2.4、termux-elf-cleaner v2.2.0 及构建参数/补丁脚本。但脚本从分支克隆 OpenJDK，尚无绑定当前二进制的完整 CI 构建记录；必要附加源码与版本仍应补索引和可验证来源。
- JRE 保留大量 `legal/` 通知，但另带 Lucida 字体；字体问题见第 2 项。FreeType 原生库存在，原应用许可目录未找到 FreeType 全文，本轮补官方 FTL 与致谢，保留“脚本默认版本、实际构建对应待核”边界。

可重复检查命令：`python tools/audit-open-source-inputs.py --output docs/open-source-inputs-20260916.json`。该工具只检查已有文件，不下载、不执行第三方二进制；哈希通过不代表许可授权通过。[FreeType 2.10.0 官方许可](https://raw.githubusercontent.com/freetype/freetype/VER-2-10-0/docs/FTL.TXT)

APK 与完整对应源码应在同一 Release 明确提供；GitHub 自动生成的 Source code ZIP 不包含被忽略的依赖源码与运行组件，不能把它误认为当前完整源码交付包。

### 5. Git 仓库边界和私有素材

`git rev-parse --show-toplevel` 返回当前工程的父工作目录，包含其他项目；本项目尚不是独立仓库。不要直接发布父仓库。

项目内 `res/` 有私人 PDF 和诊断 ZIP，原 `.gitignore` 未覆盖。**已补** `/res/`、诊断 ZIP、日志、Python 缓存及本地 `.env` 忽略规则，并验证私谱和诊断均由 `git check-ignore` 命中。完整源码打包脚本原本已排除根 `res/`；已有 1.5 源码 ZIP 未检出根 `res/`、`.jks`、`.keystore` 或 `.p12`。

基于 Git 忽略规则扫描当时 1,896 个候选文件：未发现超过 100 MiB 的候选，也未命中私钥头、常见 GitHub token、Google API key、AWS access key 模式及指定敏感文件名。文本模式扫描只处理小于 4 MiB 的文件，不是完整秘密检测或父仓库历史审计。46 张历史截图做了接触表预览，可见谱面为 Quiet Morning / String Sketch 等示例，与 `DemoFactory` 原创 CC0 内容一致，未见私人谱扫描或个人账户；未逐像素认证。最终独立仓库仍需按实际提交和历史重新检查。本轮没有初始化、提交或推送仓库。

APK 约 179 MB、完整源码 ZIP 约 438 MB，应放 GitHub Release 附件，不直接提交普通 Git 文件历史；GitHub 普通 Git 会阻止超过 100 MiB 的文件。[GitHub 大文件说明](https://docs.github.com/en/repositories/working-with-files/managing-large-files/about-large-files-on-github)

## 建议顺序

先确认字体授权及 AGPL/宿主发行方案，再决定保留默认 Google OCR 版还是提供无 Google OCR 版；补齐通知和对应源码索引，建立干净的独立仓库与 Release。当前不认定存在已证实的侵权，但也不能承诺现有 APK 和目录原样公开就一定符合全部条款。签名、哈希、测试通过不等同于许可审核通过。

## 本轮变更与验证

已补许可范围文件、字体/FreeType 通知及来源哈希，更新根和 APK 内第三方清单、SDK 隐私说明、README、关于页及忽略规则。默认 OCR 构建 `:app:compileReleaseJavaWithJavac --offline` 通过；未改识别行为，不重复运行完整功能测试。未更新版本、安装包、签名、Release 源码 ZIP 或它们的哈希。

下一步首先解决 11 个授权未明字体文件及 Finale 版本对应，再决定 AGPL/宿主与 SDK 发行方案。整体改成 AGPL 本身不会解决字体授权和 Google SDK 兼容问题；没有必要在这些问题未清楚前先改根许可证。
