# GitHub 预发布（Pre-release）操作清单

当前独立仓库位于：`d:\Gemini general\AutoLedger-Repo`（已与开发工程区 `d:\Gemini general\auto-ledger` 完全隔离）。

---

## 一、本地密钥备份（极其重要）

- 正式 Release 签名密钥位于：`d:\Gemini general\auto-ledger-signing\autoledger-release.jks`
- 签名配置位于开发工程区：`d:\Gemini general\auto-ledger\keystore.properties`（已被 `.gitignore` 忽略，**绝不会入库**）
- **请务必将 `autoledger-release.jks` 与 `keystore.properties` 备份到你的私人加密盘/密码管理器**；一旦丢失，未来新版本将无法覆盖升级旧版。

---

## 二、创建 GitHub 仓库并推送代码

1. 在 GitHub 上新建一个空仓库（例如 `AutoLedger`，**不要勾选**自动生成 README / LICENSE / .gitignore）。
2. 在 PowerShell 中进入独立仓库并推送：

```powershell
Set-Location 'd:\Gemini general\AutoLedger-Repo'
git remote add origin https://github.com/<你的用户名>/AutoLedger.git
git push -u origin main
git push -u origin release/v1.0.0
```

---

## 三、发布 Pre-release（两种方式任选其一）

### 方式 A：手动上传已签名的本地预发布包（最快，推荐首次使用）
1. 在 GitHub 仓库右侧点击 **Releases → Draft a new release**。
2. Tag 填 `v1.0.0-rc.1`（或先推送 `git push origin v1.0.0` 直接选 `v1.0.0`），Target 选 `release/v1.0.0`。
3. Release 描述可直接复制 `docs/RELEASE_NOTES_v1.0.0.md`。
4. 上传附件（位于 `d:\Gemini general\AutoLedger-Repo\releases\v1.0.0\`）：
   - `AutoLedger-v1.0.0-publicRelease.apk`（已使用正式 Release 密钥签名）
   - `SHA256SUMS.txt`
5. 勾选底部的 **Set as a pre-release**，点击 **Publish release** 即可完成预发布！

### 方式 B：配置 GitHub Actions 自动构建与发布（适合后续持续迭代）
在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 中添加以下 4 个 Secret：
- `SIGNING_KEYSTORE_BASE64`：在 PowerShell 运行 `[Convert]::ToBase64String([IO.File]::ReadAllBytes('d:\Gemini general\auto-ledger-signing\autoledger-release.jks')) | Set-Clipboard` 即可复制
- `SIGNING_KEYSTORE_PASSWORD`：见本地 `keystore.properties` 中的 `storePassword`
- `SIGNING_KEY_ALIAS`：`autoledger`
- `SIGNING_KEY_PASSWORD`：见本地 `keystore.properties` 中的 `keyPassword`

配置完成后，以后只要在仓库里打标签并推送（如 `git tag -a v1.0.0-rc.1 -m "Pre-release v1.0.0-rc.1"; git push origin v1.0.0-rc.1`），`.github/workflows/release.yml` 就会自动跑单测、正式签名打包并创建带 `Pre-release` 标记的 GitHub Release。
