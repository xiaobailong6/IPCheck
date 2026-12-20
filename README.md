# IPCheck for Android

IPCheck 是 One IP 的 Android 客户端外壳，使用 Kotlin、Jetpack Compose 和 WebView。原站的网络/IP 检测工具保留在内嵌页面中，原生层提供深色渐变、悬浮玻璃风格导航，以及常见广告网络请求拦截。

## 本地构建

需要 JDK 17、Android SDK Platform 35 和 Gradle 8.9。

```powershell
gradle assembleDebug
```

Debug APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。

## GitHub Actions

推送到 `main` / `master` 或创建 Pull Request 会构建并上传 Debug APK 工件。推送 `v*` 标签会额外构建已签名 Release APK。添加以下仓库 Secrets 后即可启用发布签名：

- `ANDROID_KEYSTORE_BASE64`：固定签名 keystore 文件的 Base64 内容
- `ANDROID_KEYSTORE_PASSWORD`：keystore 密码
- `ANDROID_KEY_ALIAS`：签名 key alias
- `ANDROID_KEY_PASSWORD`：签名 key 密码

签名文件放在本机 `keystore/ipcheck-release.jks`，已通过 `.gitignore` 排除。

## 功能与限制

WebView 加载 `https://ip.huzhihui.com/`，保留原站工具更新。悬浮导航尝试匹配页面中的对应入口文本。广告拦截覆盖常见 Google 广告域名和广告 iframe，站点自身展示方式改变时可能需要调整过滤规则。需要网络连接才能访问原站和执行在线检测。

本应用复用 One IP 公开站点，原项目许可证为 AGPL-3.0。后续如复制或修改上游代码，应保留并遵循其许可证要求。
The floating navigation opens the upstream routes directly: `/`, `/ping`, `/browser/environment` and `/status`. Other tools remain reachable from the site's own tool links.
