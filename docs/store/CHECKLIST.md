# PhotoPorter — 两端上架清单

## 已就绪（本仓库 / JoshLabs）

| 项 | 位置 |
|----|------|
| 产品页 | https://joshlabs.app/photo-porter/ |
| 隐私政策 | https://joshlabs.app/photo-porter/privacy/ |
| 安卓 APK 客户下载 | https://joshlabs.app/photo-porter/download/PhotoPorter-1.0.3.apk（sideload 完整版） |
| 应用图标 512 / 1024 | `docs/store/icon-512.png`, `icon-1024.png` |
| Play 宣传图 1024×500 | `docs/store/feature-graphic-1024x500.png` |
| 商店文案 EN/ZH | `docs/store/listing-en.md`, `listing-zh.md` |
| Data Safety 草稿 | `docs/store/data-safety.md` |
| 包名 / Bundle ID | `app.joshlabs.phonexfer` |
| 版本 | Android Play `1.0.3` (code 4) · sideload APK `1.0.3` · iOS `1.0.3` (build 3) · **Mac `1.0.3` (build 1, receive-only)** |
| 上传签名密钥 | `~/Documents/JoshLabs-keys/phonexfer-upload.jks`（不进 git） |

## 已就绪（本仓库 / JoshLabs）

| 项 | 位置 |
|----|------|
| 产品页 | https://joshlabs.app/photo-porter/ |
| 隐私政策 | https://joshlabs.app/photo-porter/privacy/ |
| 安卓 APK 客户下载 | https://joshlabs.app/photo-porter/download/PhotoPorter-1.0.3.apk（sideload 完整版） |
| 应用图标 512 / 1024 | `docs/store/icon-512.png`, `icon-1024.png` |
| Play 宣传图 1024×500 | `docs/store/feature-graphic-1024x500.png` |
| 商店文案 EN/ZH | `docs/store/listing-en.md`, `listing-zh.md` |
| Data Safety 草稿 | `docs/store/data-safety.md` |
| 包名 / Bundle ID | `app.joshlabs.phonexfer` |
| 版本 | Android Play `1.0.3` (code 4) · sideload APK `1.0.3` · iOS `1.0.3` (build 3) · **Mac `1.0.3` (build 1, receive-only)** |
| 上传签名密钥 | `~/Documents/JoshLabs-keys/phonexfer-upload.jks`（不进 git） |
| **Play AAB** | `android/app/build/outputs/bundle/playRelease/app-play-release.aab` |
| **Sideload APK** | `android/app/build/outputs/apk/sideload/release/app-sideload-release.apk` |
| **Release IPA** | `ios/build/export/PhoneXfer.ipa` |
| **一键上传脚本** | `scripts/release-stores.sh`（Play internal + ASC 上传） |
| **截图脚本** | `scripts/capture-store-screenshots.sh` → Play + ASC 目录 |
| **Play 截图** | 已 API 上传（发送 / 接收，EN+ZH） |
| Apple Bundle ID | 已在 Developer 注册 `app.joshlabs.phonexfer` |
| iOS App Store Profile | 已生成，manifest 在 `ios/.local-signing/manifest.json` |

## 还差两步（控制台里各建一次 App）

两端 **App 记录** 都还没建，API 也建不了（ASC 403 / Play「Package not found」）。你在浏览器登录后各点一次，回来跑脚本即可。

### A. Google Play（约 2 分钟）

1. https://play.google.com/console → **创建应用**
2. 名称：**PhotoPorter**（或 相册传送）；默认语言 English；应用 / 游戏选应用；免费
3. 包名填 **`app.joshlabs.phonexfer`**（必须与工程一致）
4. 声明勾选完 → 创建

然后本机：

```bash
cd "/Users/you/Desktop/APP/手机传输"
PLAY_TRACK=internal bash scripts/release-stores.sh
```

或只传 AAB：

```bash
fastlane supply run \
  --package_name app.joshlabs.phonexfer \
  --aab android/app/build/outputs/bundle/release/app-release.aab \
  --track internal --release_status completed \
  --json_key ../01AskBible/Aa/askbibleme-6e637caa2ceb.json \
  --skip_upload_metadata true --skip_upload_changelogs true \
  --skip_upload_images true --skip_upload_screenshots true
```

5. Console 里补：商店详情（粘 `listing-zh.md` / `listing-en.md`）、icon-512、feature-graphic、**真机截图 ≥2**、Data Safety（`data-safety.md`）、内容分级
6. Internal testing 通过后 → Production 提审

### B. App Store Connect（约 2 分钟）

1. https://appstoreconnect.apple.com/apps → **+** → 新建 App
2. 平台 iOS；名称 **PhotoPorter X**（`PhotoPorter` 已被占用）；语言 English (U.S.)；Bundle ID 选 **`app.joshlabs.phonexfer`**；SKU `phonexfer-2026`；Apple ID `6805702109`
3. 创建后本机上传 IPA：

```bash
xcrun altool --upload-app --type ios \
  --file ios/build/export/PhoneXfer.ipa \
  --apiKey 9HDA27WY8C \
  --apiIssuer a56f0624-e4a4-438d-be5d-92403dd9969b
```

4. ASC 里补：隐私 URL、App Privacy（`data-safety.md`）、**截图**、出口合规（仅豁免加密）、提审说明写清「iPhone 发送到安卓收箱」范围
5. TestFlight 处理完 → 提交审核

## Google Play（Console 细节）

- 隐私政策 URL：`https://joshlabs.app/photo-porter/privacy/`
- Data Safety 按 `data-safety.md` 勾选
- 内容分级、目标受众、新闻应用声明等按向导
- **注意**：`MANAGE_EXTERNAL_STORAGE` 属受限权限，审核可能要求说明或去掉自动删

## App Store（Console 细节）

- 隐私政策 URL 同上；隐私标签按 `data-safety.md`
- 截图：6.7" / 6.1" 等必填尺寸
- 出口合规：通常选「仅豁免加密」（HTTPS / 系统加密）
- iPhone **接收**若尚未完工，上架文案写清「发送到安卓收箱」范围

## Mac App Store（收箱机 · receive-only）

| 项 | 位置 |
|----|------|
| 工程 | `mac/` · Bundle ID `app.joshlabs.phonexfer.mac` |
| PKG | `mac/build/export/PhotoPorter.pkg` |
| 签名 | `scripts/mac/ensure-mac-distribution-signing.mjs` |
| 上传 | `bash scripts/release-mac.sh` |
| 落盘 | `~/Pictures/PhoneInbox/` · `~/Movies/PhoneInbox/` · `~/Downloads/PhoneInbox/` |

### 还差一步（Console 建一次 macOS App）

API 不能 CREATE app（403）。浏览器：

1. https://appstoreconnect.apple.com/apps → **+** → 新建 App
2. 平台 **macOS**；名称 **PhotoPorter**；Bundle ID **`app.joshlabs.phonexfer.mac`**；SKU `phonexfer-mac-2026`
3. 创建后本机：

```bash
cd "/Users/you/Desktop/APP/手机传输"
bash scripts/release-mac.sh
```

4. ASC 补：隐私 URL、Mac 截图（1280×800 等）、出口合规、说明写清「仅接收收箱」

## 不做 / 没有

- 不提供 IPA 客户直链（需签名设备列表或走 TestFlight / App Store）
- 密钥口令在本机 `android/keystore.properties`，勿提交、勿发聊天
