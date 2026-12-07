# 谱面分析方案复核 · 2026-11-03

## 结论

当前最值得做的是完善原页校对和保留已有识别信息，其次是独立验证 homr / Andromr 的谱行、小节检测。没有证据支持把当前 Android Audiveris 整体替换后就能降低所有谱面的错误率。本次没有下载或替换模型，也没有更改 Audiveris 的识别阈值。

本轮实现两项用户可直接使用的改进：框外补齐首尾或行内空缺；将多小节休止表示为一个几何框与独立的数量。无需重新训练，旧分析数据也能继续编辑。这里改进的是校对能力与时间表达，不冒称自动识别率提高。

## 现有实现的具体缺口

- `ScoreCanvas` 原来仅对已有小节框响应校对点击；`StructureControls` 均分谱行时又只取已有框的左右边界。首尾漏框因此形成无法扩展的编辑范围。本轮允许点击同一谱行范围内的未覆盖位置，以点击位置定义外边界，补入或扩展，保留原有分界、拍长与速度。
- `ScoreStructure` 原来每个框只有一个小节拍长，无法表达“这一个印刷框代表 64 小节”。现在独立保存 `restMeasures`，每小节拍长与数量相乘作为总时长，仍沿用同一播放时钟、局部变速与提前翻页逻辑。
- `FolioStructureWriter` 目前只导出谱行纵向范围、stack 横向边界和 expected 拍长。Audiveris 原对象的 `MeasureStack.getMultipleMeasureCount()` 还能读取多小节休止数量，返回 0 表示有休止符但缺少可靠数量。本轮没有修改该导出器，因此新增数量功能为手动校对，不应宣传自动读取印刷数字。

## 最新上游核查

| 方案 | 核查到的变化 / 能力 | 对 Folio 的判断 |
| --- | --- | --- |
| Audiveris | Releases 页面仍把 5.11.0 列为 Latest；与当前固定版本相同。其 #1007 报告存在识别出休止数字后又因置信不足丢弃、最终按 1 小节导出的情况，页面仍标记 Open。 | 没有新的正式版本可以直接升级解决本次问题。应分别处理“识别没读对”和“导出没保留”，避免用统一降低阈值修复所有错误。 |
| homr | 当前变更记录列出 0.7.0，包含钢琴大谱表检测改进；已取消推理时的 PyTorch / TensorFlow 依赖。流程保留分割、谱表组重建、符号识别等阶段。 | 值得以相同输入重新做几何检测对比，尤其评估扫描谱和漏小节线。不能把 MusicXML 转写指标直接当作原谱坐标准确率。 |
| Andromr | 已有基于 homr 的 Android 应用；分割和编码器用 LiteRT，解码器用 ONNX Runtime，推理代码为 Java，应用与部分处理依赖 Kivy / Python。 | 证明移动端路线有实际工程实现；仍需适配原页坐标、谱表组、内存、取消机制及 Folio 的输入输出接口，不能直接当作可替换的 Java 库。 |
| homr 的长休止 | 当前符号支持表写明多小节休止最多 10 小节。 | 无法直接覆盖用户遇到的几十小节休止，手动数量功能仍不可少；不要仅为这项需求迁移引擎。 |
| LEGATO | ICLR 2026 模型有预训练权重，主要输出 ABC，再转换 MusicXML；官方运行环境基于 Python / PyTorch，测试使用 CUDA。 | 更适合桌面转写对照实验。其现成输出不等于原页上的小节框，不能直接替代 Folio 的阅读坐标接口。 |

证据：[Audiveris Releases](https://github.com/Audiveris/audiveris/releases)、[多小节休止问题 #1007](https://github.com/Audiveris/audiveris/issues/1007)、[homr 变更记录](https://github.com/liebharc/homr/blob/main/Changelog.md)、[homr 流程](https://github.com/liebharc/homr)、[符号支持表](https://github.com/liebharc/homr/blob/main/IDEAS_FOR_CONTRIBUTORS.md#support-more-symbols)、[Andromr 技术说明](https://github.com/aicelen/Andromr)、[LEGATO 官方代码](https://github.com/guang-yng/legato)。这是 2026-11-03 的资料核查，不是对新模型实测后的准确率排名。

## 后续优化顺序

1. **补齐当前引擎的导出信息。** 独立保留真实谱行范围、与休止符明确关联的数量以及缺失数量的警告。只使用明确的 `MultipleRestCountRelation`，不要把附近任意数字或小节序号当作休止数量。自动值仍需用户确认。
2. **建立定向回归集。** 除 Railgun、贝多芬外，加入经许可的乐队分谱、多小节休止（3 / 16 / 64）、行首缩进、行尾双线、扫描阴影、细线和跨页小节；标注同一原图上的谱行组与小节边界。
3. **把 homr 分割阶段作为独立候选后端评估。** 先看漏框、误分、坐标偏差和每页校对次数，再看整页耗时、峰值内存、包体、4 KiB / 16 KiB 支持。保留 Audiveris 基线，不直接覆盖现有用户分析。
4. **只引入有验证收益的部分。** 若仅分割阶段能改善原页几何，可先接辅助边界建议；若完整转写没有足够收益，不承担解码器和音符语义迁移成本。模型与推理依赖的许可、来源和校验需重新审查。

以上第一、三项为后续建议，本轮交付不包含自动休止数字提取或新的识谱后端。
