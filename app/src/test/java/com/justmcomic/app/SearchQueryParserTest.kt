package com.justmcomic.app

import com.justmcomic.app.ui.common.SearchQueryParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryParserTest {

    @Test
    fun `extractDirectAlbumId parses numeric ids, JM prefixes, and URLs`() {
        assertEquals("427413", SearchQueryParser.extractDirectAlbumId("427413"))
        assertEquals("427413", SearchQueryParser.extractDirectAlbumId("  JM427413 "))
        assertEquals("427413", SearchQueryParser.extractDirectAlbumId("jm427413"))
        assertEquals("427413", SearchQueryParser.extractDirectAlbumId("https://18comic.vip/album/427413/title"))
        assertEquals("12345", SearchQueryParser.extractDirectAlbumId("https://18comic.vip/photo/12345"))
    }

    @Test
    fun `extractDirectAlbumId returns null for normal search keywords`() {
        assertNull(SearchQueryParser.extractDirectAlbumId(""))
        assertNull(SearchQueryParser.extractDirectAlbumId("   "))
        assertNull(SearchQueryParser.extractDirectAlbumId("+MANA +无修正"))
        assertNull(SearchQueryParser.extractDirectAlbumId("JM"))
    }
}
