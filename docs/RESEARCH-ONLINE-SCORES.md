# 在线找谱与导入可行性 · 2026-09-15

本轮仅调研，未修改 App 功能、权限或发行包。结合当前 `ScoreImporter`、分类导入流程及离线阅读架构核查。以下区分官方文档、本次连通性验证和建议设计；一次成功访问不代表所有地区、设备和未来版本都可用。

## 结论

可以增加在线找谱、网站浏览、网页收藏及下载到本地分类，不需要重写阅读器或加入 AI 模型。建议先提供 IMSLP 官方网页入口和浏览器分享导入，再用 Mutopia 验证原生搜索与直接下载。不同来源分别声明支持“网页浏览”“目录检索”“文件下载”的能力，避免给所有搜索结果显示同一个不可兑现的下载按钮。

软件开源、谱件开放许可、网站允许怎样访问，是三个不同条件。应保留每个版本的作品页、编订者和许可；古典作曲家去世很久也不能替代对具体编订版本的判断。IMSLP 官方说明不同地区的公版状态可能不同。[公版说明](https://imslp.org/wiki/Public_domain)

## 来源评估

### IMSLP：优先覆盖，分阶段接入

官方 API 文档提供人物目录（`type=1`）和作品目录（`type=2`），支持 `start` 分页及 JSON 等输出。文档未提供关键词查询和具体 PDF 版本清单的完整接口契约。因此可以研究缓存作品目录后检索，但不能把这份 API 描述成现成的“搜索并下载任意 PDF”服务。[官方 API](https://imslp.org/wiki/IMSLP:API)

本次在开发机向文档接口的 HTTPS 地址发送一次作品目录请求：HTTP 200，`text/plain; charset=UTF-8`，响应 314,418 字节。响应预览包含 `id`、`type`、`parent`、`intvals.composer`、`intvals.worktitle`、`intvals.icatno`、`intvals.pageid` 和 `permlink`。只验证了首批响应和字段预览，未进行全量分页、完整索引构建或下载解析。

验证地址：

```text
https://imslp.org/imslpscripts/API.ISCR.php?account=worklist/disclaimer=accepted/sort=id/type=2/start=0/retformat=json
```

第一阶段打开官方搜索/作品页，由用户选择总谱、分谱、编订版，再经网站正常下载流程导入。官方会员说明包含免下载等待和即时访问新上传文件，说明下载流程存在用户状态差异；不应把这些步骤当作可忽略的静态链接。[会员说明](https://imslp.org/wiki/IMSLP:Subscriptions)

第二阶段再验证目录同步、版本列表接口及访问政策；必要时联系维护者确认适合第三方应用的接入方式。本轮未找到并验证完整的第三方文件下载接口或批量抓取约定。也未验证 IMSLP 的 robots 文件，不据此断言允许或禁止抓取。不要根据其使用 MediaWiki 就默认所有通用 API 模块可用。

### Mutopia：首个直接下载来源的合适候选

官方提供按曲目列明许可的谱件、PDF、MIDI 和 LilyPond 源文件，许可包括公版、CC BY、CC BY-SA 等。其乐谱源文件及网站工具保存在官方链接的 GitHub 仓库，适合研究建立小型可缓存目录。[许可说明](https://www.mutopiaproject.org/legal.html)、[贡献与元数据说明](https://www.mutopiaproject.org/contribute.html)、[仓库](https://github.com/MutopiaProject/MutopiaProject)

本轮验证谱例 **Pavan: Belle qui tiens ma Vie / T. Arbeau**：作品页明确标注 Public Domain，提供 A4 / Letter PDF。浏览工具成功打开两页 PDF；开发机 HEAD 请求返回 HTTP 200、`application/pdf`、Content-Length 49,805。未把该文件导入 Android App，故不能称为已完成端到端测试。[谱例页面](https://www.mutopiaproject.org/cgibin/piece-info.cgi?id=1)、[A4 PDF](https://www.mutopiaproject.org/ftp/ArbeauT/Orch/belle/belle-a4.pdf)

建议优先下载已有 PDF；Folio 不支持 `.ly`，无需在平板引入 LilyPond 编译器。网站未查到稳定 JSON 搜索 API，原生搜索需另外构建目录适配；GitHub 仓库也不能默认每个路径都有编译好的 PDF。其 robots 当前允许抓取，但这不是额外的内容授权或服务保证。[robots](https://www.mutopiaproject.org/robots.txt)

### Wikimedia Commons：适合后续补充

MediaWiki Action API 有关键词检索和文件信息接口；Commons 文档说明可通过 `imageinfo` 的 `extmetadata` 获取许可、作者等信息。可以组合搜索、文件 URL/MIME 和元数据，筛选 PDF/图片；返回结果仍需区分乐谱、封面、说明书等，并处理元数据缺失和多许可情况。本轮只核查文档，未实测完整的乐谱查询请求。[Search](https://www.mediawiki.org/wiki/API:Search)、[Imageinfo](https://www.mediawiki.org/wiki/API:Imageinfo)、[Commons 元数据](https://commons.wikimedia.org/wiki/Commons:Machine-readable_data)

### OpenScore：开放的结构化谱料补充

已核查的 **OpenScore Lieder** 仓库包含 MuseScore 格式的歌曲及关联数据，明确使用 CC0，并请求公开使用时署名。它是特定语料库，不等于所有 OpenScore 项目或整个 MuseScore.com 都采用同样许可。[仓库说明](https://github.com/OpenScore/Lieder)、[许可](https://raw.githubusercontent.com/OpenScore/Lieder/main/LICENSE.txt)

当前 Folio 不支持 `.mscz/.mscx`。可在发布目录的构建阶段用 MuseScore 导出 PDF/MusicXML，再交给现有导入器；是否需要托管转换结果、转换质量和资源成本需单独验证。仓库 README 所述的 MuseScore.com 多格式下载不作为当前网站所有谱件可下载的保证。

### MuseScore.com：网页入口，逐谱遵循官方可用操作

官方帮助列出了 PDF、MusicXML 等下载格式，同时说明账户和内容类型会影响下载；部分谱件可关闭下载。站外使用还涉及具体权利人的授权。不能把桌面 MuseScore 的开源许可延伸为整站谱库授权，也未验证可供本项目使用的官方公共搜索/下载 API。[下载说明](https://help.musescore.com/en/articles/8535931-download)、[下载按钮说明](https://help.musescore.com/en/articles/11099977-why-do-some-scores-not-have-a-download-button)、[站外使用说明](https://help.musescore.com/en/articles/8535923-use-a-score-outside-musescore)

帮助文章存在更新时间差异，不将具体订阅权益和每日额度写死在 App。初期仅提供网页访问，按当时网站和谱件允许的方式获得文件后导入。

## 建议交互与实现

### 第一轮：在线入口与导入闭环

1. 首页“导入”中加入“在线找谱”和“粘贴链接”。选择来源、输入曲名/作曲家/作品号后，打开官方页面。不要承诺此时已有统一的原生搜索结果列表。
2. 有实际可下载文件时，选择现有分类，展示下载进度，成功后进入谱库；普通 HTML 链接提供“打开网页”“收藏网页”。
3. 增加浏览器/文件管理器“分享至 Folio”的接收入口。文件 URI 走本地导入；分享文本里的 URL 先识别类型，不能作为文件 URI 直接送入 ContentResolver。
4. 收藏网页保留独立的网页条目类型，不伪装成本地谱。第三方网页内的分页和播放器不自动受 Folio 的踏板、相机、批注控制；PDF/MusicXML 等成功导入后才能完整复用现有阅读能力。

网页优先考虑系统浏览器或 Custom Tabs，沿用浏览器的会话和站点兼容能力；需要允许浏览器不支持 Custom Tabs 时回退。不要假设浏览器下载完成会自动回传文件给 Folio，闭环仍需分享入口或用户选择文件。[Android Custom Tabs](https://developer.chrome.com/docs/android/custom-tabs)

### 第二轮：受控来源的原生搜索与下载

建议流程：搜索 → 选择作品 → 选择编订版本/总谱或分谱 → 选分类 → 下载导入。结果显示来源、作曲家、编订者、乐器、格式、许可；没有可靠数据的页数/难度不猜测。不要把同名曲目各版本自动合成一个谱。

先接 Mutopia 小目录；IMSLP 原生目录搜索待同步协议与规模核实后加入，文件下载仍可跳转官方页。元数据轻量缓存、分页加载、用户发起后才下载正文，避免打开首页即扫描站点。中文曲名别名需要另建映射或交由站点搜索，不将英文元数据检索宣称为完整中文搜索。

“指定谱源搜索”可以从少量适配器开始；“全网搜索并自动识别任何网站”需要额外的搜索服务或浏览器搜索入口，且每站解析维护成本不同。本阶段无需引入付费搜索 API、AI 搜索或自建大规模爬虫。

## 与当前代码衔接

- `AndroidManifest.xml` 当前明确移除 INTERNET / ACCESS_NETWORK_STATE；没有外部 ACTION_SEND / ACTION_VIEW 导入入口。仅跳转外部浏览器可以维持本体不联网；App 自己搜索、下载必须增加联网权限，并同步更新离线说明、隐私说明和开源构建文档。
- `ScoreImporter.importFile(Uri, folder)`、`LibraryActivity.chooseImportTarget` / `processDocuments` 已覆盖本地分类导入。远程文件应先写受控临时文件，再复用导入器；不要在阅读画布里加入 HTTP 加载。
- 用统一 `ScoreProvider` 适配来源，每个来源声明可检索、可列版本、可直接下载或仅可打开网页。下载队列与来源解析分离，支持取消、失败重试和过期回调拒绝。保持联网功能关闭时本地读谱完全可用。
- 增加独立来源元数据：provider/work/edition ID、作品页 URL、许可标识及链接、作者/编订署名、导入时间、内容哈希。现有 `sourceUri` 用于本地目录关联，不混用成网站 URL；备份恢复也要保留来源信息。
- 若目标是已链接的真实目录，复用 SAF 写入及现有目录归类逻辑；只有写入成功才声明文件已保存到该目录，避免只有私有缓存却显示同步完成。
- 下载校验 HTTPS、跳转、文件类型和实际字节限额，检测 HTML 错误页伪装成 PDF；沿用现有 PDF/压缩包解析保护。不要缓存第三方密码或把登录 Cookie 写入诊断文件。
- 记录来源 ID、阶段、HTTP 状态、耗时、字节数与错误类型即可帮助调试；诊断默认不写完整查询词、URL 参数和令牌。使用可识别 User-Agent、低并发、缓存及服务端退避提示；正式接入时复核各站政策。[MediaWiki 调用规范](https://www.mediawiki.org/wiki/API:Etiquette)

## 下一步验证范围

正式实现前后需验证：目标平板网络可达性；IMSLP 普通/登录状态及不同下载节点；Mutopia 多版本/多文件曲目；浏览器分享和回传；中文文件名；重复导入；选真实目录后的写入；断网、取消、磁盘不足；HTML 冒充 PDF；大文件和应用重启恢复；来源信息的备份恢复。

本轮证据支持“能够实现”，不支持“所有网站都能无障碍直下”。建议首轮交付范围为 **IMSLP 网页找谱 + Mutopia 直接下载试点 + 链接/文件分享导入 + 来源记录**，暂不更改 1.0.1 正式包。
