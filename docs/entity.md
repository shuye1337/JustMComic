# 数据实体模型参考（Entities）

所有核心数据模型定义在 [`JmModels.kt`](../app/src/main/java/com/justmcomic/jm/JmModels.kt)，均为不可变 Kotlin `data class`。

---

## 1. 本子、章节与图片

### `JmAlbumDetail`

本子完整详情实体：

| 字段 / 属性 | 类型 | 说明 |
| --- | --- | --- |
| `albumId` / `id` | `String` | 本子 ID |
| `seriesId` | `String` | 系列 ID（单本或主本子通常为 `"0"`） |
| `scrambleId` | `String` | 混淆基准 ID（注意：API `/album` 返回 `"0"`，实际有效值在获取章节时从 `/chapter_view_template` 获得） |
| `name` / `title` | `String` | 完整标题 |
| `oname` | `String` | 去除括号标签后的原始名称（如 `[漢化] 標題 (原作)` → `標題`） |
| `author` / `authors` | `String` / `List<String>` | 主作者（缺失时回退 `"default_author"`）与完整作者列表 |
| `authorOname` / `idOname` | `String` | 格式化展示名：`【author】oname`、`[id] oname` |
| `episodeList` | `List<JmEpisode>` | 去重排序后的章节列表（单章本子自动生成包含自身的 1 个章节） |
| `pageCount` | `Int` | 总页数 |
| `pubDate` / `updateDate` | `String` | 发布日期（`yyyy-MM-dd`）与更新日期 |
| `likes` / `views` / `commentCount` | `String` / `String` / `Int` | 喜欢数、观看数、评论数 |
| `works` / `actors` / `tags` | `List<String>` | 作品、登场人物、标签 |
| `relatedList` | `List<JmRelatedAlbum>` | 相关推荐列表 |
| `description` | `String` | 简介 |
| `isFavorite` / `liked` | `Boolean` | 是否已收藏 / 是否已点赞 |

辅助方法：`getPhotoStub(index: Int): JmPhotoDetail`（获取章节骨架对象，可交由 `client.checkPhoto()` 补全图片列表）。

### `JmPhotoDetail`

章节详情实体：

| 字段 / 属性 | 类型 | 说明 |
| --- | --- | --- |
| `photoId` / `id` | `String` | 章节 ID |
| `name` / `title` | `String` | 章节标题 |
| `albumId` | `String` | 所属本子 ID（单本等于 `photoId`，多章等于 `seriesId`） |
| `isSingleAlbum` | `Boolean` | 是否为单章本子 |
| `albumIndex` / `indexTitle` | `Int` / `String` | 从 `1` 开始的章节序号与格式化标题 `第{albumIndex}話 {name}` |
| `scrambleId` | `String` | 章节图片的反混淆基准 ID |
| `pageArr` | `List<String>` | 按阅读顺序排列的图片文件名列表（如 `00001.webp`） |
| `dataOriginalDomain` | `String?` | 图片所属 CDN 域名 |
| `fromAlbum` | `JmAlbumDetail?` | 关联的所属本子实体 |
| `tags` / `author` | `List<String>` / `String` | 优先继承 `fromAlbum`，否则使用章节自身字段 |

辅助方法：`getImageDetail(index: Int): JmImageDetail`、`createImageDetails(): List<JmImageDetail>`、`getImageUrl(imgName: String): String`。

### `JmImageDetail`

单页图片描述实体：

| 字段 / 属性 | 类型 | 说明 |
| --- | --- | --- |
| `photoId` | `String` | 所属章节 ID |
| `scrambleId` | `String` | 用于计算切片数的基准 ID |
| `imageUrl` / `downloadUrl` | `String` | 图片 URL 与附带 `queryParams` 的完整下载地址 |
| `fileName` / `fileSuffix` / `filename` | `String` | 文件名（不含后缀）、后缀（如 `.webp`）与完整文件名 |
| `isGif` | `Boolean` | 是否为 `.gif` 动图（免反混淆） |
| `index` | `Int` | 页码（从 `1` 开始） |

---

## 2. 列表、首页推荐与分页

### `JmAlbumSummary`

搜索、分类、收藏夹与首页卡片通用的轻量本子摘要：

- 核心字段：`id`、`name`、`author`、`description`、`image`、`category`（`JmCategoryRef`）、`categorySub`、`tags`
- 收藏/连载/首页扩展字段：`latestEp`、`latestEpAid`、`updateAt`（时间戳）、`likes`、`liked`、`isFavorite`、`hasUpdateBadge`

### 首页与专题模型

- `JmHomePage`：`sections: List<JmPromoteSection>`、`hotTags: List<String>`
- `JmPromoteSection`：`id`、`title`、`type`（如 `"promote"`、`"serialization"`、`"category_id"`、`"latest"`）、`slug`、`moreHref`、`items: List<JmAlbumSummary>`
- `JmPromoteListPage`：`items`、`total`、`pageNumber`、`pageSize`（默认 `30`）、`pageCount`

### 搜索与收藏夹分页

- `JmSearchPage`（别名 `JmCategoryPage`）：`items`、`total`、`pageNumber`、`pageSize`（`80`）、`pageCount`、`isSingleAlbum`、`singleAlbum: JmAlbumDetail?`
- `JmFavoritePage`：`items`、`folders: List<JmFavoriteFolder>`（含 `fid`、`name`、`uid`）、`total`、`pageNumber`、`pageSize`（`20`）、`pageCount`

---

## 3. 评论、账号、点赞与签到

- `JmComment`：`commentId`、`albumId`、`userId`、`parentCommentId`、`content`（已将 `<br>` 转为换行并解码 HTML 实体）、`username`、`nickname`、`displayAuthor`、`isSpoiler`、`createdAt`、`likes`（仅 API 端返回，网页端为 `null`）、`replies: List<JmComment>`
- `JmCommentPage`：`comments`、`total`、`pageNumber`、`pageSize`（`10`）、`pageCount`、`totalCommentCount`（递归统计当前页主评+全部层级回复总数）
- `JmCommentSubmitResult`：`cid`、`message`
- `JmLoginResult`：`username`、`uid`、`email`、`coin`、`albumFavorites`、`albumFavoritesMax`、`avs`、`levelName`、`level`、`exp`、`expPercent`、`cookies` 等
- `JmLikeResult`：`success`、`message`、`status`、`likes`
- `JmDailyInfo`：同时兼容 API 端签到日历矩阵（`dailyId`、`eventName`、`currentProgress`、`threeDaysCoin`/`Exp`、`sevenDaysCoin`/`Exp`、`records: List<List<JmDailyRecordDay>>`）与网页端字段（`dateArray`、`dateMiss`、`dateEvent`、`oldStep`、`isFinishedToday`）
- `JmDailyCheckinResult`：`status: JmCheckinStatus`（`SUCCESS` / `ALREADY_CHECKED_IN`）、`message`
