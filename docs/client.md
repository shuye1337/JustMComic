# 客户端与接口指南（Client & API）

本文档说明 `com.justmcomic.jm` 包中 `JmClient` 接口、双端实现（`JmApiClient` / `JmHtmlClient`）、配置项 `JmClientConfig` 以及全部方法与异常的使用方式。

---

## 1. 客户端选型与配置

### 双端对比

| 特性 | `JmApiClient`（推荐） | `JmHtmlClient` |
| --- | --- | --- |
| **底层协议** | 移动端加密 JSON 接口（对齐 `2.1.15`） | 网页 HTML + `/ajax/*` 接口 |
| **IP 限制** | 不限 IP 地区，稳定性高 | 受部分地区 IP 限制 |
| **域名自动发现** | 从 TOS 域名服务器解密拉取最新域名，并经 `/setting` 更新图床 `img_host` | 自动追踪永久跳转页 `jm365.work/3YeBdF` 或发布页 `jmcomicgo.org` |
| **副分类 `subCategory`** | 不支持（入参忽略） | 支持（搜索与分类均支持） |
| **评论分页总数 `total`** | 原生返回 | `albumComments` 需 `needTotal = true` 额外查详情；`forumComments` 为 `null` |
| **图片 `scrambleId`** | 并发请求 `/chapter_view_template` 获取并缓存 | 已内嵌在 `/photo/{id}` 页面中 |

### `JmClientConfig` 配置项

```kotlin
data class JmClientConfig(
    val retryTimes: Int = 5,                      // 单次请求最大重试次数（总尝试 1 + retryTimes）
    val timeoutSeconds: Long = 30L,               // 兼容字段
    val connectTimeoutSeconds: Long = 8L,         // 连接超时（秒）
    val probeTimeoutSeconds: Long = 5L,           // 域名发现与探测读超时（秒，总超时 +1s）
    val apiReadTimeoutSeconds: Long = 15L,        // 主站 API 读超时（秒）
    val imageReadTimeoutSeconds: Long = 25L,      // 图床 CDN 读超时（秒）
    val dispatchMode: JmDispatchMode = JmDispatchMode.LEGACY_SEQUENTIAL, // 调度策略：纯库默认顺序，App 默认 BALANCED_HEDGED
    val hedgeApiDelayMs: Long = 1500L,            // 平衡竞速模式 API 对冲阈值（毫秒）
    val hedgeImageDelayMs: Long = 3000L,          // 平衡竞速模式图片对冲阈值（毫秒）
    val maxHedgesPerRequest: Int = 1,             // 单请求最大对冲次数
    val imageTopK: Int = 3,                       // 图床 Top-K 健康节点轮询数量
    val cacheMaxEntries: Int = 200,               // LRU 接口响应缓存条目上限
    val enableCache: Boolean = false,             // 是否开启分级 TTL 内存缓存（详情 10m / 列表 5m / 搜索 3m）
    val useFixedTimestamp: Boolean = true,        // 移动端接口是否复用固定签名时间戳
    val autoUpdateDomain: Boolean = true,         // 是否自动更新 API 域名与 img_host
    val autoSelectBestRoute: Boolean = false,     // 是否自动探测并选优路由
    val requireCookies: Boolean = true,           // 移动端未登录时是否自动请求 /setting 获取匿名 Cookie
    val useNewerAppVersion: Boolean = true,       // /setting 返回更高版本号时是否自动升级请求头版本
    val customDomains: List<String> = emptyList(),// 自定义主站域名列表（非空时跳过自动发现）
    val customImageDomains: List<String> = emptyList(), // 自定义图床 CDN 列表
    val initialCookies: Map<String, String> = emptyMap(), // 初始 Cookies（如已持久化的 AVS）
    val proxy: Proxy? = null,                     // 可选 HTTP/SOCKS 代理
    val language: String = "TW",                  // 移动端首页/榜单等接口语言参数
)
```

---

## 2. 域名健康路由、竞速与缓存机制

`AbstractJmClient` 通过 [`DomainRouter`](../app/src/main/java/com/justmcomic/jm/DomainRouter.kt) 与 [`JmResponseCache`](../app/src/main/java/com/justmcomic/jm/JmResponseCache.kt) 管理主站域名与图床 CDN 域名：

