# Audiveris 安卓端移植可行性 · 2026-09-15

> 本页保留第一轮实验记录。后续已开始原算法对齐，新增完整桌面核心、阶段对照及原版 Java2D / NaturalSpline 安卓移植，见 [原算法对齐实现](AUDIVERIS-ALIGNMENT.md)。

结论：已完成第一轮**数值核心与依赖替代原型**，并在 Android 模拟器运行真实谱子。图形输入、部分双精度几何、峰值检测、二值化和图算法有可行路径；**完整 GRID / 符号关系 / 小节构建尚未迁移，不能称为完整 Audiveris 安卓版**。简化布局连接层的精度明显不足，因此当前 Folio 1.4 仍采用电脑 Audiveris 分析与 JSON 导入。

## 已实现的实验代码

- `:omr-core`：5 个 Audiveris 原始数值类的移植，以及自适应二值化、主谱线尺度、竖向像素带的适配实现。
- `:omr-lab`：独立包名 `org.folio.omrlab`，可以离线选择 PDF / PNG / JPEG，后台逐页识别、查看候选框、取消和导出调试 JSON。不是 Folio 的正式结构导入格式。
- Folio 自己编写的 `LayoutProbe` 仅用于连接实验阶段；谱表条带追踪、钢琴配对和简化小节线判定**不是**原版 LinesRetriever / BarsRetriever / MeasuresBuilder。
- 来源哈希、修改后哈希和许可证记录在 [UPSTREAM.json](../omr-core/UPSTREAM.json)，构建及测试说明在 [实验模块 README](../omr-core/README.md)。

| 原有依赖 / 功能 | 本轮方案 | 已验证的边界 |
| --- | --- | --- |
| PDFBox / ImageIO 输入 | Android PdfRenderer / Bitmap | 两份原始 PDF 首页可直接渲染并分析；24 张同输入图片可处理 |
| ImageJ 像素访问与自适应二值化 | byte 栅格与滑动窗口累加 | 24 页约 8631 万像素，与原版 VerticalFilter 输出零差异 |
| AWT Point2D / Line2D / AffineTransform | 21 个 Harmony 来源的几何类 | 线段距离、仿射变换与 Java2D 对照；不是完整 AWT 兼容层 |
| AWT Area | JTS 1.20.0 显式多边形操作 | Android 交集运算、JVM 交并差与孔洞基础测试；未替换任意曲线、绕向语义 |
| Path2D.Double / NaturalSpline | 尚未替代 | 不能拿 float GeneralPath 默默代替双精度曲线 |
| JGraphT | 复用原版 1.5.2 | Android 连通分组运行成功，无须换图算法库 |
| Jama | 优先保留纯 Java 实现 | 本轮核心未用到，尚未做端上验证 |
| Swing / Graphics2D 调试视图 | Android Canvas / View | 候选区域、谱表边缘绘制与 Activity 重建通过 |
| 音乐符号字体显示 | 可用 Android Typeface / Canvas | 本轮没有迁移字体；模板生成中的字形尺寸需独立对照，不能只验证看起来相似 |
| SIGraph / BarlineInter / HeadInter 等符号语义 | 仍需迁移原规则与所需对象 | 不是字体库或通用图算法能替代的功能，是下一阶段主体 |
| JAXB / MusicXML / OCR | 不纳入本轮原型 | 使用调试 JSON；没有宣称完成拍号、音符、小节号 OCR 或转写 |

