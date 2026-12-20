# IPCheck for Android

IPCheck 是 One IP 的原生 Android 客户端，采用 Kotlin、Jetpack Compose 与 Material 3。应用不嵌入原站网页，当前原生页面覆盖当前/指定 IP 查询、WHOIS、网络延迟与测速、服务状态；界面使用深色渐变和悬浮玻璃风格底部导航，不包含广告。

## GitHub Actions 编译

本机无需安装 Android Studio 或 Android SDK。推送到 `main` / `master` 或创建 Pull Request 后，GitHub Actions 会在 Ubuntu runner 上构建 Debug APK，并上传为 `IPCheck-debug` 工件。打开对应 workflow run，在 Artifacts 下载 APK。

推送 `v*` 标签会额外构建固定签名的 Release APK。为避免把发布密钥提交到仓库，请在 GitHub 仓库 Settings → Secrets and variables → Actions 配置：

- `ANDROID_KEYSTORE_BASE64`：本机 `keystore/ipcheck-release.jks` 的 Base64 内容
- `ANDROID_KEYSTORE_PASSWORD`：keystore 密码
- `ANDROID_KEY_ALIAS`：key alias
- `ANDROID_KEY_PASSWORD`：key 密码

签名文件由 Actions 临时解码到 runner，不写入 Git；`.gitignore` 已排除 JKS/P12 文件。缺少签名 Secrets 时，标签构建会失败提示，不会生成假签名 Release。

## 原生功能与平台差异

- 当前出口 IP、归属地及风险信息，指定 IP 查询
- WHOIS / RDAP 注册信息
- HTTPS 连通与延迟、下载/上传测速
- One IP 全球 Ping 测点查询（启动测量需要原站 Turnstile 验证，原生验证界面尚未接入）
- Cloudflare、Supabase、Claude、OpenAI、GitHub 等公开服务状态
- 深色渐变、半透明卡片和悬浮底部导航

DNS/WebRTC 泄漏、浏览器指纹与环境一致性依赖浏览器 API，不能在 Android 原生应用中直接等价复刻；后续会提供适用于 Android 的网络信息检测，并对不适用项说明限制。网络检查可能将目标 IP/域名发送给 One IP 或被测服务；测速会产生流量。

## 上游与许可

功能/API 参考 [One IP](https://github.com/zhihui-hu/one-ip)，上游为 AGPL-3.0。应用调用其公开 API，后续若复制或修改上游代码，需按许可证保留声明并履行相应义务。