1. **TTFB EMA 排序与 Top-K 分流**：主站优先复用响应头耗时（TTFB）最低的 1 个健康节点；图床 CDN 在健康且延迟接近的前 `imageTopK`（默认 3）个节点间轮询，避免单节点限流同时保留 HTTP/2 与 TLS 复用。
2. **失败指数退避冷却（半开恢复）**：节点连续失败进入冷却（15s → 45s → 120s → 300s），冷却结束自动进入半开状态允许恢复，避免偶发失败被永久锁死；网络切换时调用 `resetNetworkPenalties()` 清空旧网络惩罚。
3. **双调度模式**：
   - `BALANCED_HEDGED`（App 默认）：冷启动/探测并发竞速（首个健康节点返回后仅等待 250ms 宽限窗口）；幂等 `GET` 请求慢于阈值（API 1.5s / 图片 3s）时向次优节点发起最多 1 次对冲，先返回有效响应者胜出并立即取消另一路。
   - `LEGACY_SEQUENTIAL`（纯库默认，App 设置页可切回）：保留传统顺序故障切换，不发送备用对冲请求。
4. **分级 TTL + LRU + Single-Flight 响应缓存**：支持 `forceRefresh = true` 穿透缓存（下拉刷新场景）；详情 10 分钟、列表/首页/榜单 5 分钟、搜索 3 分钟，上限 200 条。
5. **鉴权失败不重试**：当收到 `JmAuthExpiredException`（API 返回 401 `{"type":"auth_fail"}` 或网页端被重定向至 `/login`）时立即上抛，不消耗重试次数。
6. **非幂等写操作不重试不对冲**：`POST /like`、`POST /ajax/vote_album`、`POST /favorite`、`POST /comment`、`POST /favorite_folder (type=add)` 强制 `retryTimesOverride = 0`，避免超时重发导致重复提交或收藏状态被二次翻转。

---

## 3. 全量接口一览

以下所有方法均定义在 [`JmClient`](../app/src/main/java/com/justmcomic/jm/JmClient.kt) 接口中，均为 `suspend` 挂起函数（另有带 `Flow` 后缀的自动翻页流方法）。

### A. 首页、推荐、最新与连载

| 方法 | 说明 | API 端点 | HTML 端点 |
| --- | --- | --- | --- |
| `getHomePromote()` | 获取首页推荐板块与热门标签 | `GET /promote` | `GET /` |
| `getPromoteList(promoteId, page = 0)` | 获取推荐专题“查看更多”分页 | `GET /promote_list`（`page` 从 0 起） | `GET /promotes/{id}`（`page` 从 1 起） |
| `getLatestComics(page = 0)` | 获取最新上传列表分页 | `GET /latest`（`page` 从 0 起） | `GET /albums?o=mr`（`page` 从 1 起） |
| `getSerialization(type, date, page = 1)` | 获取连载更新列表（`date`: `1..7` 周一至日，`0` 完结） | `GET /serialization` | `GET /serialization/{date}` |
| `getHotTags()` | 获取热门搜索标签列表 | `GET /hot_tags` | 复用 `getHomePromote().hotTags` |

对应自动翻页流：`promoteListFlow`、`latestComicsFlow`、`serializationFlow`。

### B. 本子详情、章节详情与图片解码

| 方法 | 说明 |
| --- | --- |
| `getAlbumDetail(albumId, allowRedirect = true)` | 获取本子详情；`albumId` 支持数字、`JM123` 或完整 URL。API 端传入章节 ID 时自动重定向到所属本子 |
| `getPhotoDetail(photoId, fetchAlbum = true, fetchScrambleId = true)` | 获取章节详情；`JmApiClient` 会使用 `coroutineScope` 并发获取所属本子与 `scrambleId` |
| `checkPhoto(photo)` | 补全从 `album.getPhotoStub(index)` 得到的骨架章节对象 |
| `fetchImageBytes(imageUrl)` | 下载原始图片字节（自动按图床健康度切换 CDN） |
| `fetchDecodedImage(imageUrl / image, scrambleId, decode = true)` | 下载并在 `Dispatchers.Default` 还原切片为 Android `Bitmap` |
| `fetchDecodedImageBytes(..., outputFormat, quality)` | 下载并还原切片后重新编码为字节数组（免解密图片直接返回原字节） |
| `getAlbumCoverUrl(albumId, size = "")` / `fetchAlbumCoverBytes(albumId, size = "")` | 生成或拉取封面图（列表缩略图可传 `size = "_3x4"`） |

