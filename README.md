# AutoLedger

一款**隐私优先、纯本地加密、无无障碍权限**的 Android 自动记账应用，专为微信、支付宝等日常支付通知与多渠道对账打造，融合 HyperOS 亚克力毛玻璃美学与小米超级岛（灵动岛）快捷改分类体验。

---

## 核心特性

- **零无障碍风险**：不申请无障碍权限（规避微信/支付宝风控），通过系统「通知使用权」在本地读取支付提醒自动入账。
- **纯本地加密存储**：所有账单通过 SQLCipher 加密存储于本机沙箱，无自有服务器、不上传用户财务数据。
- **通知栏 & 小米超级岛一键选类**：自动记账后，下拉通知或小米超级岛即可一键切换分类；点击卡片直达首页并展开该笔交易的用途选择面板。
- **多源对账与去重融合**：支持微信 / 支付宝官方 CSV 账单导入、分享支付截图离线 OCR（ML Kit）、可选银行动账短信补录与进阶 IMAP 邮箱对账。
- **HyperOS 毛玻璃个性化**：出厂内置薄荷青绿 + 亚克力毛玻璃 + 精选壁纸预设，并支持自由更换相册壁纸、调节通透度/模糊度/高光描边、悬浮胶囊底栏与图标风格；所有外观偏好可随端到端加密备份一并换机迁移。

---

## 系统兼容性

| 项目 | 要求 |
| :--- | :--- |
| **最低系统 (`minSdk`)** | Android 8.0（API 26） |
| **目标 / 编译 SDK** | Android 15（API 35） |
| **实测兼容上限** | Android 17（API 37 / Xiaomi HyperOS 4） |
| **特色适配** | 小米 / Redmi / POCO 超级岛（HyperOS 2/3/4），其他机型自动降级为标准通知快捷操作或 Android 16+ 实时更新胶囊 |

---

## 权限透明说明

| 权限 / 功能 | 是否必选 | 用途说明 |
| :--- | :---: | :--- |
| **通知使用权** | **必选** | 仅本地读取微信、支付宝支付通知用于自动记账，绝不上传 |
| **忽略电池优化** | **必选** | 防止系统息屏清理后台导致通知监听断连漏记 |
| **前台常驻保活** | 推荐 | 降低后台查杀风险，状态栏显示低调可折叠通知 |
| **银行动账短信** | 可选 | 仅用于补录未走微信/支付宝的银行卡直接刷卡短信 |
| **悬浮确认窗** | 可选 | 仅用于在应用外弹出轻量确认气泡 |
| **IMAP 邮箱对账** | 进阶 · 非必须 | 定时拉取银行电子账单邮件；涉及授权码，请自行评估并使用应用专用授权码 + 发件人白名单 |
| **WebDAV / 本地备份** | 换机推荐 · 非必须 | 本机 AES-GCM 端到端加密，云端仅存密文 |

---

## 双版本共存与本地构建

本项目通过 Gradle `productFlavors` 区分自用版与对外发布版，可在同一台手机上**完全共存、数据隔离**：

- **对外发布版 (`publicRelease`)**：包名 `com.autoledger.release`，应用名 `AutoLedger`
- **自用开发版 (`personal`)**：包名 `com.autoledger.app`，应用名 `AutoLedger 自用`

### 本地编译步骤

1. （可选）如需使用正式 Release 密钥签名，复制 `keystore.properties.example` 为 `keystore.properties` 并填入你的密钥信息（`keystore.properties` 已加入 `.gitignore`，不会入库）。
2. 执行构建命令：

```bash
# 运行核心模块单元测试
./gradlew :core:rules:test :feature:capture:testDebugUnitTest :feature:reconcile:testDebugUnitTest :feature:ui:testDebugUnitTest

# 打包对外发布版 Release APK
./gradlew :app:assemblePublicReleaseRelease

# 打包自用版 Release APK
./gradlew :app:assemblePersonalRelease
```

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
