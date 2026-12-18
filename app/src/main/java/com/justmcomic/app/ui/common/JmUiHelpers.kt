package com.justmcomic.app.ui.common

import com.justmcomic.jm.JmCategory
import com.justmcomic.jm.JmFavoriteOrderBy
import com.justmcomic.jm.JmOrderBy
import com.justmcomic.jm.JmSearchTarget
import com.justmcomic.jm.JmSerializationType
import com.justmcomic.jm.JmSubCategory
import com.justmcomic.jm.JmTextParser
import com.justmcomic.jm.JmTimeRange
import java.util.Calendar

object JmDisplayLabels {

    fun categoryLabel(category: JmCategory): String = when (category) {
        JmCategory.ALL -> "全部"
        JmCategory.DOUJIN -> "同人"
        JmCategory.SINGLE -> "单本"
        JmCategory.SHORT -> "短篇"
        JmCategory.ANOTHER -> "其他"
        JmCategory.HANMAN -> "韩漫"
        JmCategory.MEIMAN -> "美漫"
        JmCategory.ANOTHER_COSPLAY -> "Cosplay"
        JmCategory.DOUJIN_COSPLAY -> "Cosplay(旧)"
        JmCategory.THREE_D -> "3D"
        JmCategory.ENGLISH_SITE -> "英文站"
    }

    fun subCategoryLabel(sub: String?): String = when (sub) {
        null -> "全部子分类"
        JmSubCategory.CHINESE -> "汉化"
        JmSubCategory.JAPANESE -> "日文"
        JmSubCategory.NO_MOSAIC -> "去码"
        JmSubCategory.COLORING -> "上色"
        JmSubCategory.ANOTHER_OTHER -> "其他"
        JmSubCategory.ANOTHER_3D -> "3D"
        JmSubCategory.ANOTHER_COSPLAY -> "Cosplay"
        JmSubCategory.DOUJIN_CG -> "CG画集"
        JmSubCategory.SINGLE_YOUTH -> "青春"
        JmSubCategory.MEIMAN_18SCAN -> "18scan"
        JmSubCategory.MEIMAN_MANHWA -> "Manhwa"
        JmSubCategory.MEIMAN_COMIC -> "Comic"
        JmSubCategory.MEIMAN_IRODORI -> "Irodori"
        JmSubCategory.MEIMAN_FAKKU -> "Fakku"
        else -> sub
    }

    val allSubCategories: List<String?> = listOf(
        null,
        JmSubCategory.CHINESE,
        JmSubCategory.JAPANESE,
        JmSubCategory.NO_MOSAIC,
        JmSubCategory.COLORING,
        JmSubCategory.DOUJIN_CG,
        JmSubCategory.SINGLE_YOUTH,
        JmSubCategory.ANOTHER_3D,
        JmSubCategory.ANOTHER_COSPLAY,
        JmSubCategory.ANOTHER_OTHER,
    )

    fun subCategoriesFor(category: JmCategory, isApiMode: Boolean): List<String?> = when (category) {
        JmCategory.DOUJIN -> listOf(
            null,
            JmSubCategory.CHINESE,
            JmSubCategory.JAPANESE,
            JmSubCategory.DOUJIN_CG,
            JmSubCategory.NO_MOSAIC,
            JmSubCategory.COLORING,
        )
        JmCategory.SINGLE -> listOf(
            null,
            JmSubCategory.CHINESE,
            JmSubCategory.JAPANESE,
            JmSubCategory.SINGLE_YOUTH,
            JmSubCategory.NO_MOSAIC,
            JmSubCategory.COLORING,
        )
        JmCategory.SHORT -> listOf(
            null,
            JmSubCategory.CHINESE,
            JmSubCategory.JAPANESE,
            JmSubCategory.NO_MOSAIC,
            JmSubCategory.COLORING,
        )
        JmCategory.HANMAN -> listOf(null, JmSubCategory.CHINESE)
        JmCategory.ANOTHER -> listOf(
            null,
            JmSubCategory.ANOTHER_OTHER,
            JmSubCategory.ANOTHER_3D,
            JmSubCategory.ANOTHER_COSPLAY,
        )
        JmCategory.MEIMAN -> if (isApiMode) {
            listOf(
                null,
                JmSubCategory.MEIMAN_18SCAN,
                JmSubCategory.MEIMAN_MANHWA,
                JmSubCategory.MEIMAN_COMIC,
                JmSubCategory.MEIMAN_OTHER,
                JmSubCategory.MEIMAN_IRODORI,
                JmSubCategory.MEIMAN_FAKKU,
            )
        } else {
            listOf(
                null,
                JmSubCategory.MEIMAN_18SCAN,
                JmSubCategory.MEIMAN_MANHWA,
                JmSubCategory.MEIMAN_COMIC,
                JmSubCategory.MEIMAN_OTHER,
            )
        }
        else -> listOf(null)
    }

    fun orderByLabel(orderBy: JmOrderBy): String = when (orderBy) {
        JmOrderBy.LATEST -> "最新上传"
        JmOrderBy.OLD -> "最旧上传"
        JmOrderBy.VIEW -> "最多观看"
        JmOrderBy.PICTURE -> "最多图片"
        JmOrderBy.LIKE -> "最多喜欢"
        JmOrderBy.SCORE -> "最高评分"
        JmOrderBy.COMMENT -> "最多评论"
    }

    fun availableOrders(isApiMode: Boolean): List<JmOrderBy> = if (isApiMode) {
        listOf(JmOrderBy.LATEST, JmOrderBy.OLD, JmOrderBy.VIEW, JmOrderBy.PICTURE, JmOrderBy.LIKE)
    } else {
        listOf(JmOrderBy.LATEST, JmOrderBy.VIEW, JmOrderBy.PICTURE, JmOrderBy.LIKE, JmOrderBy.SCORE, JmOrderBy.COMMENT)
    }

    fun timeRangeLabel(time: JmTimeRange): String = when (time) {
        JmTimeRange.ALL -> "全部时间"
        JmTimeRange.TODAY -> "今日"
        JmTimeRange.WEEK -> "本周"
        JmTimeRange.MONTH -> "本月"
    }

    fun searchTargetLabel(target: JmSearchTarget): String = when (target) {
        JmSearchTarget.SITE -> "全站"
        JmSearchTarget.WORK -> "作品"
        JmSearchTarget.AUTHOR -> "作者"
        JmSearchTarget.TAG -> "标签"
        JmSearchTarget.ACTOR -> "角色"
    }

    fun serializationTypeLabel(type: JmSerializationType): String = when (type) {
        JmSerializationType.ALL -> "全部"
        JmSerializationType.MANGA -> "日漫"
        JmSerializationType.HANMAN -> "韩漫"
    }

    fun favoriteOrderByLabel(orderBy: JmFavoriteOrderBy): String = when (orderBy) {
        JmFavoriteOrderBy.FAVORITE_TIME -> "收藏时间"
        JmFavoriteOrderBy.UPDATE_TIME -> "更新时间"
    }

    /**
     * Weekdays 1..7 (Mon..Sun) + 0 (Completed), matching JmClient.getSerialization(date).
     */
    val serializationDays: List<Pair<Int, String>> = listOf(
        1 to "周一",
        2 to "周二",
        3 to "周三",
        4 to "周四",
        5 to "周五",
        6 to "周六",
        7 to "周日",
        0 to "已完结",
    )

    fun todaySerializationDay(): Int {
        return when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }
}

object SearchQueryParser {
    fun extractDirectAlbumId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { JmTextParser.parseToJmId(trimmed) }.getOrNull()
    }
}
