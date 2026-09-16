# 架构记录 · 2026-09-14

## 选择

现有工作区只有独立的 LifeHub Android 工程，没有读谱领域的历史实现或设计文档。本项目复用其可用的 JDK / SDK / Gradle 缓存，业务代码独立放置。采用 Java 17 + 少量 Kotlin、原生 Android Views / Canvas；不引入 WebView 或云服务。

原生 `PdfRenderer` 提供 PDF 光栅化，`BitmapFactory` + AndroidX ExifInterface 处理图片，alphaTab 提供 Guitar Pro / MusicXML 解析和排谱。避免自行编写专有谱式解析器。SQLite 存储元数据，媒体保存在应用私有目录。

## 组件

```mermaid
flowchart TD
  Library[LibraryActivity / 可回收列表与网格] --> Import[ScoreImporter]
  Import --> GP[GpConverter / alphaTab]
  Import --> OCR[可选 TempoDetector]
  Import --> Store[LibraryStore / SQLite]
  Library --> Reader[ReaderActivity]
  Reader --> Turn[PageTurnController]
  Reader --> Canvas[ScoreCanvas / 原生画布]
  Canvas --> Window[PageWindow / 最多5页异步窗口]
  Window --> Source[PageSource / PDF与图片]
  Canvas --> Ink[Ink / 归一化矢量笔迹]
  Ink --> Store
  Reader --> Audio[PracticeTransport]
  Audio --> Decode[PcmAudio / MediaExtractor与MediaCodec]
  Decode --> Cache[磁盘PCM缓存]
  Audio --> Engine[PcmEngine / 单个AudioTrack]
  Cache --> Engine
  Metro[Metronome设置 / BeatGrid与PcmMixer] --> Engine
  Store --> Archive[LibraryArchive / 备份和PDF导出]
```

| 包 | 职责 |
| --- | --- |
| `data` | 乐谱模型、SQLite、备份恢复、批注 PDF 导出、原创体验谱 |
| `importer` | 文件类型路由、限额、安全解包、自然排序、alphaTab 适配、速度建议 |
| `reader` | 页面渲染、视口变换、输入命令、矢量笔迹 |
| `audio` | 练习传输状态、音频焦点、解码播放器、节拍 PCM 生成 |
| `ui` | 谱库、阅读界面、控件与交互面板 |

## 坐标与状态

阅读位置使用半页整数单位：`page * 2 + halfIndex`。整页模式只使用偶数位置；切换模式不会修改已有音频翻页点。偶数为完整 page，奇数为下一页上部加当前页下部，最大位置 `2 * (pages - 1)`。上下区域默认按 0.5 分界，可按谱单独调整 0.3–0.7；笔迹按落笔所在区域归属源页，跨界剪裁。

笔迹点存储相对原始页面的 `x / y / pressure`，宽度相对页面宽度保存。绘制和 PDF 导出使用同一套 `Ink.draw`。页面缩放、屏幕旋转和设备分辨率不会改变保存的坐标。擦除以整笔为单位；撤销 / 重做限当前页面当前阅读会话，正式笔迹可跨启动保存。

SQLite 表为 `scores`、`folders`、`ink`、`bookmarks`、`cues`、`directory_links`。删除乐谱会级联清除关联记录。更新 `scores` 必须使用 UPDATE / INSERT，禁止 REPLACE 导致外键级联删除笔迹。`saveReading` 合并阅读字段，避免异步绑定伴奏时被旧的界面快照覆盖。

## 线程与性能

- 应用级单线程 I/O 队列按顺序执行导入、元数据更新、笔迹保存和备份。批量文件逐个处理，失败逐项报告；只有谱面与封面完成后才写入可见元数据。
- `PageWindow` 使用一个渲染线程，`PdfRenderer` 只在该线程访问并关闭。窗口最多 5 页，包含当前上下源页、前方两页与后方一页，边界处只加载存在的页。像素预算按应用堆上限的 1/6 与 80 MiB 中较小者计算，平均分给 5 页；额外保留可见帧与解码空间。请求被合并为最新目标，每渲染完一页重新检查目标，避免快速翻页累积工作队列。
- 画布把上下两张图和源页身份一起提交；缓存命中在主线程当帧提交，未命中保留当前谱面。超过 180 ms 才显示同纸色的小提示。等待时不接受笔画，避免在旧画面写入新页；首次打开的加载底色跟随纸色。
- 页面光栅化尺寸有上限；图片导入保留原始字节与 EXIF，显示时采样解码。封面单独缩小存储。
- 谱库用 RecyclerView 回收单列、多列紧凑行或封面卡片，展示偏好持久化；封面在两条后台线程载入，8 MiB 缓存。`FolderBrowser` 按父目录索引数据，每层使用 RecyclerView 与本层搜索，快捷栏仅创建前 5 项，不创建几百个横向按钮。
- 绘笔在原生 Canvas 即时显示，笔画完成后持久化。多指触摸时保留正在进行的主触控笔笔画；实体笔的系统防误触效果仍依赖设备。
- 独立节拍以 48 kHz PCM 帧计时；伴奏场景保留音轨采样率，点击样本转换到该采样率。`PcmMixer` 按绝对帧位置混合，`PcmEngine` 每次准备约 10 ms 音频块，流式读盘、非阻塞写入单个 AudioTrack；不由 UI 定时器发声。显示刷新单独以 100 ms 周期读取播放头。

