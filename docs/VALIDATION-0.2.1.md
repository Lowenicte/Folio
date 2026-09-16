# 0.2.1 验证记录

2026-09-14。专用 Android 15 / API 35 x86_64 模拟器；未在用户的实体设备上运行测试。

## 最终构建与测试

| 项目 | 结果 |
| --- | --- |
| OCR APK | 79,527,946 字节；7 项 JVM 测试通过；Android Lint 0 errors、36 warnings |
| 无 OCR APK | 35,420,616 字节；7 项 JVM 测试通过；Android Lint 0 errors、36 warnings |
| OCR 平板集成测试 | `OK (11 tests)`，28.725 秒 |
| 无 OCR 平板集成测试 | `OK (11 tests)`，25.259 秒 |
| OCR 手机尺寸新增回归 | `OK (3 tests)`，6.823 秒；1080×2400 / 420 dpi |
| 安装包检查 | 两包通过 v2 签名验证、ZIP 完整性、`zipalign -c -P 16 4`；包名 `org.folio.score`、versionCode 3、minSdk 26 |

两个包的签名证书与交付过的 0.2.0 一致。无 OCR 包没有 ML Kit 资产，两个包均有 6 个原始 PCM 样本。Lint 警告主要是字符串国际化、依赖与控件建议，另有绘制分配和 RTL 等提示，没有关闭错误检查。本次数据库结构和目录文件操作实现没有改变，SAF 与 0.1→0.2 的历史验证见 [0.2 记录](VALIDATION-0.2.md)。

## 新增的关键回归

1. 生成 12 页不同颜色的真实 PDF，预加载完成后，在同一主线程调用中翻上半页、下半页并检查像素；不等待后台回调来掩盖缓存未命中。
2. 人为阻塞实际渲染工作线程，连续请求两处未缓存页面。立即及超过提示延迟后检查旧帧仍在，解除阻塞后核对最终页；再核对向后混合半页。
3. 检查窗口最多保留 5 页、位图总字节数符合像素预算。继续运行原有批注持久化、混合页面笔迹归属、导出与备份测试。
4. 目录浏览使用 120 个同级目录及下一级夹具：实际滚动到最后一项、搜索过滤、进入两级并选择；确认 RecyclerView 没有创建全部 120 行视图。
5. 切到单列列表后关闭并重开 Activity，核对展示偏好保留。
6. 对增益函数遍历正负 PCM 范围，检查单调性、对称性和峰值安全；对 6 个实际播放数组核对 RMS 增幅在 30%–50%，没有溢出。音频传输原有独立节拍、伴奏启停和时钟测试继续通过。

## 视觉检查

检查 2560×1600 平板和 1080×2400 手机上的紧凑首页、目录窗口、展示菜单、列表换行与边距。目录搜索实际调出 Android 软键盘，确认窗口上移后搜索结果与底部操作按钮仍可见；目录少时窗口缩短。没有用静态设计稿代替运行界面，截图位于 `screenshots/*-v021.png`。

未宣称所有 PDF 或设备都能零等待：首次打开、窗口外跳转和复杂文件仍需渲染；实机扬声器响度、触控笔以及大型个人谱库长时间运行仍需实际设备检验。冷加载期间保留上一帧，暂停画布书写，避免笔迹写错源页。

## 复现

仅使用专用空白模拟器：原有 `DeviceTest` 的收尾会清理非体验谱数据。

```sh
./gradlew :app:clean :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm clear org.folio.score
adb shell am instrument -w -e class org.folio.score.DeviceTest,org.folio.score.IterationTest org.folio.score.test/androidx.test.runner.AndroidJUnitRunner
```

无 OCR 构建加 `-PwithOcr=false`。`IterationTest` 的展示持久化用例在 `DeviceTest` 提供的体验谱库之后运行。测试源、更新记录、第三方许可和可复现采样转换工具均包含在源码包中。
