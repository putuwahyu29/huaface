package com.awd.huaface

import com.awd.huaface.data.catalog.CatalogRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRepositoryTest {

    @Test
    fun parsesSampleObjectCatalog() {
        val source = "https://raw.githubusercontent.com/user/repo/main/catalog.json"
        val result = CatalogRepository.parseCatalogJson(CatalogRepository.SAMPLE_CATALOG_JSON, source)
        assertTrue(result.isSuccess)

        val feed = result.getOrThrow()
        assertEquals("Koleksi Watchface Huawei Saya", feed.name)
        assertEquals("2026-12-28", feed.updatedAt)
        assertEquals(source, feed.sourceUrl)
        assertEquals(2, feed.items.size)

        val first = feed.items[0]
        assertEquals("horizon-gt5", first.id)
        assertEquals("Horizon Teal GT5", first.title)
        assertEquals("HWHD09", first.screen)
        assertEquals(listOf("GT 5", "GT 4", "GT 3"), first.models)
        assertEquals(1843200L, first.sizeBytes)
        assertTrue(first.previewUrl!!.endsWith("horizon-gt5.jpg"))
    }

    @Test
    fun parsesRawArrayCatalogWithAlternativeKeys() {
        val raw = """
            [
              {
                "name": "Cyber Fit 3",
                "url": "https://example.com/cyber.hwt",
                "preview": "https://example.com/cyber.jpg",
                "screen": "HWHD13",
                "size": 950000
              }
            ]
        """.trimIndent()
        val result = CatalogRepository.parseCatalogJson(raw, "https://example.com/list.json")
        assertTrue(result.isSuccess)
        val feed = result.getOrThrow()
        assertEquals("Katalog Watchface", feed.name)
        assertEquals(1, feed.items.size)
        assertEquals("Cyber Fit 3", feed.items[0].title)
        assertEquals("cyber_fit_3_0", feed.items[0].id)
        assertEquals("https://example.com/cyber.hwt", feed.items[0].downloadUrl)
        assertEquals("https://example.com/cyber.jpg", feed.items[0].previewUrl)
        assertEquals("HWHD13", feed.items[0].screen)
        assertEquals(950000L, feed.items[0].sizeBytes)
    }

    @Test
    fun skipsEntriesMissingDownloadUrl() {
        val raw = """
            {
              "title": "Test",
              "watchfaces": [
                { "title": "Invalid No URL" },
                { "title": "Valid Face", "downloadUrl": "https://example.com/valid.hwt" }
              ]
            }
        """.trimIndent()
        val feed = CatalogRepository.parseCatalogJson(raw, "https://example.com/cat.json").getOrThrow()
        assertEquals("Test", feed.name)
        assertEquals(1, feed.items.size)
        assertEquals("Valid Face", feed.items[0].title)
        assertNull(feed.items[0].previewUrl)
    }

    @Test
    fun returnsFailureOnInvalidJson() {
        val result = CatalogRepository.parseCatalogJson("{broken json", "https://example.com/bad.json")
        assertTrue(result.isFailure)
    }
}