## 输入与格式扩展

新输入设备把事件转换成 `NEXT / PREVIOUS / FIRST / LAST`，调用同一个翻页命令入口。1.0 已通过 `PageTurnController.Input` 接入 MIDI 与前摄输入；平台权限由输入模块按需请求。后续输入仍复用该端口。

结构化格式集中在 `GpConverter`。首版生成固定页面并保留原文件，未来可以增加动态音轨选择和按小节定位；这时需新建具有小节标识的结构化批注模型，不能把页面坐标直接当小节坐标迁移。

OCR 源文件通过构建参数选择，主业务只依赖 `TempoScanner` / `TempoResult` 与可选 `TempoDetector.recognize(Bitmap)`。可用 Tesseract 或其他本地模型替换，而不影响文件导入与谱库。

## 数据与边界

SAF 仅访问用户主动选择的 URI 与树形目录。`LinkedDirectories` 负责递归扫描、去重与真实文件移动；复用 `ScoreImporter` 建立私有缓存。目录扫描只新增，外部改名/删除/内容变化不做双向同步。媒体复制进私有目录，导入成功后不依赖外部文件是否移动。不声明 INTERNET / ACCESS_NETWORK_STATE，应用不提供远程服务。

ZIP 路径检查使用规范化路径，拒绝穿越、绝对路径和反斜杠，按实际解压字节计数。恢复先写缓存目录，校验后使用新 UUID 在数据库事务中合并；失败回滚数据并清除新建目录。既有谱库不会被备份覆盖。

当前数据库 schema 为 2，备份 schema 仍为 1。1→2 增加目录链接表并把旧奇数翻页点回落到原页，Score.from 对旧阅读位置同样迁移。恢复备份清除外部 URI 关联。升级必须明确提供迁移；禁止破坏性重建。导出 PDF 为带笔迹的光栅页面，原始 PDF 中的矢量和文本结构不保留；完整备份保留原始谱面和独立笔迹。

## 0.2 阅读界面与媒体

FrameLayout 中谱面铺满，上下工具栏覆盖在谱面之上，以 translationY / alpha 动画收放，不重设画布尺寸。PanelMenu 用 PopupWindow + 分组行实现锚定菜单。PaperStyle 仅在绘制时应用色彩矩阵，原图和笔迹导出保持原色。

ClickSamples 在音频线程首次播放时载入 6 个 CC0 PCM 数组，播放循环不重新读取点击资产、不分配采样数组；首拍使用 hi，其他拍使用 lo。PracticeTransport 分离音频播放与节拍开关，音频关闭时翻页点记录/跟随不会被节拍器时钟驱动。

## 0.2.1 音量处理

`ClickGain` 在首次载入资产时施加 1.45 倍线性增益，超过 0.8 满刻度的部分进入平滑压缩区，渐近上限为 0.98。PCM 原始资产与署名不变；处理后的数组独立缓存，播放循环只乘用户原有音量值。6 个样本 RMS 幅度提高约 36.4%–41.5%，不会覆盖原有音量偏好，也不会改系统媒体音量。

## 0.2.2 统一音频时间轴

`PracticeTransport` 保留播放、暂停、独立开关、跳转、循环等界面接口，内部改为单输出引擎。`Metronome` 仅保存节奏参数与状态；`BeatGrid` 用整数帧计算拍点，避免逐拍浮点累积。`PcmMixer` 从伴奏绝对帧确定节拍的样本位置，将音乐与节拍先混合再输出，叠加峰值使用平滑限制；中途启用不会重新建立零时刻。

