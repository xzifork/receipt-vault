# Receipt Vault

一个完全离线的 Android 收据保险箱：扫描或导入收据照片，图片只保存在手机本地（App 私有目录，不进相册），之后会在设备上做文字识别，自动提取商家、日期和总金额，支持搜索和 ZIP 备份。

- 不联网（App 不申请网络权限），没有账号，没有云同步
- 最低支持 Android 8.0（API 26）
- 当前进度见 [CLAUDE.md](CLAUDE.md) 里的「路线图」

## 下载安装测试版 APK

每次提交代码后，GitHub Actions 都会自动构建一个调试版 APK：

1. 在手机浏览器登录 GitHub，打开本仓库的 **Actions** 页面
2. 点进最新一条绿色 ✅ 的 **Android CI** 运行记录
3. 滑到底部 **Artifacts**，点 `ReceiptVault-debug-runN-xxxxxxx.apk` 下载（是 APK 本身，不是压缩包）
4. 打开下载的文件安装；第一次需要允许浏览器“安装未知应用”
5. 以后的新版本可以直接覆盖安装，数据会保留（所有测试版使用同一个调试签名）

同一页面的 `screenshots-…` 是自动截图测试生成的界面截图（zip），可以不装 App 先看界面。

> Artifacts 保留 30 天。

## 开发

```bash
./gradlew assembleDebug testDebugUnitTest
```

开发规则、架构约束与路线图都在 [CLAUDE.md](CLAUDE.md)。