JTS 支持多边形几何操作，采用其 EDL 许可选项；JGraphT 继续复用现有版本。[JTS 官方仓库](https://github.com/locationtech/jts)、[JGraphT 官方仓库](https://github.com/jgrapht/jgrapht)。本轮未采用整个 android-awt 兼容包，避免把未实现或精度不同的桌面 API 隐藏在兼容外观之下。

## 本轮实测结论

- 原版未修改 Audiveris JAR 差分：1000 组 BasicLine 拟合、100 组 HiLoPeakFinder 直方图一致；24 页共 86,305,536 像素二值化差异为 0。
- Android API 35 x86_64 模拟器：24 页输入的候选坐标与 JVM 原型完全一致；另测两份原始 PDF 首页、JTS 几何、PDF 界面和 Activity 重建。3 个设备测试通过，6 个 JVM 测试通过，lint 无错误。
- 模拟器单页核心分析为数百毫秒；不含 PDF 渲染，也不是实体平板性能承诺。测量明细在原始 JSON。
- Railgun 的独立 150 个小节参考：原型 TP 106、FP 133、FN 44，即 precision **44.35%**、recall **70.67%**。此前完整桌面 Audiveris 在同参考下 TP 150、FP 1、FN 0。
- 贝多芬扫描谱目前缺少完整独立逐框标注，不报告全谱“准确率”。简化配对在第 7 页仅识别 11 个谱表，足以造成后续上下谱表错配；也是必须迁移原版检索流程的证据。

这里证明的是底层替代路径可行，**没有证明轻量重写能替代原版识别精度**。下一阶段应保留本轮底座，迁移 Run / Section / Filament / LinesRetriever，然后迁移 BarsRetriever 所依赖的符号关系和小节组装，逐阶段与桌面中间结果比较；不要继续靠放宽阈值掩盖漏掉的判别规则。

## 本次核对的证据

以已部署的 5.11.0 为准，核对官方源码和本机实际依赖：

- [GridBuilder](https://github.com/Audiveris/audiveris/blob/5.11.0/app/src/main/java/org/audiveris/omr/sheet/grid/GridBuilder.java) 调用 LinesRetriever、BarsRetriever，构建五线谱行、小节线与谱表组；它也引用桌面编辑视图类，部分显示调用由 OMR.gui 判空控制。
- [BarsRetriever](https://github.com/Audiveris/audiveris/blob/5.11.0/app/src/main/java/org/audiveris/omr/sheet/grid/BarsRetriever.java) 依赖图结构、像素线段、谱表与符号对象，并引用 java.awt / java.awt.geom，包括 Graphics2D、Area、Path2D。移植需要区分计算几何和调试显示，不能把所有 AWT 调用直接删除。
- [MeasuresBuilder](https://github.com/Audiveris/audiveris/blob/5.11.0/app/src/main/java/org/audiveris/omr/sheet/rhythm/MeasuresBuilder.java) 基于谱表小节线组装小节，也使用 AWT 几何类型与符号图，非独立的几百行检测函数。
- [构建文件](https://github.com/Audiveris/audiveris/blob/5.11.0/app/build.gradle) 与本机 JAR 清单包含 ImageJ、PDFBox、ImageIO、Tesseract / Leptonica / JavaCPP 和桌面界面组件。本机 native 包是 Windows x86_64，不能打入 Android ARM64 后直接运行。
- [处理阶段](https://github.com/Audiveris/audiveris/blob/5.11.0/app/src/main/java/org/audiveris/omr/step/OmrStep.java) 包含 GRID、MEASURES、PAGE 等步骤。此前精度比较使用完整 transcribe；裁剪到较早阶段后，需重新检验误框、谱行分组和预告符号处理。

## 建议实现边界

保留目标：二值化、尺度估计、五线谱追踪、钢琴上下谱表组合、小节线一致性与小节区域输出。首先验证哪些前后处理对精度不可缺少，再决定能删掉哪些步骤。

Folio 的 PdfRenderer / Bitmap 继续负责 PDF 与图片输入；Android 图像和计算几何适配层替换所需桌面 API；桌面编辑器、MusicXML 导出与非必要音符转写不迁移。文字识别按需复用现有 OCR 接口，小节数字先作校验提示，替换 OCR 的效果也要验证。

输出沿用 ScoreStructure schema 2，因此跨页编辑、纸色提示、逐小节 BPM、PulseClock、提前翻页均可复用。识别按页后台执行并缓存，支持取消；不在翻页或光标绘制线程运行。

## 验证顺序

1. 电脑端抽取布局子集，对现有 24 页材料逐框比较完整 Audiveris 输出和独立参考；记录误检、漏检与边界偏差，不能只对候选数量。
2. 以最小依赖集合完成 Android 单页离线原型，验证桌面几何适配是否改变结果。
3. 在实体平板测首次 / 缓存耗时、峰值内存、连续处理发热、取消和阅读流畅度；模拟器只能作为功能检查。
4. 确认质量后接入 App 的“本机分析”入口，保留电脑分析作为可选后备。

目前无法负责任地给出秒数、包体增量或开发工期；这些需以裁剪原型和依赖审计为依据。

## 开源许可

Audiveris 源码为 [AGPL-3.0-or-later](https://github.com/Audiveris/audiveris/blob/5.11.0/LICENSE)，当前 Folio 自有代码采用 Apache-2.0。直接复制、修改和集成源码需要按 AGPL 规划组合发行与对应源码提供，不能把第三方代码重新标成 Apache-2.0；放在单独 Gradle 模块也不自动排除许可义务。具体合并范围和现有第三方组件兼容性需在正式集成前核对。

本轮将 Audiveris 源码引入独立实验模块，已提供 AGPL 对应源码和许可说明；没有将其链接到 Folio 生产 `:app`，也没有替换 1.4 APK。未来正式集成时仍须按组合发行重新核对许可范围。
