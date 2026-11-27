# CLAUDE.md — Receipt Vault 长期规则

> 每一轮会话开始先读完本文件。用户是纯 vibe coding：不写代码、不读代码，只在手机上验收。
> **质量由你负责**：自己写测试、自己跑、自己看截图，确认无误再交付。

## 项目一句话

Android 原生、完全离线（local-first）的收据保险箱：扫描/导入收据图片，存在本机，设备端 OCR，规则提取商家/日期/金额，可搜索、可导出备份。主要自用，以后可能开源（暂不加许可证）。

## 产品范围（只做这些，不要擅自扩展）

- **V0**：ML Kit Document Scanner 扫描（支持多页）、相册导入、图片存 App 私有目录、收据列表（按交易日期排序）、详情、删除、备注、ZIP 导出/恢复（SAF）
- **V1**：ML Kit Text Recognition 设备端 OCR（后台 WorkManager 执行）、按坐标重建行（左文字右金额）、规则提取商家/日期/总金额、手动修正、重新 OCR、FTS 全文搜索
- **明确不做**：商品条目结构化、商品名解析、分账、记账、账号、云同步、LLM

想加范围外的东西：先问用户，不要自己加。

## 硬性约束（违反即视为 bug）

1. **完全离线**：不申请 `INTERNET`（也不申请 `ACCESS_NETWORK_STATE`）。引入任何新库后都要确认合并清单里没有网络权限。
   - 守护：`ManifestPermissionsTest`（Robolectric 读合并清单）+ CI 里用 `aapt2 dump permissions` 检查最终 APK。
   - ML Kit 必须用**捆绑模型**版本（如 `com.google.mlkit:text-recognition`，不是 `play-services-mlkit-*` 动态下载版）；Document Scanner 只有 Play 服务版，接入时确认它不往我们的清单里加网络权限，加了就用 `tools:node="remove"` 去掉并验证功能仍正常。
2. **图片只存 `filesDir`**，绝不写入 MediaStore / 相册 / 外部存储。
3. **先保存原图再识别**：OCR 或提取失败都不能影响收据保存；失败只记录状态，可重试。
4. **区分拍摄时间（captured_at）与交易日期（transaction_date）**。列表按交易日期排序（没有交易日期时用拍摄时间兜底）。
5. **提取结果与用户手动修正分开存**（例如 `extracted_total` 与 `manual_total`），显示时**手动值优先**；重新 OCR 只覆盖提取值，永远不动手动值。
6. **删除收据时同时删除对应图片文件**（以及缩略图等派生文件）。
7. 不做云备份：`allowBackup=false`，`data_extraction_rules.xml` 排除全部数据。备份只走 App 内 ZIP 导出。

## 架构

```
Compose UI → ViewModel → Repository → Room / 文件
```

- 单模块 `:app`，包名 `com.receiptvault.app`。
- **不用 Hilt/Dagger**：手动注入。长生命周期对象（数据库、Repository、文件存储）放在 `AppContainer`，由 `ReceiptVaultApp` 创建；ViewModel 用 `ViewModelProvider.Factory` 从 container 取依赖。
- Composable 尽量无状态（状态 + 回调参数），便于截图测试。
- 保持简单：不要为“以后可能”加接口层、UseCase 层、多模块。
- 目录约定：`ui/<feature>/` 放界面与 ViewModel，`data/` 放 Room 与 Repository，`ocr/`、`extract/` 放识别与提取的纯逻辑（尽量写成纯 Kotlin 函数，方便 JUnit 测试）。

## 技术栈与版本

所有版本统一在 `gradle/libs.versions.toml`，只用稳定版（不用 alpha/beta/rc）。当前：

| 组件 | 版本 |
|---|---|
| Gradle | 9.9.2 |
| AGP | 9.5.3（内置 Kotlin 支持，**不要**再加 `org.jetbrains.kotlin.android` 插件） |
| Kotlin / Compose 编译器插件 | 2.4.20 |
| Compose BOM | 2026.11.01（Material 3） |
| compileSdk | 37.2（`release(37) { minorApiLevel = 2 }`，Compose 1.13 要求 ≥ 37.1） |
| targetSdk / minSdk | 37 / 26 |
| JDK | 21（Java/Kotlin 字节码目标 17） |
| 测试 | JUnit 4、Robolectric 4.18.1、Roborazzi 1.79.0 |

- 主题用固定品牌色（不用动态取色），默认跟随系统深色模式。
- 调试签名：`app/debug.keystore` 已提交（公开、仅调试用），保证每次 CI 的 APK 签名一致，手机可直接覆盖安装。不要删除或重新生成它。

