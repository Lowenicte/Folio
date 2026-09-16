# 调研与首版边界

记录日期：2026-09-14。根据用户给出的 IMSLP、piaScore、Newzik 使用场景提炼需求；没有复制这些产品的资源、品牌或代码。

1. Android 原生 [PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) 适合按页渲染本地 PDF。PDF 的固定排版与结构化乐谱排版是两种问题，因此使用公共阅读画布承接 PDF、图片及排谱结果。
2. alphaTab 官方提供 [Android 集成方式](https://www.alphatab.net/docs/getting-started/installation-android)，其传统 View 与原生 Canvas 引擎可直接集成。固定使用 1.6.1 并复用公开的 ScoreLoader / ScoreRenderer API。
3. [Guitar Pro 8 格式支持说明](https://alphatab.net/docs/formats/guitar-pro-8/) 对功能有逐项兼容差异。首版读取文件并排谱，不声称支持 GP8 编辑、全部特殊奏法或嵌入音轨。测试使用原创 MusicXML 导出的 `.gp`；未获得用户实际 GP8 样本，复杂实际文件仍需验收。
4. [AudioTrack](https://developer.android.com/reference/android/media/AudioTrack) 可请求低延迟输出；这不构成跨设备的延迟保证。采用 PCM 帧计时减少 UI 调度抖动，并把音频输出、伴奏控制和页面时间点分开。
5. [ML Kit 条款与隐私](https://developers.google.com/ml-kit/terms) 独立于应用源码许可。默认版包含本地 OCR 模型，并在合并 manifest 中移除联网权限；提供 `-PwithOcr=false` 以移除 Google OCR 依赖。
6. alphaTab 是 MPL-2.0，alphaSkia 的上游许可为 BSD-3-Clause（包含 Skia / FreeType 相关许可），Bravura 为 SIL OFL。相关全文、版权及源码链接随项目与 APK 提供，见第三方声明。

选择固定版面作为首版共同阅读模型，是为让手写批注、半页位置和伴奏时间点保持一致。动态排谱、OMR、逐小节追踪和音符编辑需要后续独立模型；不能通过简单 OCR 或 PDF 缩放自动获得。

后续专项调研：[PDF 播放光标](RESEARCH-PDF-CURSOR.md)、[前摄手势 / 单眼眨眼与 FP-30X、P-525 MIDI 踏板翻页](RESEARCH-HANDS-FREE-TURNING.md)、[在线找谱与下载导入](RESEARCH-ONLINE-SCORES.md)。输入调研记录的是 0.2.2 阶段的能力边界，实现进展见 1.0 / 1.0.1 更新文档；在线找谱目前仅完成调研。
