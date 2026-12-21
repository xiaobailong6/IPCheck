# IPCheck for Android

IPCheck 使用 Kotlin、Jetpack Compose 和 Material 3 实现 [One IP](https://github.com/zhihui-hu/one-ip) 的移动端网络诊断工具，支持 Android 8.0（API 26）及以上。界面由 App 原生绘制，没有 WebView、远程网页容器或广告位。需要联网的功能仍依赖 One IP 的公开接口和各检测服务。

底部悬浮栏包含概览、网络、浏览器、AI、状态五个入口。顶部可搜索 IPv4 或 IPv6，切换地址遮罩、中英文和明暗主题。卡片、弹窗、导航、查询与检测按钮共用液态玻璃风格：半透明渐变与细高光边缘，去除卡片外沿投影；这是一致的原生材质外观，不含实时折射。各页面功能、与网页的差异及验收方法见 [PARITY.md](PARITY.md)。

## 在 GitHub Actions 编译与发布

1. 推送到 `main` 或 `master`，或在这两个分支手动运行 Android build，自动生成 `v1.2.0-r<运行编号>` 格式的编号。推送 `v*` 标签时沿用标签。每次触发独立发布，若只想创建一个 Release，选其中一种即可。拉取请求和其他普通分支的手动运行仅校验和测试。
2. [工作流](.github/workflows/android.yml) 使用 JDK 17、Gradle 8.9、Android SDK 35 与 Build Tools 35.0.0，检查目录、运行单元测试并构建 Debug APK；符合发布条件时再构建和验证签名发布版。版本为 1.2.0，版本号在基础值 3 上累加工作流编号。
3. 签名校验通过后，在 GitHub Releases 中创建对应版本，应用附件只有 `IPCheck.apk`，更新内容读取 [RELEASE_NOTES.md](RELEASE_NOTES.md)。GitHub 自带的源码下载项不属于构建附件。工作流需要仓库允许 `contents: write`。重跑同一编号不会覆盖已发布的文件。

### 固定发布签名

在仓库 Settings → Secrets and variables → Actions 下配置以下四个 Secrets。

| 名称 | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 本机 `keystore/ipcheck-release.jks` 的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | 密钥库密码 |
| `ANDROID_KEY_ALIAS` | 发布密钥别名 |
| `ANDROID_KEY_PASSWORD` | 发布密钥密码 |

工作流在发布构建中临时解码签名文件，先核对其 SHA-256 与本机指定 JKS 一致，再通过 apksigner 验证 APK 并核对签名证书与密钥别名对应的证书一致。校验失败、缺少 Secrets 或文件与固定值不一致时不会发布。即使证书未变，重新导出密钥库也可能改变文件校验值。请勿提交 JKS、密码、Base64 文本或构建日志。

## 数据、流量与平台差异

- 首页自动请求国内和外部出口、地理信息、AI 站点、连通性、分流与服务状态。DNS 与 WebRTC 页首次打开时自动检测，可停止或重测。有定位数据时，卡片地图和 IP 详情地图按可视区域请求 OpenStreetMap 图块。图块坐标会反映大致地区，不在请求中附带查询 IP。开启 IP 遮罩后停止显示这些定位地图。可见站点图标通过 DuckDuckGo 或 One IP 获取。正在访问的服务可看到该请求的出口地址。
- IP、WHOIS 等查询会把输入提交给 One IP。打开 IP 详情时会从本机自动测试 12 类共 65 个固定站点，每站至多 8 个样本，可手动停止。IP 和 WHOIS 在应用私有存储中各保留最近 10 个成功查询的结果，可分别清空。地址遮罩不会匿名化其他网络请求。偏好和每个 AI 平台最近 20 条出口变更保存在设备上，历史可以分别清空。
- 页面间切换会话内保留诊断结果和进行中的检测；手动刷新时重新运行对应检测。等待状态使用 Compose 原生旋转进度圈与文字，圆弧持续旋转并伸缩；仅在页面可见且应用处于前台时运行动画，系统关闭动画时显示静态沙漏。首页不显示成片的不定进度横条。缓存不跨应用进程重启保留，首页固定保留，其余页面最多保留最近 19 个访问路由。
- DNS 测试会访问 Surfshark、Fastly 和 BrowserLeaks。WebRTC 页比较系统接口、HTTP 出口和 STUN 映射。Android 的权限、指纹和一致性检测仅描述当前应用可见的环境，无法反映其他浏览器的全部行为。
- 全球 Ping 由用户启动，直接调用 [Globalping](https://globalping.io/docs/api.globalping.io)。目标与结果可能公开，只测自己有权检测的公网地址。服务端可能限流，测点也可能不足。停止只取消本地等待和后续轮询。没有向原站提交未经 Turnstile 验证的测量请求。
- Cloudflare 测速需主动启动，单轮数据负载最多约下载 200 MB 和上传 100 MB，另有协议开销。按流量计费时请留意用量。
- 本应用仅声明网络访问及读取网络状态权限。站点返回响应不能证明账户登录、服务授权、媒体播放可用或不存在网络泄漏。

## 来源与许可

本次移植参考 [One IP 源码快照](https://github.com/zhihui-hu/one-ip/tree/bc4dec82db1615393311c28a1427788631fcb80f)，遵循随附的 [AGPL-3.0 许可证](LICENSE)。应用将上游站点目录、服务分类、图标路径、探测逻辑和页面结构适配为 Android 资源及 Kotlin 实现。主要改动包括移除广告、采用悬浮导航、改用 Android 诊断信号和独立的全球测量接口。

`land.txt` 由 [Natural Earth 1:110m Land](https://www.naturalearthdata.com/downloads/110m-physical-vectors/110m-land/) 公共领域数据简化、量化得到，供本地定位示意图使用。站点名称和图标归各自权利人所有。
