# Audiveris → Folio

可选的电脑识别与导入工具；当前 App 默认也可完全在安卓本机识别。已验证 Audiveris 5.11.0 Windows Console；Python 3.9+，转换器仅依赖标准库。

1. 安装 [Audiveris 官方版本](https://github.com/Audiveris/audiveris/releases/tag/5.11.0)。本工作区已部署便携运行目录，脚本会自动查找；其他电脑可用 `-Audiveris` 指定可执行文件。
2. PowerShell 中运行：

   ```powershell
   ./analyze-score.ps1 -ScoreFile 'D:/Scores/sonata.pdf' -OutputDirectory 'D:/Scores/analysis'
   ```

   可选 `-Python 'C:/Python312/python.exe'`。电脑需要有足够的可用内存；整谱可能需数分钟。
3. 把生成的 `.folio-structure.json` 和**相同的原 PDF**复制到平板。打开该乐谱 → 右上菜单 → 谱面分析 → 导入分析文件 → 校对谱面 → 右上角确认。点击底部 BPM 按钮播放光标；其右侧设置可单独开启节拍器。

已有同一谱面的 `.omr` 可使用 `-ExistingOmr 'D:/Scores/sonata.omr'` 跳过识别。也可跨平台运行 `python export_structure.py sonata.omr --source sonata.pdf --out sonata.folio-structure.json`。禁止将另一份 PDF 的分析强行绑定当前谱面；App 会核对 PDF SHA-256 和页数。图片可转换完整、页序一致的 OMR 书，但此版只对 PDF 提供哈希绑定校验。

每次运行保存独立 `analysis.log` 和原 `.omr`。转换只读其页面尺寸、谱表包围范围、小节边界、预期拍号；不读取 Slots、音符时值、识别出的实际 duration。CAUTIONARY 预告符号框会过滤。弱起、变拍号、跨页拆开的小节、反复必须校对；合并后保留一个小节的拍长，可单独修改。小节数字暂不自动改边界。

OCR 若提示缺少 English legacy engine，使用官方 [tessdata/eng.traineddata](https://github.com/tesseract-ocr/tessdata/blob/main/eng.traineddata)（非 tessdata_fast）置于 Audiveris 配置的 `tessdata` 文件夹；本机已配置。错误日志会保留，脚本不会假装识别成功。

## 开源边界

Folio 的桥接脚本和 JSON 读取代码沿用仓库 Apache-2.0。Audiveris 是独立桌面程序，遵循其 [AGPL-3.0](https://github.com/Audiveris/audiveris/blob/master/LICENSE)；当前主 App 源码包与 APK 已包含 Audiveris 本机运行组件，须遵守其 AGPL-3.0-or-later 许可；本目录的桌面导入工具仍可独立使用。Tesseract 数据按其项目许可提供。若另行分发 Audiveris，需保留其许可证并履行对应源码提供要求。数据接口参考 [Audiveris 官方说明](https://github.com/Audiveris/audiveris)，运行组件及对应源码的分发说明见 `docs/AUDIVERIS-MOBILE.md`。
