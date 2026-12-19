## **注意：本项目属于实验性项目，只是一个漫画网站客户端的特化实现，仅供学习和参考，请遵守所在地区的法律法规，勿用于任何违法违规用途**
### 广告是支持 `某漫画网站` 运营的主要收入来源，请**支持正版**，订阅 `某漫画网站` plus 后使用

---

# JustMComic

基于 Jetpack Compose 和 Material 3 的 `某漫画网站` 第三方 Android 客户端。

![JustMComic 应用截图展示](./docs/screenshots/showcase.jpg)

## 产品优势

- **原生体验，没有多余干扰**：纯原生实现，无广告、无内置内容分发，数据全部保存在本地。
- **双协议可切换，线路更稳**：同时实现移动端加密 API 和网页 HTML/AJAX，可随时切换；内置并发测速选线、智能选择路线策略。
- **更快、更省流量**：支持分级 TTL 内存缓存、无损图片磁盘缓存和阅读器自适应预加载，重复查看详情或翻页时无需重复下载。
- **找本更顺手**：内置**从剪贴板中自动选出车牌号**的功能，类似锤子大爆炸，不必徒手扣出车牌号

## 客户端功能

- **发现与搜索**：
  - 发现页包含推荐、每周必看、排行、分类、连载、最新
  - 支持**本子 / 小说**搜索、车号直达和剪贴板大爆炸选号直达。
- **详情与阅读器**：
  - 本子详情页展示封面、标题和阅读入口，具体信息加载不阻碍正常阅读。
  - 漫画阅读器提供多种模式，支持双指/双击缩放、音量键翻页、动图解码和预加载。
  - 小说详情与阅读器支持目录正倒序切换与章节正文排版解析。
- **书架与本地数据**：
  - 收藏夹支持多目录切换、新建/重命名/删除目录、移动本子与取消收藏。
  - 本地 SQLite 保存阅读历史与搜索历史；离线下载保存已反混淆的图片，断网也能阅读。
- **我的与设置**：
  - 支持账号登录态持久化、每日签到、全站评论流浏览与回复、收藏标签管理。
  - 可切换 API/WEB 协议、线路调度模式、自定义主站/图床域名、HTTP/SOCKS 代理、个性化设置和缓存清理。

## 参与开发
**运行环境**：`minSdk = 24`、`targetSdk = 36`、Kotlin `2.4.20`、AGP `9.1.0`、Compose BOM `2026.06.01`（Material 3 `1.4.0`）。

```powershell
# 运行 JVM 单元测试
.\gradlew :app:testDebugUnitTest

# 构建 Debug APK（输出至 app/build/outputs/apk/debug/app-debug.apk）
.\gradlew :app:assembleDebug

# 构建 Release APK（输出至 app/build/outputs/apk/release/app-release.apk）
.\gradlew :app:assembleRelease
```

## 核心网络库（`com.justmcomic.jm`）

`com.justmcomic.jm` 提供统一的 `JmClient` 挂起接口和 `Flow` 分页流：

- **双端实现**：`JmApiClient`（移动端加密接口）与 `JmHtmlClient`（网页 HTML + AJAX）。
- **路由与传输**：`DomainRouter` 负责 TTFB EMA 排序、Top-K 图床轮询和冷却恢复；`OkHttpTransport` 隔离单次请求 Cookie 并处理 GZIP/Deflate 解压。
- **加解密与图片还原**：`JmCrypto` 负责请求签名和 AES-256-ECB 响应解密；`JmImageDecoder` 计算切片数并还原 `Bitmap` 或字节流。
- **详细文档**：
  - [客户端与接口指南（Client & API）](./docs/client.md)
  - [数据实体模型参考（Entities）](./docs/entity.md)
  - [加解密与图片反混淆还原（Crypto & ImageDecoder）](./docs/image_and_crypto.md)

---

## 项目结构

```text
JustMComic/
├── app/src/
│   ├── main/java/com/justmcomic/
│   │   ├── app/
│   │   │   ├── core/               # AppContainer 依赖容器
│   │   │   ├── data/               # SQLite、设置/会话仓库、离线下载管理、Coil Fetcher
│   │   │   └── ui/                 # M3 主题、通用组件、Navigation 与各功能页面
│   │   └── jm/                     # 核心协程网络库（Client/Crypto/Parser/ImageDecoder）
│   └── test/java/com/justmcomic/   # app 与 jm 层 JVM 单元测试
└── docs/                           # jm 核心库文档
```

## 声明

JustMComic 是一款开源的第三方阅读工具，仅供个人学习与技术交流使用。本应用不制作、不存储、也不分发任何漫画或小说内容，所有数据均来自第三方站点公开接口。请遵守所在地区的法律法规，勿用于任何违法违规用途；相关网络访问、账号操作及法律责任由使用者自行承担。

## 人类的话
这个项目主要由 氢基米 和 氦基米 完成，我辅助完善并去除了 AI 味，**您大可以对此项目放心**。
看到圣人 Google 在我使用 1.5亿 Token、35$ 额度后仍然没有封禁我的6块钱的 Pro 试用订阅，我震惊瘫坐在 500tps 的氢氦面前，仿佛看到牢本重操旧业。
`某漫画网站` 的团队运营服务不易，请体谅一下这些为我们带来快乐的人，通过观看广告或其他方式支持他们。

## 致谢

- 协议、图片反混淆算法与实体设计参考自 [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python)。
- 软件图标来自游戏《恶魔连结》
