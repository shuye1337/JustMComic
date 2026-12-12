# 加解密与图片反混淆还原（Crypto & ImageDecoder）

---

## 1. 移动端 API 签名与解密（[`JmCrypto`](../app/src/main/java/com/justmcomic/jm/JmCrypto.kt)）

禁漫移动端接口基于 **时间戳签名 + AES-256-ECB 响应加密**。

### 请求头签名

```kotlin
val (token, tokenParam) = JmCrypto.tokenAndTokenParam(
    ts = timestampSeconds,
    version = "2.1.15",
    secret = JmConstants.APP_TOKEN_SECRET, // 普通接口: "185Hcomic3PAPP7R"
)
// tokenParam = "{ts},{version}"
// token = md5Hex("{ts}{secret}")
```

- `/chapter_view_template`（获取 `scrambleId`）使用密钥 `APP_TOKEN_SECRET_2`（`"18comicAPPContent"`）与实时时间戳。
- `/setting` 使用 `APP_TOKEN_SECRET` 与实时时间戳；其余接口在开启 `useFixedTimestamp` 时复用首次生成的 `(ts, token, tokenParam)` 缓存。

### 响应体解密

移动端接口返回外层明文 JSON `{"code": 200, "data": "<Base64密文>"}`：

1. 将 `data` 去除空白后 Base64 解码（使用 `kotlin.io.encoding.Base64`，兼容 `minSdk = 24`）。
2. 计算 32 字节 UTF-8 密钥：`md5Hex("${ts}${secret}")`。
3. 使用 `AES/ECB/NoPadding` 解密后，根据最后一个字节值移除 PKCS#7 填充，UTF-8 解码得到明文 JSON。
4. TOS 域名服务器列表（`newsvr-2025.txt`）使用 `ts = ""` 与密钥 `API_DOMAIN_SERVER_SECRET`（`"diosfjckwpqpdfjkvnqQjsik"`）按同一算法解密。

---

## 2. 图片反混淆还原（[`JmImageDecoder`](../app/src/main/java/com/justmcomic/jm/JmImageDecoder.kt)）

### 分割数 `num` 计算规则

1. 若为 `.gif` 动图，或 `photoId < scrambleId`，返回 `0`（无需还原）。
2. 若 `photoId < 268850`，固定返回 `10`。
3. 若 `photoId >= 268850`：
   - 取模基数 `modBase`：`photoId < 421926` 为 `10`，否则为 `8`。
   - 计算 `md5Hex("${photoId}${filenameWithoutExt}")`，取最后一个字符的 ASCII 码 `lastCharCode`。
   - 分割数 `num = (lastCharCode % modBase) * 2 + 2`（偶数，范围 `2..20` 或 `2..16`）。

### 条带重排算法

将原图垂直等分为 `num` 份（余数 `over = height % num`，基础条带高度 `baseMove = height / num`），**从原图底部向上逐条截取**并**从目标图顶部向下顺序绘制**：

- 第 `0` 条（最底段，含余数）：源区域 `srcY = height - baseMove - over`，高度 `baseMove + over`，绘制到 `dstY = 0`。
- 第 `i` 条（`i > 0`）：源区域 `srcY = height - baseMove * (i + 1) - over`，高度 `baseMove`，绘制到 `dstY = baseMove * i + over`。

### 在客户端中使用

```kotlin
// 方式 1：直接通过 JmClient 拉取并解码为 Android Bitmap
val bitmap = client.fetchDecodedImage(imageDetail)

// 方式 2：获取还原后的编码字节（适合自定义缓存或 Coil/ImageLoader 集成）
val bytes = client.fetchDecodedImageBytes(
    image = imageDetail,
    outputFormat = Bitmap.CompressFormat.PNG,
)

// 方式 3：对本地已有字节手动还原
val splitCount = JmImageDecoder.calculateSplitCount(imageDetail)
val localBitmap = JmImageDecoder.decodeBytesToBitmap(rawBytes, splitCount)
```
