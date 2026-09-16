# 1.0 发布与签名

应用 ID `org.folio.score`，版本 1.0.0 / code 5，Android API 26+。发布版 `debuggable=false`。

| 文件 | 用途 |
| --- | --- |
| `folio-1.0.0.apk` | 独立发行签名，供新安装 / 对外侧载发布，包含 OCR |
| `folio-1.0.0.aab` | 同一发行签名的 Android App Bundle，供后续商店提交流程使用 |
| `folio-1.0.0-upgrade.apk` | 延续 0.2.x 开发签名，供现有用户覆盖安装测试；同样为非调试 release 构建 |
| `folio-1.0.0-no-ocr.apk` / `.aab` | 移除 ML Kit OCR 的发行签名版本；仍包含本地眨眼 / 手势模型 |
| `folio-1.0.0-no-ocr-upgrade.apk` | 无 OCR 的旧版本覆盖升级包 |
| `folio-1.0.0-source.zip` | 开源准备源码，包含模型、许可与构建脚本，不含密钥、密码、SDK、缓存 |

**现有 0.2.x 使用者先安装 `-upgrade.apk`，无需卸载。** 发行签名和历史开发签名不同，正式签名包不能直接覆盖旧预览版。将来迁移到正式签名时，先在谱库导出完整备份，确认文件已保存，再卸载旧签名版本、安装正式版并恢复备份；外部目录授权需重新选择。不要因“签名不一致”直接卸载未备份的应用。

## 构建

```powershell
# 发行签名信息存放在工作区外，仅本人可读
./tools/build-release.ps1 -SigningFile "$env:USERPROFILE/.android/folio-release/signing.json"
./tools/build-release.ps1 -NoOcr -SigningFile "$env:USERPROFILE/.android/folio-release/signing.json"
# 旧签名升级包，仅适合延续本机原有 debug.keystore 的测试发行
./tools/build-release.ps1 -Upgrade
./tools/build-release.ps1 -NoOcr -Upgrade
python ./tools/package-source.py
```

也可由 CI 注入 `FOLIO_KEYSTORE`、`FOLIO_STORE_PASSWORD`、`FOLIO_KEY_ALIAS`、`FOLIO_KEY_PASSWORD` 环境变量，再执行 `assembleRelease bundleRelease`。不配置签名的源码构建默认得到未签名发布包；开发调试使用 `tools/build-local.ps1`。

本次新生成的发行密钥与私有构建配置位于开发机当前用户的 `.android/folio-release/`。**维护者应单独安全备份整个目录；不要提交 Git、不要加入源码 ZIP，也不要公开密码。** 丢失发行密钥会影响以后同应用 ID 的正常升级。源码包只包含读取配置的脚本，不包含这台开发机的任何签名秘密。

模型固定版本和 SHA-256 在 `app/src/main/assets/models/provenance.json`；APK / AAB / ZIP 校验值在 `dist/SHA256SUMS.txt`。

## 发布范围

已准备本地可安装发布包与商店上传格式，不代表已通过商店审核。当前免手翻页的实体琴连接与真实用户相机准确率需要实机验收，设置中标明相机功能为实验功能并默认关闭。用户要求的全面实操反馈由用户后续提供。
