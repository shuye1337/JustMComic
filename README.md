# JustMComic

基于 Jetpack Compose 和 Material 3 的 JMComic 第三方 Android 客户端，内置 Kotlin 协程网络库 `com.justmcomic.jm`。

- **运行环境**：`minSdk = 24`、`targetSdk = 36`、Kotlin `2.4.20`、AGP `9.1.0`、Compose BOM `2026.06.01`（Material 3 `1.4.0`）。
- **构建与测试**：

```powershell
# 运行 JVM 单元测试
.\gradlew :app:testDebugUnitTest

# 构建 Debug APK（输出至 app/build/outputs/apk/debug/app-debug.apk）
.\gradlew :app:assembleDebug

# 构建 Release APK（输出至 app/build/outputs/apk/release/app-release.apk）
.\gradlew :app:assembleRelease
```

---

## 产品优势

- **原生体验，没有多余干扰**：纯 Jetpack Compose 与 Material 3 界面，无广告、无内置内容分发，登录态、设置、阅读记录和缓存全部保存在本地。
- **双协议热切换，线路更稳**：同时实现移动端加密 API（`JmApiClient`）和网页 HTML/AJAX（`JmHtmlClient`），设置里可随时切换；内置并发测速选线、失败退避冷却和平衡竞速对冲（`BALANCED_HEDGED`），切换网络环境时自动重置旧惩罚。
- **更快、更省流量**：支持分级 TTL 内存缓存、无损图片磁盘缓存和阅读器自适应预加载，重复查看详情或翻页时无需重复下载。
- **找本子和小说更顺手**：把搜索筛选收进菜单下拉框，语法说明默认折叠；检测到剪贴板里有数字时，会从菜单按钮下方弹出粘贴入口，打开大爆炸式选号弹窗（支持 `0-9`、全角数字、大小写繁简汉字数字和 `①-⑨`/`⓪`，默认选前 6 位 `0-9`，支持滑动选择和震动反馈），点「发车」即可打开对应本子。
- **完整阅读与离线能力**：漫画支持条漫与左右翻页、`.gif` 动图解码和已还原图片本地离线保存；同时支持小说列表、搜索、详情与章节阅读（API 模式）。

---

## 客户端功能（`com.justmcomic.app`）

- **一级导航**：底部 3 个标签（发现 / 书架 / 我的）；宽屏（`>= 600dp`）自动切换为 `WideNavigationRail`。
- **发现与搜索**：
  - 发现页包含 6 个可滑动子页：**推荐**（Hero 轮播、专题混排和热门标签）、**每周必看**、**排行**（日/周/月榜与分类筛选）、**分类**（主分类、副分类与排序/时间筛选）、**连载**（周一至周日与已完结）、**最新**。
  - 独立搜索页支持**本子 / 小说**切换（进入结果页后自动收起切换条）、下拉折叠筛选、搜索历史分离、车号直达（纯数字、`JM` 前缀或链接，仅限本子）和剪贴板大爆炸选号直达。
- **详情与阅读器**：
  - 本子详情页先展示封面、标题和阅读入口，再异步补全信息；支持选章、点赞、追更、收藏夹归类、批量离线下载、嵌套评论和剧透展开。
  - 漫画阅读器提供**竖向条漫**、**从左到右**、**从右到左**三种模式，支持双指/双击缩放、音量键翻页、悬浮控制栏（页码滑块、章节目录、亮度、常亮）、动图解码和预加载。
  - 小说详情与阅读器（API 模式）支持目录正倒序切换与章节正文排版解析（含完整 HTML5 实体解码）。
- **书架与本地数据**：
  - 收藏夹支持多目录切换、新建/重命名/删除目录、移动本子与取消收藏。
  - 本地 SQLite 保存阅读历史（按章节和页码续读）与搜索历史；离线下载保存已反混淆的图片，断网也能阅读。
- **我的与设置**：
  - 支持账号登录态与 Cookies/JWT 持久化、每日签到、全站评论流浏览与回复、收藏标签管理（API 模式）。
  - 可切换 API/WEB 协议、线路调度模式、自定义主站/图床域名、HTTP/SOCKS 代理、动态取色、深色/AMOLED 纯黑主题和缓存清理。
  - 首次启动弹出免责声明，同意后进入应用。

---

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

## 免责声明

JustMComic 是一款开源的第三方阅读工具，仅供个人学习与技术交流使用。本应用不制作、不存储、也不分发任何漫画或小说内容，所有数据均来自第三方站点公开接口。请遵守所在地区的法律法规，勿用于任何违法违规用途；相关网络访问、账号操作及法律责任由使用者自行承担。

## 致谢

- 协议、图片反混淆算法与实体设计参考自 [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python)。
