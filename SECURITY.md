# Security & Privacy Policy

## 隐私架构声明

AutoLedger 从设计之初即坚持**本地优先（Local-First）与零服务器**：

1. **无自有云端服务器**：应用不包含任何埋点 SDK、统计 SDK 或云端同步服务器。
2. **本地加密数据库**：所有账单数据通过 SQLCipher 加密存储于本机应用沙箱，数据库密钥受 Android KeyStore 保护。
3. **无无障碍权限**：不申请 `AccessibilityService`，避免触发微信/支付宝等支付应用的风控机制。
4. **可选联网功能的最小化原则**：
   - **IMAP 邮箱对账**（默认关闭，非必须）：仅在用户主动配置后直连用户指定的 IMAP 服务器；强烈建议仅使用「应用专用授权码」并配置「发件人白名单」。
   - **WebDAV 加密备份**（默认关闭，非必须）：所有备份数据在离开设备前均经用户口令在本机 AES-GCM 加密，云端仅保存密文。

## 安全漏洞反馈

如果你发现了潜在的加密、凭据存储或权限越权问题，请勿直接在公开 Issue 中披露利用细节，请通过 GitHub Security Advisories（Private vulnerability reporting）私密提交，我们会优先响应处理。
