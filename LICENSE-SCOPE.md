# 许可证适用范围

Folio 公开发行的自有应用、引擎适配与构建代码整体采用 **AGPL-3.0-or-later**，见根目录 `LICENSE`。这是 2026-09-16 经项目所有者授权进行的开源发行整改；不再以“独立进程必然豁免”作为整体发行前提。

已有 Apache-2.0 文件的原授权与版权头继续保留，原已授予的权限不被撤销；它们作为与 AGPLv3 兼容的组成部分参与整体发行。第三方代码、字体、模型、声音和 JDK 不因此统一变成 AGPL，继续适用各自许可和例外。

| 范围 | 当前许可依据 |
| --- | --- |
| `app` 自有代码、`omr-mobile` 自有启动与通信代码 | 整体发行 AGPL-3.0-or-later；原 Apache 文件保留原声明 |
| `omr-engine` Audiveris 源码及引擎适配 | AGPL-3.0-or-later，见该目录 LICENSE 与文件版权头；字体、分类器和依赖另核对 |
| `omr-core`、`omr-lab`、`omr-runtime` 历史移植/实验代码 | 保留各文件 AGPL、GPL with Classpath Exception 或 Apache 声明，不能因根 LICENSE 改称全部 Apache |
| Android OpenJDK 与第三方库 | 各组件原许可、例外及对应源码要求，见 `THIRD_PARTY_NOTICES.md` |
| 字体、模型、音频、示例谱 | 各资产许可及来源记录，不能由上层代码许可覆盖 |

公开构建不含 ML Kit。JRE 的 Lucida 和 Audiveris 的五个可选旧字体不再分发，使用明确许可字体；不将字体改名来伪装成原字体。实际发行字体逐文件来源和哈希见 `docs/APPROVED-FONTS.json`，本轮整改记录见 `docs/OPEN-SOURCE-REMEDIATION.md`。

发布 APK 时应同时提供匹配的完整对应源码与构建材料。GitHub 自动生成的源码归档不包含被忽略的依赖源码与运行时，不能代替项目的完整源码交付包。