`PcmAudio` 在解码线程通过平台解码器生成带版本头的双声道 PCM16 文件；保留原采样率，统一处理单声道、PCM 精度与编码器首尾填充。缓存键包含私有源文件路径、长度及修改时间；临时文件完整写入后才提交。512 MiB LRU 软预算和引用固定避免淘汰正在使用的文件；单轨 2 GiB 上限，磁盘空间不足或格式异常会清理临时文件并报告失败。新绑定先准备成功再提交，解码缓存不进入备份。

输出线程单独串行执行，以 AudioTrack 播放头计算进度和节拍指示；UI 暂停会立刻暂停 / 冲掉队列，线程自行关闭文件与输出，不阻塞 UI 等待退出。正在播放伴奏时只切换节拍混音标志，保持同一个输出；跳转和循环设置变更从当前时间重新开始，旧回调按播放实例拒绝。加载以代数取消旧结果，退出或归零取消待播放请求，异步完成不会意外开始播放。

`SplitControl` 封装主动作与附着设置入口，`FlowControls` 只负责按完整按钮组换行。归零复用传输、翻页控制器与画布缩放接口，不新增一套阅读状态模型。PDF 音乐结构识别未接入，后续边界见 [播放光标调研](RESEARCH-PDF-CURSOR.md)。


## 1.0 输入与双页扩展

`input/` 隔离设备连接、规则和设置界面：`BluetoothMidi` 仅负责 BLE 扫描和 Android MIDI 输出端口；`MidiParser` 处理流式消息，`MidiBinding` / `PressGate` 处理映射和时序。`CameraInput` 使用 CameraX 最新帧队列与 MediaPipe VIDEO 模式单线程推理；`CameraGestures` 是可独立测试的纯 Java 规则。`HandsFreeControls` 管理权限、生命周期、学习状态和设置，向既有 `PageTurnController.Input` 分发命令。

`ReaderActivity` 改为 `ComponentActivity` 以提供 CameraX 生命周期；暂停时停止相机分析和 MIDI，退出时关闭模型与工作线程。触摸、键盘、免手输入、音频翻页点共享控制器。设置窗口不实际翻页，写入一笔批注期间不接收免手翻页。输入设置是设备本地 SharedPreferences，不进入乐谱归档。

双页仍使用原有“源页号 × 2”的位置单位；双页整翻步长 4，滑动单页步长 2，竖屏半页步长 1。`Score.spread` 与 `spreadSlide` 为兼容旧 JSON 的可选字段，不需要数据库迁移。双页画布分别计算左右源页矩形，沿用各页归一化笔迹坐标与原始页号。五页 PageWindow 已能同时提交两个可见源页，不增加第二套渲染缓存。


## 1.0.1 相机与输入更新

`CameraInput` 使用 CameraX ResolutionSelector 约束输出候选尺寸，`RgbaFrame` 在旋转与模型处理前仅复制最长边 640 像素的采样图像，防止厂商返回大尺寸导致高开销。日志分别记录源尺寸、处理尺寸和前处理时间。

`EyeCalibration` 仅在当前相机会话中保存左右眼自然睁开的开合度基准；`CameraGestures.Wink` 根据相对闭合幅度处理单眼分向或双眼保持动作；持续时间、重新睁眼、冷却与姿态有效性仍共同约束输入。`Wave` 加入同类手部、大小一致的张掌双帧快速路径，普通路径使用三点轨迹。

`HandsFreeControls` 的翻页配置窗口允许实际输入；ReaderActivity 仅额外认可该配置窗口持有焦点，其他窗口/后台/正在书写仍拦截。MIDI 学习期间不翻页。旧 CC67 上一页 / CC66 下一页组合只迁移一次，保留绑定通道；其他自定义输入不覆盖。

`DiagnosticExport` 复用已有日志导出器，经 Activity Result API 直接从翻页配置保存 ZIP；首页独立诊断入口保留用于故障恢复。正式版不再默认启用诊断；已显式保存的记录开关偏好延续。


## 1.1 可选在线模块与练习控制

以本节为当前实现，前文的“无 INTERNET / 无联网模块”为初版历史边界。`online/` 负责 HTTPS 下载、Mutopia 目录解析、网页入口与收藏；成功取得文件后调用已有 ScoreImporter，再通过 LinkedDirectories.move 写入分类或真实目录。网络和校验有界，来源 JSON 与本地 sourceUri 分离。阅读画布仍只读本地文件；不引入 WebView、服务器或模型网络请求。

