# PDF 音乐结构与播放光标调研

2026-09-14 · 针对 0.2.2 的决策：**暂不实现 PDF 自动小节 / 音符光标**。本次没有加入 OMR 模型、识别服务或新的第三方依赖。

## 当前能识别什么

目前 PDF / 图片走 `PdfRenderer` / 位图渲染，文字层与离线 OCR 只用于给出谱头速度建议。它们不提供音符、时值、小节、反复顺序或这些元素在页面上的位置。因此目前不能根据 PDF 自动画出准确的播放竖条；已有的是按用户录制时间点自动翻页。

有 BPM 也不能直接得出光标位置。同一拍在印刷谱上不一定占相同宽度，多声部、弱起、休止、换行、反复和速度变化都会影响映射。按固定速度让一条线匀速扫过页面，看起来像跟随，但不能可靠指示实际演奏位置。

## 可行路线与工作量

| 路线 | 可复用能力 | 仍需建设 | 判断 |
| --- | --- | --- | --- |
| Guitar Pro / MusicXML | 项目已有 alphaTab 解析与排谱 | 保存拍点、播放顺序、小节边界、页面坐标；光标换行 / 翻页；外部伴奏对齐 | 优先于 PDF，工作量中等 |
| PDF 手动标小节 / 时间锚点 | 原有页面坐标、半页显示、音频时间轴 | 标注交互、数据模型、反复段映射、修改与撤销 | 可控，但用户需做准备 |
| 印刷 PDF / 图片 OMR | 可评估现有识别引擎 | 识别、纠错界面、原页坐标保留、音乐语义解析、设备性能与许可方案 | 工作量高，独立实验 |
| 自动跟随有自由速度的录音 | 音频和结构化谱可作输入 | 分段锚点或音频跟谱算法、重复段消歧、误差恢复 | 单独能力，OMR 完成后仍不会自动获得 |

### 结构化谱：先复用 alphaTab

核查了项目固定依赖 **alphaTab 1.6.1** 的源码：`ScoreRenderer.boundsLookup`、`BoundsLookup.findMasterBarByIndex / findBeats` 和 `MidiTickLookup.findBeat / getBeatStart` 已提供版面边界与 MIDI 拍点能力。官方文档也把播放 tick 缓存、边界查询和外部音频同步点作为已有接口。可在现有依赖上继续设计，无需自行解析 Guitar Pro 格式。[alphaTab API](https://docs.alphatab.net/docs/reference/types/alphatabapi/)、[外部伴奏同步点](https://docs.alphatab.net/docs/reference/types/synth/backingtracksyncpoint/)

但当前 `GpConverter` 在排谱后仅保存页面图片、标题和速度，随即销毁渲染器。后续需要在转换时记录小节 / 拍点到导出页面的偏移和缩放，保存反复后的播放顺序，并让光标与半页混合显示、缩放和批注坐标共同工作。MusicXML 可表达印刷布局与元素位置，但不能假设导入文件的布局坐标就等于原始 PDF 的页面坐标。[MusicXML 4.0 布局定义](https://www.w3.org/2021/06/musicxml40/musicxml-reference/elements/print/)

### PDF：识别引擎解决的只是其中一段

Audiveris 是可调研的开源 OMR：面向印刷通用西方记谱，可导出 MusicXML，同时提供人工修正流程。它不是任意扫描谱、手写谱或吉他六线谱的通用无误识别器，官方列有记谱支持限制。官方安装路线为 Windows、macOS、Linux 桌面环境，并非可直接放进 Android 的现成组件。[Audiveris 手册](https://audiveris.github.io/audiveris/_pages/handbook/)、[限制](https://audiveris.github.io/audiveris/_pages/reference/limitations/)、[安装](https://audiveris.github.io/audiveris/_pages/tutorials/install/README/)

Audiveris 使用 AGPLv3；Folio 自有代码目前为 Apache-2.0。若未来选择集成或分发，应先确定架构及许可履行方式。本次仅调研，不复制其代码，也不改变当前发行依赖。[Audiveris 项目与许可](https://github.com/audiveris/audiveris)

## 为什么修好节拍同步还不等于实现跟谱

0.2.2 已把伴奏和节拍按同一采样帧混合输出。它解决输出时钟与缓冲的相对偏差，但不分析录音里弹了哪个小节。固定 BPM 加首拍位置只适合近似恒速演奏；渐快、渐慢、自由速度和不同反复版本，需要多个录音时间锚点或专门的音频跟谱。

建议下次先选一组实际 GP / MusicXML 乐谱，验证结构化拍点与页面坐标导出，再评估外部伴奏的手动分段对齐。PDF OMR 独立验证准确率、校正时间、内存与耗时，达标后再考虑接入阅读器。本次维持已有的手动翻页时间点功能。