## 每次改动的必过检查

```bash
./gradlew assembleDebug testDebugUnitTest
```

- 业务逻辑：JUnit + Robolectric 测试。
- 界面：Roborazzi 截图测试（`gradle.properties` 里 `roborazzi.test.record=true`，所以上面的命令会顺便生成截图到 `app/build/outputs/roborazzi/`）。**生成后用 Read 工具逐张查看**，确认没有错乱、遮挡、截断、深色模式下看不清等问题。新界面至少要有浅色 + 深色两张截图。
- 提取规则（⑥）必须有基于真实 OCR 文本样本的回归测试，样本放 `app/src/test/resources/receipts/`（用户会陆续提供）。修改规则后所有样本都要继续通过。
- 测试示范：`HomeScreenScreenshotTest`（截图）、`HomeScreenTest`（交互）、`ManifestPermissionsTest`（权限守护）。
- Compose 测试用 `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule`（旧版已弃用）。

## 云端开发环境备忘

- Android SDK 不在镜像里，需要自己装到 `/opt/android-sdk`（需要能访问 `dl.google.com`）：
  ```bash
  export ANDROID_HOME=/opt/android-sdk
  mkdir -p $ANDROID_HOME/cmdline-tools && cd /tmp
  curl -sSLo clt.zip https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
  unzip -qo clt.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest
  $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;37.0.0"
  echo "sdk.dir=/opt/android-sdk" > local.properties   # 回到仓库根目录执行
  ```
- 访问 Maven Central 偶尔被代理限流（HTTP 429），遇到时加 `--max-workers=2` 重试。
- 装不了 SDK 时，以 GitHub Actions 结果为准，并确认 CI 是绿的。

## 交付流程

1. 在指定的开发分支上提交，推送后确认 GitHub Actions 是绿的（红了就修到绿）。
2. 每轮结束开 PR，**PR 描述用中文**，包含：改了什么、我在手机上该怎么验收（一步一步、可操作）。
3. CI 产物：`ReceiptVault-debug-runN-<sha>.apk`（未压缩，手机可直接下载安装）、`screenshots-runN-<sha>`（截图 zip）。
4. 完成路线图某一步后，在下面打勾，并更新本文件中受影响的规则。

## 路线图与验收标准

- [x] **① 骨架**
  - 工程能构建；首页顶部标题 “Receipts”，中间 “还没有收据”，右下角“扫描”按钮点击弹出 Toast
  - 跟随系统深色模式；不申请任何网络权限
  - CI 在 push/PR 时构建 + 测试 + 截图，并上传 APK 与截图
- [ ] **② 扫描 + 保存**
  - 点“扫描”打开 ML Kit 文档扫描，支持多页；完成后收据出现在首页列表
  - 图片保存在 `filesDir`，相册里看不到；记录拍摄时间
  - 杀掉 App 重开，收据仍在（Room 持久化）
  - 取消扫描不产生空收据
- [ ] **③ 详情 / 删除 / 备注 / 相册导入**
  - 点列表项进入详情，可左右翻看多页原图、缩放
  - 可添加/修改备注，返回后列表能看到备注
  - 删除需确认；删除后列表消失，对应图片文件也被删除（测试验证文件不存在）
  - 可从相册选一张或多张图片导入为一张收据（复制到 `filesDir`，不依赖原图）
- [ ] **④ ZIP 导出 / 恢复（SAF）**
  - 设置里“导出”：通过系统文件选择器保存一个 ZIP（含数据 JSON + 全部图片）
  - “恢复”：选择 ZIP 后数据和图片完整恢复；重复恢复不产生重复收据
  - 损坏或非本 App 的 ZIP 给出友好提示，不破坏现有数据
- [ ] **⑤ 后台 OCR + 行重建**
  - 保存后由 WorkManager 在后台执行设备端 OCR，不阻塞界面，飞行模式下也能识别
  - 按坐标把文字块重建成行（左侧文字、右侧金额在同一行）
  - 详情页可查看识别出的文本；OCR 失败显示状态并可“重新识别”
- [ ] **⑥ 商家 / 日期 / 总金额提取**
  - 规则提取商家、交易日期、总金额，列表和详情显示
  - 可手动修正；手动值优先，重新 OCR 不覆盖手动值
  - 列表按交易日期排序
  - 真实 OCR 样本回归测试（`app/src/test/resources/receipts/`）全部通过
- [ ] **⑦ FTS 全文搜索**
  - 首页搜索框，按 OCR 文本、商家、备注全文搜索，结果即时更新
  - 中文与英文关键词都能搜到
