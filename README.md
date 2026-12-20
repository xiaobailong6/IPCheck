# IPCheck for Android

IPCheck 使用 Kotlin、Jetpack Compose 和 Material 3 实现 [One IP](https://github.com/zhihui-hu/one-ip) 的移动端网络诊断工具，支持 Android 8.0（API 26）及以上。界面由 App 原生绘制，没有 WebView、远程网页容器或广告位。需要联网的功能仍依赖 One IP 的公开接口和各检测服务。

底部悬浮栏包含概览、网络、浏览器、AI、状态五个入口。顶部可搜索 IPv4 或 IPv6，切换地址遮罩、中英文和明暗主题。各页面功能、与网页的差异及验收方法见 [PARITY.md](PARITY.md)。

## 在 GitHub Actions 编译

- 推送到 `main`、`master`，创建拉取请求，或手动运行 `Android build`，会先检查内置目录，再运行 `:app:testDebugUnitTest` 和 `:app:assembleDebug`。Debug 工件名为 `IPCheck-debug`。
- 推送 `v*` 标签时，还会构建 `IPCheck-release` 并用 `apksigner verify` 校验 APK 签名。Debug 使用调试证书，Release 使用仓库配置的发布证书。两者签名不同，不能直接互相覆盖安装。
- 编译使用 JDK 17、Gradle 8.9、Android SDK 35、Build Tools 35.0.0。模块使用 `com.linshipro.ipcheck`，当前版本为 1.1.0（2）。工作流见 [android.yml](.github/workflows/android.yml)。
- 在 GitHub 的 Actions 页面打开对应运行记录，成功后从 Artifacts 下载并解压 APK。构建前需一并提交 `app/src/main/assets/`、`app/src/main/res/drawable/`、`app/src/test/` 和 `scripts/check_catalog.py` 等新增文件。

### 固定发布签名

在仓库 Settings → Secrets and variables → Actions 下配置以下四个 Secrets。

| 名称 | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 本机 `keystore/ipcheck-release.jks` 的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | 密钥库密码 |
| `ANDROID_KEY_ALIAS` | 发布密钥别名 |
| `ANDROID_KEY_PASSWORD` | 发布密钥密码 |

工作流只在发布标签构建中将签名文件解码到 runner 的临时目录。缺少任一项将阻止 Release 发布。后续升级需沿用同一证书。请勿提交 JKS、密码、Base64 文本或构建日志。

## 数据、流量与平台差异

- 首页自动请求国内和外部出口、地理信息、AI 站点、连通性、分流与服务状态。可见站点图标通过 DuckDuckGo 或 One IP 获取。正在访问的服务可看到该请求的出口地址。
- IP、WHOIS 等查询会把输入提交给 One IP。IP 详情页中的场景测试从当前 Android 设备发起。地址遮罩只改变屏幕显示。偏好和每个 AI 平台最近 20 条出口变更保存在设备上，历史可以分别清空。
- DNS 测试会访问 Surfshark、Fastly 和 BrowserLeaks。WebRTC 页比较系统接口、HTTP 出口和 STUN 映射。Android 的权限、指纹和一致性检测仅描述当前应用可见的环境，无法反映其他浏览器的全部行为。
- 全球 Ping 由用户启动，直接调用 [Globalping](https://globalping.io/docs/api.globalping.io)。目标与结果可能公开，只测自己有权检测的公网地址。服务端可能限流，测点也可能不足。停止只取消本地等待和后续轮询。没有向原站提交未经 Turnstile 验证的测量请求。
- Cloudflare 测速需主动启动，单轮数据负载最多约下载 200 MB 和上传 100 MB，另有协议开销。按流量计费时请留意用量。
- 本应用仅声明网络访问及读取网络状态权限。站点返回响应不能证明账户登录、服务授权、媒体播放可用或不存在网络泄漏。

## 来源与许可

本次移植参考 [One IP 源码快照](https://github.com/zhihui-hu/one-ip/tree/bc4dec82db1615393311c28a1427788631fcb80f)，遵循随附的 [AGPL-3.0 许可证](LICENSE)。应用将上游站点目录、服务分类、图标路径、探测逻辑和页面结构适配为 Android 资源及 Kotlin 实现。主要改动包括移除广告、采用悬浮导航、改用 Android 诊断信号和独立的全球测量接口。

`land.txt` 由 [Natural Earth 1:110m Land](https://www.naturalearthdata.com/downloads/110m-physical-vectors/110m-land/) 公共领域数据简化、量化得到，供本地定位示意图使用。站点名称和图标归各自权利人所有。
