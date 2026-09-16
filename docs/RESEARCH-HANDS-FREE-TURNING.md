# 免手翻页调研：摄像头与电钢琴 MIDI

> 这是实现前的研究记录。后续已在 1.0 接入 BLE-MIDI、眨眼与挥手，当前行为和实验边界以 [1.0 更新说明](UPDATE-1.0.md) 为准。

2026-09-14。基于 Folio 0.2.2 的现有代码、Android / Google 开发文档及两款电钢琴的厂商资料。**本轮仅调研，未接入摄像头或 MIDI，也未连接实体琴验证。**

## 结论与优先级

| 方案 | 可行性 | 主要代价 / 限制 | 建议 |
| --- | --- | --- | --- |
| 电钢琴蓝牙 MIDI 踏板 | 两款型号均有协议依据 | 连接兼容、重复事件、踏板原有演奏效果 | 优先做连接与学习映射实验 |
| 前摄单眼眨眼 | 现有模型可提供左右眼状态 | 光线、眼镜、低头、误触发与个体动作差异 | 第二优先级，可选实验功能 |
| 前摄手势 | 现有模型支持手形与关键点 | 琴手要抬手进入前摄视野；弹奏动作可能干扰 | 用户有明确场景时再做 |
| 独立蓝牙 HID 翻页踏板 | 当前已有键盘翻页入口 | 外设必须发送应用支持的按键 | 保留现有路线；无需摄像头推理 |

以上优先级是结合本项目的工程判断，不是已测得的准确率排名。三种新增输入都不需要理解 PDF 音乐结构，能够复用现有整页 / 半页翻页行为。

## 1. 前置摄像头：能做，重点是识别“有意发出的命令”

### 可复用的技术

