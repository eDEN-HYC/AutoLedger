# Changelog

All notable changes to **AutoLedger** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-10

### Added
- **新用户引导体系**：新增 3 步 HyperOS 毛玻璃风格首次启动欢迎卡片，以及首次进入「账单 / 预授权 / 个性化 / 设置」板块时的轻量速览弹窗；支持在「设置」底部随时重温引导。
- **权限透明说明与分步指引**：为所有权限与配置标注「必选 / 可选 / 进阶·非必须」标签、用途说明与点击「？」即可查看的精简分步毛玻璃指引弹窗。
- **IMAP 邮箱对账安全提示与默认折叠**：明确提示非必须属性、配置门槛与凭据风险，引导使用应用专用授权码与发件人白名单。
- **双包名共存架构**：引入 `publicRelease`（`com.autoledger.release`）与 `personal`（`com.autoledger.app`）双 Flavor，支持在同一台设备并存互不干扰。
- **出厂个性化默认预设与备份整合**：内置薄荷青绿 + 亚克力毛玻璃（46% 通透、6dp 模糊、100% 高光描边）+ 默认壁纸预设（可随时自由更改），并将外观配置升级纳入 `schemaVersion = 2` 端到端加密换机备份。
- **标准 GitHub 仓库与发布规范**：新增 MIT `LICENSE`、`README.md`、`CHANGELOG.md`、`.gitignore`、`keystore.properties.example` 及 `docs/RELEASE_NOTES_v1.0.0.md`。

### Changed
- **精简底部导航**：取消对外发布版底栏中的「调试」Tab，精简为 4 个核心板块（`账单`、`预授权`、`个性化`、`设置`）。
- **通知与小米超级岛体验**：优化小米超级岛下拉 2 按钮布局（高频一键分类 + `选分类` 毛玻璃浮层），点击卡片直达首页对应交易用途详情。

### Fixed
- 修复「趣智校园」等第三方商户充值被误判为内部转账的问题，并新增历史误判自动修复。
- 新增支付宝「免密/自动扣款支付」带积分尾缀的通知识别模板。
- 修复设置页「采集权限体检」圆环文字垂直偏移与主题色不统一问题。

## [0.1.0-alpha] - 2026-12-10

### Added
- 初始多模块 Clean Architecture 架构（`:app`、`:core:model`、`:core:database`、`:core:rules`、`:feature:capture`、`:feature:reconcile`、`:feature:ui`）。
- 通知监听自动记账、SQLCipher 加密数据库、CSV 账单导入、离线截图 OCR、WebDAV/SAF 端到端加密备份、HyperOS 毛玻璃个性化主题与小米超级岛双协议适配。
