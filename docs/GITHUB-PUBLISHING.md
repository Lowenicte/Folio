# GitHub 首次发布

目标仓库：<https://github.com/Lowenicte/Folio>。

此文记录首次提交与发行步骤。上传代码和发布安装包是两个步骤；在完成远端验证前，不把本地测试结果描述为 GitHub Actions 已通过。

## 提交仓库

1. 使用已清理的独立仓库，检查 `git rev-parse --show-toplevel`，确保不在包含其他项目的父工作区。
2. 核对 `git remote -v` 指向 `https://github.com/Lowenicte/Folio.git`。提交身份使用维护者自己的 Git 配置；需要隐藏邮箱时可使用 GitHub 提供的 noreply 邮箱。
3. 查看暂存内容，确认没有签名私钥、用户乐谱、诊断记录、构建输入原包和本机配置。保留许可、来源、校验清单和构建脚本。
4. 完成首次提交；本地准备分支为 `codex/open-source`，可以将其推送为远端 `main`：

```sh
git diff --cached --stat
git diff --cached --check -- README.md docs/GITHUB-PUBLISHING.md .gitattributes
git commit -m "Prepare Folio 1.5 open-source release"
git push -u origin HEAD:main
```

首次推送前先用 `git ls-remote origin` 检查远端是否仍为空。若已有 README 或其他提交，先获取并检查远端历史，再决定合并方式，不要直接强制覆盖。账户认证使用 GitHub CLI、Git Credential Manager 或 SSH，令牌不写入仓库或文档。

## 验证与完善首页

- 确认仓库可见性符合公开发行意图，默认分支为 `main`。
- 等待 Android 工作流的 `withOcr=true/false` 两项完成，检查构建、单元测试、Lint 与资源扫描；发现云端环境差异时修复后重新运行。
- 查看 GitHub 上的中文 README，检查表格、章节跳转和本地文档链接。
- README 使用通用 Releases 链接，暂未发行时不会假装已有可下载的安装包。可按需添加仓库描述、Android / sheet-music / midi 等主题。

## 发布 1.5 安装包

在与 APK 对应的代码提交上创建 `v1.5` 标签和 Release。上传以下本轮清理后的附件，不使用旧交付包：

- `folio-1.5-open-source.apk`
- `folio-1.5-open-source-source.zip`
- `SHA256SUMS.txt`

完整源码附件包含 Git 仓库忽略的大体积对应源码与运行组件，不能只依赖 GitHub 自动生成的 Source code ZIP。若提交前修改了代码或构建资源，应重新构建、验证和打包；仅修改文档时也应同步源码附件并重新生成校验值，使该附件与发行提交一致。

发布说明写明 1.5 / build 20、安装方式、主要功能，以及 64 位 / 4 KiB 页的本机识谱限制、相机识别与设备测试边界。当前 CI 生成 Debug 测试包，不能将它当成兼容既有安装签名的正式 APK；发行签名仍由维护者管理。

公开后可开启 Issues 接收反馈。每次发行继续保留许可文件、对应源码和校验值，详见 [许可范围](../LICENSE-SCOPE.md) 与 [对应源码索引](CORRESPONDING-SOURCE.md)。