CameraX 的 `ImageAnalysis` 可分析连续相机帧；采用 `STRATEGY_KEEP_ONLY_LATEST`，推理跟不上时丢掉旧帧，避免翻页命令积压。选择前摄并把相机绑定到阅读界面生命周期，离开时关闭。[CameraX 图像分析](https://developer.android.com/media/camera/camerax/analyze)

MediaPipe 有 Android 的 Face Landmarker 和 Gesture Recognizer，支持实时流异步处理。前者提供人脸关键点与表情系数，包含左右眼闭合项；后者提供手部关键点和张掌、握拳等预设手势。普通 RGB 前摄即可作为输入，不要求深度摄像头。左右挥手是跨帧轨迹，需要在关键点上增加时序判断，不能把静态手势分类当作现成挥手命令。[人脸 Android 接入](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker/android)、[左右眼系数](https://ai.google.dev/edge/api/mediapipe/python/mp/tasks/vision/drawing_styles/face_landmarker/Blendshapes)、[手势能力](https://developers.google.com/edge/mediapipe/solutions/vision/gesture_recognizer)

另一条较小的验证路线是 ML Kit Face Detection：能返回左右眼睁开概率，官方列出捆绑模型约增加 6.9 MB。其眼睛分类要求比较正的人脸，官方给出的 Euler Y 范围为 −18° 到 +18°；低头看琴键、眼部被遮挡时不能继续盲目判定。已有 OCR 依赖不包含这项能力，仍需单独引入组件。[ML Kit Android](https://developers.google.com/ml-kit/vision/face-detection/android)、[分类限制](https://developers.google.com/ml-kit/vision/face-detection/face-detection-concepts)

面向未来开源，优先评估 MediaPipe 的本地模型路线。其框架代码为 Apache-2.0；具体模型资产仍要单独核对发布条款与署名，不能把代码许可证自动当作所有权重文件的许可证。本轮没有加入新依赖。[MediaPipe 许可](https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE)

### 单眼眨眼建议规则（待实验参数）

1. 设置页先显示小预览，确认正常坐姿下脸和双眼都可见，校准本人左右眼与前摄镜像方向。
2. 从“双眼正常睁开”进入待触发状态；一眼明显闭合、另一眼持续睁开才计时。双眼同时闭合不翻页。
3. 刻意闭合约 300–500 ms 后触发一次；必须双眼恢复正常并经过约 800 ms 冷却，才允许下一次。阈值和时长供校准调整，不作为已经验证的默认标准。
4. 看不清、脸丢失、头部角度不适合、画面卡顿时取消当前候选动作；重新捕获后重新建立基线，不能把遮挡或恢复当成眨眼。
5. 可设置右眼下一页、左眼上一页；若只能舒适地眨一侧，先仅配置下一页。长时间闭眼不应连续翻页。

模型只提供特征，不能直接证明用户“想翻页”。误翻比偶尔漏翻更影响演奏，因此初版应偏保守，始终保留触摸和实体按键。低头、自然眨眼、眯眼、眼镜反光及身后有人经过都应进入负样本测试。

### 手势建议规则（待实验）

可以采用“指定区域内张掌短暂停留”或“张掌后左右移动”作为命令，完成后必须撤回再重新激活。避免把任何手部移动、单帧张掌直接映射翻页。平板放在谱架上时，正常弹奏的双手未必在前摄视野内；需要抬手的方案对钢琴演奏未必有收益。

### 对当前 App 的影响

- 仅用户开启摄像头翻页时请求相机权限。正常读谱不启动相机；校准时显示预览，阅读时只留清晰的启用 / 暂停状态。
- 可以设计为全部本地处理，不保存视频、不做人脸身份识别、不需要麦克风。系统相机使用指示仍会显示。
- 实验从中等分辨率、约 15–20 次 / 秒分析开始，在独立线程运行；相机实际帧率与分析频率分开控制。这个数值是测试起点，不能保证所有平板的准确率或耗电。
- `ReaderActivity` 目前继承普通 `Activity`，接 CameraX 时需提供正确的 LifecycleOwner 或等价生命周期管理。不要把推理放入音频输出线程、PDF 渲染队列或笔迹保存队列。
- 需要测量开启相机前后的电耗、温升、推理延迟和翻页性能；不能只看开发机上的单帧识别速度。

## 2. FP-30X 与 P-525 的蓝牙 MIDI

**蓝牙音频、蓝牙 MIDI、蓝牙 HID 是不同通道。** 连接到琴的音频端点只解决声音播放，不会让应用收到钢琴键或踏板事件。新增功能应在 App 内扫描并打开 BLE-MIDI 设备，不能仅依赖 Android 系统“已连接”的音频状态。

| 核查项 | Roland FP-30X | Yamaha P-525 |
| --- | --- | --- |
| 内置蓝牙 MIDI | 官方规格与手册支持，名称通常为 `FP-30X MIDI` | 官方规格与手册支持，名称通常为 `P-525 MIDI` |
| 钢琴键 | MIDI Note On / Off，可带音高、力度、通道 | MIDI Note On / Off，可带音高、力度、通道 |
| 标准踏板消息 | 发送 CC64 延音、CC66 选择延音、CC67 柔音 | 数据表列有发送 CC64 / 66 / 67 |
| 三踏板配件 | KPD-70；没有三踏板就不能凭空获得中 / 左踏板事件 | LP-1 / FC35；有单踏板输入及踏板功能分配 |
| 琴内踏板重分配 | 官方明确功能固定，不能重分配 | 可分配表中列出的功能，不等于任意 CC 编号 |
| 实机结论 | 尚未在用户设备上验证 | 尚未在用户设备上验证 |

蓝牙配置可能随销售地区变化，最终需核对实际购入版本。FP-30X 的 MIDI 文件第 7–8 页是 **Transmit Data**，明确列出上述音符与踏板消息；这里没有把“可接收”误当成“可发送”。[Roland 规格](https://www.roland.com/uk/products/fp-30x/)、[连接手册，第 6–8 页](https://static.roland.com/assets/media/pdf/FP-30X_eng04_W.pdf)、[MIDI 官方下载入口](https://www.roland.com/uk/support/by_product/fp-30x/owners_manuals/4d8c19c2-49a6-4272-8218-c846dd36bb58/)、[厂商 MIDI 手册镜像，供核对正文](https://manuals.plus/m/55d72c225a6786ce319f4eb29b063303926186b5e238747dfd8a596c836686de.pdf)、[踏板功能说明](https://support.roland.com/hc/en-us/articles/27624937878811-FP-30X-Can-I-assign-different-functions-to-the-pedals)

P-525 的官方规格列有 Audio / MIDI；用户手册第 82 页说明 MIDI 蓝牙连接，第 17 / 97 页列踏板功能，第 105 页可控制是否发送 Note / Control Change 等消息。Data List 的 MIDI Transmission 与实现表提供踏板消息依据。左右 / 中间踏板的行为可能随所选音色与分配变化，应采用实测学习映射。[Yamaha 规格](https://usa.yamaha.com/products/musical_instruments/pianos/p_series/p-525/specs.html)、[用户手册](https://data.yamaha.com/files/download/other_assets/9/2169949/VHC0460_P-525_owners_manual_En_D0.pdf)、[Data List](https://data.yamaha.com/files/download/other_assets/9/2169979/p525_en_de_fr_es_dl_b0.pdf)

资料访问说明：Roland 国际站下载按钮未直接提供可读取正文，发送章节使用厂商手册的镜像核对；Yamaha Data List 首次可检索到正文，后续部分页访问返回 403。未据此宣称完成了 BLE 抓包或逐设备兼容测试。

### “按键信息”的边界

钢琴的 88 个琴键和踏板属于 MIDI 演奏消息，可用于映射。面板上的菜单、音量、功能、节拍器按钮则不能一概视为独立遥控键：有的只改变本机设置，有的发 Program Change 或专有消息，未必存在稳定的一次按下事件。因此初版明确支持 Note 与 CC，面板按钮逐个验证后再考虑。

### 最关键的使用限制：踏板原有作用还在

App 是接收者。它忽略某个 CC，不会取消琴内音源已经执行的延音、选择延音或柔音效果。把 CC64 直接绑定下一页，意味着正常换踏板也会翻页；把中踏板绑定下一页，也可能改变正在响的音。因此不建议默认拿演奏中的延音踏板做翻页。

优先让用户选择本曲不需要的踏板，并明确告知仍可能有音色 / 延音影响；若要求翻页完全不影响琴声，独立翻页踏板更直接。P-525 允许按声部分别关闭某些踏板效果，但**关闭琴内效果后是否仍输出所需 CC，需要实琴确认**，不能在文档上推断出无副作用方案。也不宜默认把 Local Control 关掉，这会影响整台琴的发声路径。

双踩、长踩可减少某些误操作，但它们仍会作用于琴声，并增加操作等待；只能作为用户明确选择的扩展映射。

## 3. 接入现有代码的方案

Android `MidiManager.openBluetoothDevice()` 自 API 23 提供蓝牙 MIDI 读写，本项目 minSdk 26 满足 API 基础要求；还要运行时检查系统 MIDI 与 BLE 功能。收到琴的数据应打开其 `MidiOutputPort` 并连接 `MidiReceiver`，端口名称从设备角度定义。USB MIDI 可作为同一映射层的有线后备，不需要两套翻页逻辑。[MidiManager](https://developer.android.com/reference/android/media/midi/MidiManager)、[官方端口方向说明](https://developer.android.com/ndk/guides/audio/midi)

```mermaid
flowchart LR
    MIDI[蓝牙 / USB MIDI] --> Map[消息解析与学习映射]
    Camera[前摄眼部 / 手部特征] --> Intent[时序判断与防误触]
    Map --> Input[PageTurnController.Input]
    Intent --> Input
    Input --> Turn[NEXT / PREVIOUS]
    Turn --> Reader[现有整页 / 半页翻页与缓存]
```

以上是未来接入设计。当前代码已有 `PageTurnController.Input.dispatch(Command)`，`ReaderActivity.dispatch()` 汇入普通翻页入口。新输入只发送命令，不改页面编号计算，也不直接操作画布，从而保留笔迹提交、缓存和半页行为。

### 最小 MIDI 验证版的范围

1. 设备列表显示 BLE-MIDI / USB-MIDI 连接状态与明确断线提示；保留设备引用，退出阅读时正确关闭。
2. “学习下一页 / 上一页”中显示接收到的通道、Note 或 CC、数值，让用户踩一次并确认映射，避免硬编码型号 / 通道。
3. 一次踩下只触发一次，松开仅重新待命；连续半踏值采用可调阈值与回差。处理双音色 / 分键可能产生的跨通道重复，连接瞬间的已有按下状态不触发。
4. 音符按下映射必须区分 Note Off 与力度为 0 的 Note On。字节解析需处理消息跨回调分块、合并及 running status；BLE 封包交给 Android MIDI 服务，不自行再造 BLE-MIDI 栈。
5. 阅读界面之外、正在学习映射或打开阻塞设置时暂停翻页派发；过期 / 重连积压事件丢弃。初版仅接收，不向琴回送演奏数据，不自动改琴的设置。

Android 12+ 自行扫描 / 连接通常需 Nearby devices 下的扫描、连接运行时权限；旧系统扫描可能需要定位权限。也可评估 API 26+ 的 CompanionDeviceManager 配对界面，减少旧系统定位授权需求。只有用户进入连接功能时才发起授权，正常读谱不需要这些权限。[Android 蓝牙权限](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)

## 4. 验证门槛与未决项

| 验证 | 内容 |
| --- | --- |
| 两台实体琴 | 记录型号、销售地区、固件、Android 版本与踏板配件；蓝牙连接后逐个按键、逐个踩踏，确认收到哪些消息 |
| MIDI 稳定性 | 快踩、长踩、半踏、同时演奏、Dual / Split、多通道、断线重连；检查重复翻页与漏翻 |
| 琴声影响 | 比较开启映射前后琴声；P-525 分声部关闭踏板效果后同时检查声音与 MIDI 输出，FP-30X 按固定功能评估 |
| 摄像头负样本 | 自然眨眼、低头、左右看、调整眼镜、反光、逆光、他人进入、图像卡顿；单独记录误翻次数 |
| 摄像头有效动作 | 实际谱架距离、横 / 竖屏、有 / 无眼镜、不同光照；记录成功率、漏触发、动作完成到页面更新的延迟 |
| 同时练习 | 节拍器 + 伴奏 + 翻页缓存 + 摄像头并发，检查音频断续、帧耗时、温升和电量消耗 |

建议先完成 MIDI 事件监视与学习映射的小范围实验，取得两款琴的真实消息记录；再推进单眼眨眼。只有实体设备结果通过，才将对应能力标为正式支持，不在本轮承诺延迟数字或识别准确率。
