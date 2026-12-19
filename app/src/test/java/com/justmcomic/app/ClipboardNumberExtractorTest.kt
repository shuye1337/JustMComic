package com.justmcomic.app

import com.justmcomic.app.ui.common.ClipboardExplosionSegment
import com.justmcomic.app.ui.common.ClipboardNumberExtractor
import com.justmcomic.jm.JmTextParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardNumberExtractorTest {

    @Test
    fun `hasAnyDigit detects ascii, full-width, chinese, and circled digits`() {
        assertFalse(ClipboardNumberExtractor.hasAnyDigit(null))
        assertFalse(ClipboardNumberExtractor.hasAnyDigit(""))
        assertFalse(ClipboardNumberExtractor.hasAnyDigit("没有任何数字ABC"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("车号 427413"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("全角４"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("小写汉字三"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("大写肆"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("圆圈⑨"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("〇"))
        assertTrue(ClipboardNumberExtractor.hasAnyDigit("两"))
    }

    @Test
    fun `extract normalizes mixed numeral systems and defaults only to first six ascii digits`() {
        val sample = "拿去吧：四二⑦肆一三，备用9８〇"
        val result = ClipboardNumberExtractor.extract(sample)

        assertTrue(result.hasDigits)
        assertEquals(9, result.digits.size)
        assertEquals("427413980", result.digits.joinToString("") { it.digit.toString() })
        // Only ASCII 0-9 are selected by default.
        assertEquals("9", result.assembleDigits(result.defaultSelectedIds))
        assertTrue(result.segments.any { it is ClipboardExplosionSegment.Text })
        assertEquals(9, result.segments.count { it is ClipboardExplosionSegment.Digit })

        val mixedWithAscii = ClipboardNumberExtractor.extract("①二三42741398")
        assertEquals("12342741398", mixedWithAscii.digits.joinToString("") { it.digit.toString() })
        assertEquals("427413", mixedWithAscii.assembleDigits(mixedWithAscii.defaultSelectedIds))
    }

    @Test
    fun `extract supports traditional uppercase numerals and circled zero`() {
        val result = ClipboardNumberExtractor.extract("貳參陸兩⓪①⑨")
        assertEquals("2362019", result.digits.joinToString("") { it.digit.toString() })
        assertEquals("", result.assembleDigits(result.defaultSelectedIds))
    }

    @Test
    fun `assembleDigits respects arbitrary user selection in original order`() {
        val result = ClipboardNumberExtractor.extract("12a34b56c78")
        assertEquals("1358", result.assembleDigits(setOf(0, 2, 4, 7)))
        assertEquals("", result.assembleDigits(emptySet()))
    }

    @Test
    fun `parseApiNovelPage parses object and array payloads`() {
        val objJson = Json.parseToJsonElement(
            """
            {
              "total": 2,
              "list": [
                {
                  "id": "101",
                  "name": "测试小说 &amp; 标题",
                  "author": "作者A",
                  "image": "https://cdn.example.com/novel/101.jpg",
                  "last_chapter_title": "第3章"
                }
              ]
            }
            """.trimIndent()
        )
        val parsedObj = JmTextParser.parseApiNovelPage(objJson)
        assertEquals(2, parsedObj.total)
        assertEquals(1, parsedObj.items.size)
        assertEquals("101", parsedObj.items[0].id)
        assertEquals("测试小说 & 标题", parsedObj.items[0].name)
        assertEquals("第3章", parsedObj.items[0].latestEp)
        assertEquals("https://cdn.example.com/novel/101.jpg", parsedObj.items[0].image)

        val arrJson = Json.parseToJsonElement(
            """[{"id":"202","title":"数组小说","author":"B"}]"""
        )
        val parsedArr = JmTextParser.parseApiNovelPage(arrJson)
        assertEquals(1, parsedArr.total)
        assertEquals("数组小说", parsedArr.items[0].name)
    }
}
