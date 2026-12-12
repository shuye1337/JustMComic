<div align="center">
  <h1>JustMComic</h1>
  <p><strong>基于 Jetpack Compose 与 Kotlin 协程的 JMComic 第三方 Android 客户端及内置核心网络库（<code>com.justmcomic.jm</code>）</strong></p>
</div>

> 本项目内置了一套专为 Android 客户端设计的 Kotlin 协程接口库（`com.justmcomic.jm`），支持 **移动端加密 API** 与 **网页端 HTML/AJAX** 双端访问、自动域名发现与健康度故障切换、图片切片反混淆解码，以及完整的搜索、分类排行、首页推荐、评论、收藏、点赞与每日签到能力。
>
> **🧭 文档导航**
> - [客户端与接口指南（Client & API）](./docs/client.md)
> - [数据实体模型参考（Entities）](./docs/entity.md)
> - [加解密与图片反混淆还原（Crypto & ImageDecoder）](./docs/image_and_crypto.md)

---

## 功能总览

| 功能模块 | 支持能力 |
| --- | --- |
| **首页与榜单** | 首页推荐板块（`GET /promote` / HTML `/`）、推荐板块查看更多（`/promote_list`）、最新上传瀑布流（`/latest`）、每日连载更新（`/serialization`）、热门标签（`/hot_tags`） |
| **本子详情与解码** | 获取本子与章节详情、自动并发补全 `scrambleId` 与所属本子、自动还原禁漫切片混淆图片为 Android `Bitmap` 或字节数组 |
| **检索与分类排行** | 关键词/作品/作者/标签/角色搜索（支持 `+A +B` / `A -B` 语法、车号直达单本）、分类筛选、日/周/月排行及 `Flow` 分页流 |
| **评论互动** | 获取本子评论与全站评论（含嵌套回复、剧透标识），支持发表评论与回复（注：服务端与官方端目前均未开放评论点赞写入） |
| **账号、收藏、点赞与签到** | 账号登录（`AVS` 会话）、收藏夹列表与目录 CRUD（新建/重命名/删除/移动本子）、本子点赞（API `/like` & HTML `/ajax/vote_album`）、每日签到日历与打卡 |
| **网络与容错** | 双端统一 `JmClient` 协程接口、TOS 加密域名列表自动更新、图床与主站域名按失败次数最小化轮询切换、`OkHttp` 无污染单请求 Cookie 隔离 |

---

## 快速上手

### 1. 创建客户端

默认推荐使用移动端加密客户端 `JmApiClient`（不限 IP 地区，无需手动配置域名）：

```kotlin
import com.justmcomic.jm.JmApiClient
import com.justmcomic.jm.JmClientConfig

// 移动端 API 客户端（默认自动拉取最新 API 域名并初始化匿名 Cookie）
val client = JmApiClient(
    config = JmClientConfig(
        retryTimes = 5,
        enableCache = true,
    )
)

// 如需使用网页端：
// val htmlClient = JmHtmlClient() // 未传 customDomains 时会自动从永久跳转页发现可用域名
```

### 2. 加载首页推荐与排行

```kotlin
val home = client.getHomePromote()
for (section in home.sections) {
    println("板块: ${section.title} (${section.id}), 数量=${section.items.size}")
}

// 获取周排行第 1 页
val ranking = client.weekRanking(page = 1)
ranking.items.forEach { album ->
    println("[${album.id}] ${album.name} - ${album.author}")
}
```

### 3. 获取本子详情并解码章节图片

```kotlin
// 1. 获取本子详情
val album = client.getAlbumDetail("427413")
println("标题: ${album.oname}, 作者: ${album.author}, 章节数: ${album.episodeList.size}")

// 2. 获取首章详情（JmApiClient 会并发拉取所属本子与 scrambleId）
val firstPhotoId = album.episodeList.first().photoId
val photo = client.getPhotoDetail(firstPhotoId)

// 3. 拉取并还原第一页图片为 Android Bitmap
val imageDetail = photo.getImageDetail(0)
val bitmap = client.fetchDecodedImage(imageDetail)
```

### 4. 搜索与 Flow 自动翻页

```kotlin
// 单页搜索
val page = client.searchSite(searchQuery = "+MANA +无修正", page = 1)
if (page.isSingleAlbum) {
    println("车号直达: ${page.singleAlbum?.name}")
}

// 使用 Kotlin Flow 连续翻页
client.searchTag("無修正").collect { searchPage ->
    searchPage.items.forEach { println("${it.id}: ${it.name}") }
}
```

### 5. 登录、点赞、收藏与每日签到

```kotlin
val loginRes = client.login("username", "password")
println("登录成功: uid=${loginRes.uid}, coin=${loginRes.coin}")

// 本子点赞
val likeRes = client.likeAlbum("427413")

// 加入默认收藏（传入真实 folderId 可加入后自动移动）
client.addFavoriteAlbum("427413")

// 每日签到
val checkin = client.dailyCheckin()
println("签到状态=${checkin.status}, 提示=${checkin.message}")
```

### 6. 异常处理

```kotlin
try {
    val album = client.getAlbumDetail("427413")
} catch (e: JmMissingContentException) {
    // 本子/章节不存在，或仅登录可见
} catch (e: JmAuthExpiredException) {
    // 会话已失效（401 auth_fail 或网页重定向至 /login），需重新登录
} catch (e: JmRetryExhaustedException) {
    // 所有候选域名重试耗尽，可通过 e.errors 查看每次失败详情
} catch (e: JmException) {
    // 统一兜底异常
}
```

---

## 项目结构

```text
JustMComic/
├── app/
│   └── src/
│       ├── main/java/com/justmcomic/
│       │   ├── app/                  # Jetpack Compose 应用入口与 Material 3 主题
│       │   └── jm/                   # 内置 JMComic 核心协程网络库
│       │       ├── JmClient.kt       # 统一接口、Flow 分页流、域名故障切换与缓存基类
│       │       ├── JmApiClient.kt    # 移动端加密 API 客户端
│       │       ├── JmHtmlClient.kt   # 网页端 HTML + AJAX 客户端
│       │       ├── JmHttpTransport.kt# HTTP 传输抽象与 OkHttp 实现
│       │       ├── JmModels.kt       # 业务数据模型
│       │       ├── JmTextParser.kt   # JSON 适配、HTML 正则与评论 DOM 解析器
│       │       ├── JmCrypto.kt       # 请求签名与 AES-256-ECB 解密
│       │       ├── JmImageDecoder.kt # 图片切片计算与 Android Bitmap 还原
│       │       ├── JmConstants.kt    # 常量、枚举与 JmClientConfig
│       │       └── JmException.kt    # 异常体系
│       └── test/java/com/justmcomic/jm/  # 核心库单元测试
└── docs/                             # 核心库详细文档
```

---

## 致谢

- 协议、图片反混淆算法与实体设计参考自 [JMComic-Crawler-Python](https://github.com/hect0x7/JMComic-Crawler-Python)。