### C. 搜索、分类与排行榜

| 方法 | 说明 |
| --- | --- |
| `search(searchQuery, page, target, orderBy, time, category, subCategory)` | 通用搜索；`target` 为 `SITE` / `WORK` / `AUTHOR` / `TAG` / `ACTOR`；支持搜索语法 `+A +B`、`A -B`、`A B`；搜车号时返回 `isSingleAlbum = true` |
| `searchSite` / `searchWork` / `searchAuthor` / `searchTag` / `searchActor` | 对应不同 `JmSearchTarget` 的快捷搜索方法 |
| `categoriesFilter(page, time, category, orderBy, subCategory)` | 分类与排序筛选 |
| `dayRanking` / `weekRanking` / `monthRanking` | 日 / 周 / 月观看排行榜快捷方法 |

对应自动翻页流：`searchFlow`、`categoriesFilterFlow`。

### D. 账号、收藏夹、点赞、评论与签到

| 方法 | 说明 |
| --- | --- |
| `login(username, password)` | 登录账号；请求时自动剥离旧 `AVS`，成功后更新客户端 Cookies 与用户 ID |
| `likeAlbum(albumId)` | 给本子点赞（API: `POST /like`；HTML: `POST /ajax/vote_album`） |
| `favoriteFolder(page, orderBy, folderId, username)` | 浏览指定收藏夹（`folderId = "0"` 为全部；HTML 端未登录前需传 `username`） |
| `addFavoriteAlbum(albumId, folderId = "0", rollbackWhenMismatch = true)` | 加入收藏；API 端先 `POST /favorite` 校验返回 `type == "add"`（不匹配自动回滚），传入非 `"0"` 的真实 `folderId` 时继续调用 `moveFavoriteAlbum` |
| `deleteFavoriteAlbum(albumId, folderId = "0", rollbackWhenMismatch = true)` | 取消收藏 |
| `createFavoriteFolder` / `renameFavoriteFolder` / `deleteFavoriteFolder` / `moveFavoriteAlbum` | 收藏夹目录管理（删除要求文件夹为空；移动目标需为真实 FID） |
| `albumComments(jmId, page, ...)` / `forumComments(page, ...)` | 获取本子评论或全站评论分页（含嵌套回复 `replies`） |
| `postComment(albumOrPhotoId, comment, commentId = null, isSpoiler = false)` | 发表本子评论或回复指定评论（`isSpoiler` 仅网页端生效） |
| `getDaily(userId, dailyId)` | 获取每日签到活动详情与打卡日历 |
| `dailyCheckin(dailyId, userId, oldStep = 1)` | 执行每日签到，返回 `JmDailyCheckinResult`（区分 `SUCCESS` 与 `ALREADY_CHECKED_IN`） |

对应自动翻页流：`favoriteFolderFlow`、`albumCommentsFlow`、`forumCommentsFlow`。

### E. 专有辅助方法

- `JmApiClient`：
  - `setting()`：手动刷新服务端 `img_host`、`jm3_version` 与匿名 Cookie。
  - `fetchLatestApiDomains()`：从 TOS 域名服务器拉取并解密最新 API 域名列表。
  - `getScrambleId(photoId, albumId)` / `toggleFavoriteAlbum(...)`。
- `JmHtmlClient`：
  - `discoverHtmlUrl()` / `discoverHtmlDomain()`：访问 `https://jm365.work/3YeBdF` 获取当前可用网页域名。
  - `discoverAllHtmlDomains()`：访问 `https://jmcomicgo.org` 提取发布页全部域名。

---

## 4. 异常体系

所有异常均继承自 [`JmException`](../app/src/main/java/com/justmcomic/jm/JmException.kt)：

| 异常类 | 触发场景 |
| --- | --- |
| `JmResponseException` | HTTP 状态码异常、服务端业务错误（`status != "ok"`）、图片响应为空等 |
| `JmParseException` | 网页 HTML 正则匹配失败或页面错误提示 |
| `JmJsonException` | 响应体或解密后字符串不是合法 JSON |
| `JmMissingContentException` | 请求的本子/章节不存在，或仅登录用户可见（携带 `jmId`） |
| `JmAuthExpiredException` | 未登录或登录态已过期（需重新调用 `login`） |
| `JmRetryExhaustedException` | 候选域名全部重试失败（`errors` 字段记录每一次尝试的域名、URL 与原始异常） |
