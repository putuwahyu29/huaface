package com.awd.huaface

import com.awd.huaface.data.catalog.DialSwapClient
import com.awd.huaface.data.catalog.toCatalogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialSwapClientTest {

    // Compact sample in the exact shape of GET /api/public/faces
    // (verified 28 Dec 2026): one free face with author=null and relative
    // preview URLs, plus one paid face priced in VND. HuaFace is
    // free-only, so the paid face must never survive parsing.
    private val facesJson = """
        {
          "items": [
            {
              "id": "12345",
              "name": "Horizon Analog",
              "description": "Analog bersih 466x466",
              "author": null,
              "screen": "HWHD09",
              "width": 466,
              "height": 466,
              "shape": "round",
              "tags": ["analog", "minimal"],
              "categories": ["analog"],
              "language": "id",
              "size": 1234567,
              "hasAod": true,
              "xmlFace": false,
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "price": null,
              "paid": false,
              "downloadCount": 100,
              "likeCount": 5,
              "previewUrls": {
                "cover": "/api/public/faces/12345/preview/cover?v=12345",
                "icon": "/api/public/faces/12345/preview/icon?v=12345",
                "aod": "/api/public/faces/12345/preview/aod?v=12345"
              },
              "liveUrl": null,
              "groupId": "g1",
              "variants": [],
              "worksOn": [
                {"watch": "Watch GT 5", "people": 10},
                {"watch": "Watch GT 4", "people": 3}
              ]
            },
            {
              "id": "67890",
              "name": "Premium Chrono",
              "description": "Krono premium",
              "author": "Penulis Contoh",
              "screen": "HWHD09",
              "width": 466,
              "height": 466,
              "shape": "round",
              "tags": ["chrono"],
              "categories": [],
              "language": "en",
              "size": 2345678,
              "hasAod": false,
              "xmlFace": true,
              "sha256": "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
              "price": 30000,
              "paid": true,
              "downloadCount": 7,
              "likeCount": 2,
              "previewUrls": {
                "cover": "/api/public/faces/67890/preview/cover?v=67890",
                "icon": "/api/public/faces/67890/preview/icon?v=67890",
                "aod": null
              },
              "liveUrl": null,
              "groupId": null,
              "variants": [],
              "worksOn": []
            }
          ],
          "total": 5853,
          "page": 1,
          "pageSize": 24
        }
    """.trimIndent()

    @Test
    fun parsesFreeFaceWithNullAuthorAndRelativePreviews() {
        val page = DialSwapClient.parseFacesPage(facesJson).getOrThrow()

        // Server total is kept as sent (for paging) even though the paid
        // item on this mixed page was dropped.
        assertEquals(5853, page.total)
        assertEquals(1, page.page)
        assertEquals(24, page.pageSize)
        assertEquals(1, page.items.size)

        val free = page.items[0]
        assertEquals("12345", free.id)
        assertEquals("Horizon Analog", free.name)
        // Author null is kept empty, never invented; UI shows "—".
        assertEquals("", free.author)
        assertFalse(free.paid)
        assertNull(free.priceVnd)
        assertEquals(1234567L, free.sizeBytes)
        assertTrue(free.hasAod)
        assertFalse(free.xmlFace)
        assertEquals(listOf("analog"), free.categories)
        assertEquals(listOf("Watch GT 5", "Watch GT 4"), free.worksOn)
        assertEquals(
            "https://api.dialswap.shop/api/public/faces/12345/preview/cover?v=12345",
            free.coverUrl
        )
        assertEquals(
            "https://api.dialswap.shop/api/public/faces/12345/preview/icon?v=12345",
            free.iconUrl
        )
        assertEquals(
            "https://api.dialswap.shop/api/public/faces/12345/preview/aod?v=12345",
            free.aodUrl
        )
    }

    @Test
    fun mixedPageKeepsOnlyFreeFaces() {
        val page = DialSwapClient.parseFacesPage(facesJson).getOrThrow()

        // The paid "Premium Chrono" (paid=true, price=30000) is dropped;
        // only the free face remains, total untouched for paging.
        assertEquals(listOf("12345"), page.items.map { it.id })
        assertTrue(page.items.none { it.paid || (it.priceVnd ?: 0L) > 0L })
        assertEquals(5853, page.total)
    }

    @Test
    fun paidFlagOrPositivePriceAloneIsEnoughToDropFace() {
        val json = """
            {
              "items": [
                {"id": "free1", "name": "Gratis", "paid": false, "price": null},
                {"id": "paidFlag", "name": "Berbayar", "paid": true, "price": null},
                {"id": "paidPrice", "name": "Berharga", "paid": false, "price": 30000}
              ],
              "total": 3,
              "page": 1,
              "pageSize": 24
            }
        """.trimIndent()

        val page = DialSwapClient.parseFacesPage(json).getOrThrow()

        assertEquals(listOf("free1"), page.items.map { it.id })
        assertEquals(3, page.total)
    }

    @Test
    fun freeFaceCatalogEntryHasVerifiedDownloadUrl() {
        val free = DialSwapClient.parseFacesPage(facesJson).getOrThrow().items[0]
        val entry = free.toCatalogEntry()

        assertEquals("12345", entry.id)
        assertEquals("Horizon Analog", entry.title)
        assertEquals("", entry.author)
        assertEquals("", entry.version)
        assertEquals("HWHD09", entry.screen)
        assertEquals(listOf("Watch GT 5", "Watch GT 4"), entry.models)
        assertEquals("analog", entry.category)
        assertEquals(1234567L, entry.sizeBytes)
        assertEquals(free.coverUrl, entry.previewUrl)
        assertEquals(
            "https://api.dialswap.shop/api/public/faces/12345/download",
            entry.downloadUrl
        )
        assertEquals(free.sha256, entry.sha256)
        assertTrue(entry.hasAod)
    }

    @Test
    fun paidFaceCatalogEntryCannotBeDownloaded() {
        // Paid faces are filtered out while parsing; if one ever reached
        // this mapping anyway, it still must not be downloadable.
        val free = DialSwapClient.parseFacesPage(facesJson).getOrThrow().items[0]
        val paid = free.copy(paid = true, priceVnd = 30000L, categories = emptyList())
        val entry = paid.toCatalogEntry()

        assertEquals("", entry.downloadUrl)
        assertEquals("DialSwap", entry.category)
    }

    @Test
    fun parsesCategories() {
        val json = """
            [
              {"slug": "analog", "name": "Analog", "count": 5607},
              {"slug": "digital", "name": "Digital", "count": 321}
            ]
        """.trimIndent()

        val categories = DialSwapClient.parseCategories(json).getOrThrow()

        assertEquals(2, categories.size)
        assertEquals("analog", categories[0].slug)
        assertEquals("Analog", categories[0].name)
        assertEquals(5607, categories[0].count)
    }

    @Test
    fun favoritesSnapshotRoundTrips() {
        val faces = DialSwapClient.parseFacesPage(facesJson).getOrThrow().items

        val restored = DialSwapClient.parseFaces(DialSwapClient.serializeFaces(faces))

        assertEquals(faces, restored)
        assertEquals(emptyList<Any>(), DialSwapClient.parseFaces(""))
        assertEquals(emptyList<Any>(), DialSwapClient.parseFaces("{broken"))
    }

    @Test
    fun favoritesSnapshotDropsPaidFaces() {
        // A snapshot written before the free-only rule (here: the raw mixed
        // page) restores only its free faces.
        val restored = DialSwapClient.parseFaces(facesJson)

        assertEquals(listOf("12345"), restored.map { it.id })
        assertTrue(restored.none { it.paid || (it.priceVnd ?: 0L) > 0L })
    }

    @Test
    fun facePageUrlUsesLanguageSegment() {
        val face = DialSwapClient.parseFacesPage(facesJson).getOrThrow().items[0]

        assertEquals("https://dialswap.shop/id/faces/12345/", DialSwapClient.facePageUrl(face, "id"))
        assertEquals("https://dialswap.shop/en/faces/12345/", DialSwapClient.facePageUrl(face, "en"))
        assertEquals("https://dialswap.shop/id/faces/12345/", DialSwapClient.facePageUrl(face, "vi"))
    }

    @Test
    fun invalidJsonReturnsFailure() {
        assertTrue(DialSwapClient.parseFacesPage("{broken json").isFailure)
        assertTrue(DialSwapClient.parseCategories("{broken json").isFailure)
    }
}
