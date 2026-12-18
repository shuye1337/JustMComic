# JustMComic

基于 Jetpack Compose 与 Material 3 的 JMComic 第三方 Android 客户端，内置 Kotlin 协程网络协议库 `com.justmcomic.jm`。

- **运行环境**：`minSdk = 24`、`targetSdk = 36`、Kotlin `2.4.20`、AGP `9.1.0`、Compose BOM `2026.06.01`（Material 3 `1.4.0`）。
- **构建与测试**：

```powershell
# 运行 JVM 单元测试
.\gradlew :app:testDebugUnitTest

# 构建 Debug APK（输出至 app/build/outputs/apk/debug/app-debug.apk）
.\gradlew :app:assembleDebug
```

---

## 客户端功能（`com.justmcomic.app`）

- **一级导航**：3 Tab 结构（发现 / 书架 / 我的），紧凑屏幕使用 `ShortNavigationBar`，宽度 `>= 600dp` 自动切换为 `WideNavigationRail`。
- **发现与检索**：
  - 发现页内置 5 个可滑动子标签：**推荐**（Hero 轮播 + 专题混排 + 热门标签）、**排行**（日/周/月榜 + 分类筛选）、**分类**（主分类 + HTML 模式副分类 + 排序/时间筛选）、**连载**（周一至周日 + 已完结）、**最新**。
  - 独立全屏搜索页支持全站/作品/作者/标签/角色检索、`+`/`-` 语法快捷输入、本地搜索历史与车号（纯数字/`JM` 前缀/链接）直达。
- **详情与阅读器**：
  - 本子详情页先渲染封面、标题与阅读入口再异步填充元信息；支持章节选择、点赞、收藏夹移动、批量离线缓存、嵌套评论与剧透点击展开。
  - 阅读器支持**竖向条漫**、**从左到右**、**从右到左**三种模式，提供双指缩放、双击放大、音量键翻页、悬浮控制栏（页码滑块/章节目录/亮度/常亮）、`.gif` 动图解码及向后 5 页预加载。
- **书架与本地持久化**：
  - 收藏夹支持多目录切换、新建/重命名/删除目录、移动本子与取消收藏。
  - 本地 SQLite 记录阅读历史（支持按章节和页码续读）与搜索历史；离线下载队列保存已反混淆还原的图片，支持断网阅读。
- **个人中心与设置**：
  - 账号登录态与 Cookies 持久化、每日签到日历打卡、全站社区评论流浏览与回复。
  - 支持 `JmApiClient`（加密 API）与 `JmHtmlClient`（网页端）热切换、自动并发测速选取最佳线路、自定义主站/图床域名、HTTP/SOCKS 代理、动态取色/深色/AMOLED 纯黑主题及缓存清理。

---

## 核心网络库（`com.justmcomic.jm`）

`com.justmcomic.jm` 提供统一的 `JmClient` 挂起接口与 `Flow` 分页流，供客户端直接调用：

- **双端实现**：`JmApiClient`（移动端加密接口）与 `JmHtmlClient`（网页 HTML + AJAX）。
- **线路与传输**：`autoSelectBestRoute` 并发探测候选域名并按延迟优先排序，`OkHttpTransport` 隔离单次请求 Cookie 并自动处理 GZIP/Deflate 解压。
- **加解密与解码**：`JmCrypto` 负责移动端请求签名与 AES-256-ECB 响应解密；`JmImageDecoder` 负责切片数量计算与 `Bitmap`/字节流还原。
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

## 致谢

- 协议、图片反混淆算法与实体设计参考自 [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python)。
