# PhotoPorter

[English](#english) · [中文](#中文)

## English

Fast photo transfer between your own devices — Android, iOS and macOS clients that discover each other on the local network and move photos directly, device to device.

### Run / build

```bash
# Android (JDK 17)
cd android && ./gradlew testPlayDebugUnitTest assemblePlayDebug

# iOS / macOS (Xcode + XcodeGen)
cd ios && xcodegen generate && open PhoneXfer.xcodeproj
cd mac && xcodegen generate && open PhotoPorterMac.xcodeproj
```

Set your own Apple `DEVELOPMENT_TEAM` in `ios/project.yml` / `mac/project.yml`
(placeholders in this snapshot) and your own App Store Connect API key
environment variables (`ASC_API_KEY_ID`, `ASC_API_KEY_ISSUER_ID`,
`ASC_API_KEY_PATH`) if you use the release scripts.

Store listing texts and screenshots under `fastlane/` and `docs/store/` are JoshLabs marketing material (see Trademark).

### License & trademark

Code is open source under the [MIT License](LICENSE) © 2026 JoshLabs.
The names “PhotoPorter” and “JoshLabs”, and the app icons / store artwork,
are trademarks / brand assets of JoshLabs and are **not** licensed under MIT —
forks must use their own name and artwork. Content/data you process with this
software remains its owners'.

## 中文

在自己的设备之间快速传照片——Android / iOS / macOS 客户端在局域网内互相发现，照片设备对设备直传。

### 运行 / 构建

```bash
# Android（JDK 17）
cd android && ./gradlew testPlayDebugUnitTest assemblePlayDebug

# iOS / macOS（Xcode + XcodeGen）
cd ios && xcodegen generate && open PhoneXfer.xcodeproj
cd mac && xcodegen generate && open PhotoPorterMac.xcodeproj
```

请在 `ios/project.yml` / `mac/project.yml` 填你自己的 Apple
`DEVELOPMENT_TEAM`（本快照为占位符）；如用发布脚本，还需自备 App Store
Connect API 密钥环境变量（`ASC_API_KEY_ID`、`ASC_API_KEY_ISSUER_ID`、
`ASC_API_KEY_PATH`）。

`fastlane/` 与 `docs/store/` 下的商店文案与截图是 JoshLabs 的宣传素材（见商标说明）。

### 许可证与商标

代码以 [MIT 许可证](LICENSE) 开源 © 2026 JoshLabs。
“PhotoPorter”与“JoshLabs”名称、应用图标与商店素材是 JoshLabs 的商标/品牌资产，
**不在** MIT 授权范围内——fork 请使用自己的名称与素材。
你用本软件处理的内容/数据版权仍归其权利人。

---

See also: [SECURITY.md](SECURITY.md) · [CONTRIBUTING.md](CONTRIBUTING.md)

---

**PhotoPorter 官网 / Official site: [https://joshlabs.app/photo-porter/](https://joshlabs.app/photo-porter/)** · Built by [JoshLabs](https://joshlabs.app)