`PersonalizedEyes` 分阶段采样个体睁闭眼，`EyeHold` 在重新睁眼时提交，`AirSwipe` 从镜像坐标轨迹判断方向。使用已有官方手部模型包中的未修改 Hand Landmarker，移除静态手势分类器。历史 EyeCalibration / CameraGestures 仅留在 JVM 测试夹具中；发布代码使用 1.1 规则。

`MidiControl` 保存每条 CC / Note / PC 的触发模式、通道、双次窗口、冷却和 ReaderAction。现有两踏板偏好只迁移一次；所有规则都先更新按下状态，再选择首个触发动作。BluetoothMidi 复用 MidiManager 接入 USB 输出端口，不发送 MIDI。ReaderAction 调用已有 PageTurnController / PracticeTransport，不创建第二套阅读状态。

`PracticeTimeline` 以输出帧映射到音频源帧，包含预备拍和 A–B 区间；PCM 仍混入同一个 AudioTrack。预备拍设置在启动时取快照，音频启点按帧衔接；变速由同一 AudioTrack 保调完成，定位点保持源音频毫秒坐标。仅节拍器模式忽略伴奏循环区间与变速。新增每谱字段均为可选 JSON，saveReading 按字段合并而非覆盖来源或音频绑定。


## 1.2 目录、分类与相机控制

当前以本节覆盖前文的分类 / 目录混用。数据库 schema 3：folders + directory_links 仅表示真实 SAF 目录，Score.folder 是单一位置，空字符串表示应用私有存储；categories 定义虚拟分类，Score.categories 是 JSON 内有序去重成员集合。saveReading 合并阅读字段，避免覆盖分类或文件来源。旧非关联 folders 原地迁移为 categories，名称保留原路径。

LibraryPickers 统一复用 FolderBrowser 的逐级真实目录选择与独立多选分类面板，LibraryActivity 实施位置与分类交集筛选。LinkedDirectories 是真实文件操作边界：匹配授权父目录、同名拒绝覆盖、复制校验与可选准确单文件删除。未关联源只复制，不获得删除权。删除谱面同时清理其 PCM 缓存；被播放端持有的缓存延迟到最后一次 close 后移除。

ImageScoreFile 将图像谱打包为通用 CBZ，沿用 ScoreImporter 解包、PageSource 图片渲染与原书签 / 笔迹模型；外部单文件与应用阅读缓存分工保持。完整归档仍使用兼容 schema 1 外壳，organization 2 保存分类映射；恢复时将外部谱放回私有存储并清除原设备 SAF 权限来源。

HandsFreeControls 四页共享生命周期与诊断栏。EyeHold 的可选额外单眼对比默认 0，就绪 / 重开也采用用户幅度阈值。AirSwipe 使用两点轨迹与现有手部 landmark，CameraInput 根据启用模型选择采集 / 复制尺寸。MouthCalibration 使用唇部 13 / 14 与嘴角 61 / 291，复用已有 Face Landmarker，保持后回到闭嘴状态提交 ReaderAction。所有相机输入保留默认关闭，不增加服务器或新模型。

嘴部索引依据官方 [MediaPipe face mesh connections](https://raw.githubusercontent.com/google-ai-edge/mediapipe/master/mediapipe/python/solutions/face_mesh_connections.py)。测试用 DocumentsProvider / 授权 Activity 位于 androidTest，发行 manifest 不包含这些测试入口。


## 1.2.1 浏览与触控修正

LibraryStore.descendants 在一次过滤前计算含自身的目录子树，使用队列与 visited 集合处理不完整或循环父链。首页空目录选择代表所有谱库记录（包括所有已关联根目录）；存放位置的空 ID 仍表示私有文件目录。这个显示语义变化不修改 Score.folder 或任何文件。

FolderBrowser 与 LibraryPickers.categories 共用 PickerPopup 的锚定定位和 IME 避让，分类保持临时集合直到保存。Ui.tapOnly 阻断 Spinner 原生拖动打开路径：ACTION_DOWN 记录位置，滑动 / 取消锁定本次手势无效，合格 ACTION_UP 才调用 performClick；不劫持父视图的滚动，也不修改键盘与无障碍点击接口。只应用于菜单入口，不替换分类条目的长按操作。


## 1.3 原谱几何与播放

新增 `structure` 包，复用 PageSource、ScoreCanvas、PageTurnController、PracticeTransport 和应用 I/O 队列。小节数据为各谱目录内的独立 schema 1 `structure.json`，不改变数据库 schema 3；备份按现有媒体文件机制携带。详细边界、线程、坐标与动画策略见 [1.3 设计](STRUCTURE-1.3.md)。
