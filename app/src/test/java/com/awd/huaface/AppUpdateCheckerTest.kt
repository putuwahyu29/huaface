package com.awd.huaface

import com.awd.huaface.data.update.AppUpdateChecker
import com.awd.huaface.data.update.SemVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun semVerParsesAndComparesCorrectly() {
        val v100 = SemVer.parse("1.0.0")!!
        val v101 = SemVer.parse("v1.0.1")!!
        val v110 = SemVer.parse("1.1.0")!!
        val v200 = SemVer.parse("v2.0.0")!!
        val v100Beta = SemVer.parse("1.0.0-beta.1")!!
        val v100Beta2 = SemVer.parse("1.0.0-beta.2")!!

        assertTrue(v101 > v100)
        assertTrue(v110 > v101)
        assertTrue(v200 > v110)
        assertTrue(v100 > v100Beta)
        assertTrue(v100Beta2 > v100Beta)
        assertEquals(0, v100.compareTo(SemVer.parse("v1.0.0")!!))
        assertNull(SemVer.parse("not-a-version"))
    }

    @Test
    fun parseReleaseJsonExtractsApkAsset() {
        val json = """
            {
              "tag_name": "v1.0.1",
              "name": "HuaFace Studio v1.0.1",
              "body": "- Perbaikan koneksi BLE\n- Update ikon",
              "html_url": "https://github.com/putuwahyu29/huaface/releases/tag/v1.0.1",
              "draft": false,
              "assets": [
                {
                  "name": "huaface-v1.0.1-universal-release.apk",
                  "size": 17825792,
                  "browser_download_url": "https://github.com/putuwahyu29/huaface/releases/download/v1.0.1/huaface-v1.0.1-universal-release.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateChecker.parseReleaseJson(json)
        assertNotNull(release)
        assertEquals("v1.0.1", release!!.tagName)
        assertEquals("huaface-v1.0.1-universal-release.apk", release.apkFileName)
        assertEquals(17825792L, release.apkSizeBytes)
        assertEquals(
            "https://github.com/putuwahyu29/huaface/releases/download/v1.0.1/huaface-v1.0.1-universal-release.apk",
            release.preferredDownloadUrl
        )
    }

    @Test
    fun parseReleaseJsonRejectsUntrustedDownloadHost() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://evil.example/release",
              "assets": [
                {
                  "name": "app.apk",
                  "browser_download_url": "http://evil.example/app.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateChecker.parseReleaseJson(json)
        assertNotNull(release)
        assertNull(release!!.apkDownloadUrl)
        assertEquals(AppUpdateChecker.RELEASES_URL, release.releasePageUrl)
        assertFalse(AppUpdateChecker.isAllowedGitHubHttps("https://evil.example/app.apk"))
        assertFalse(AppUpdateChecker.isAllowedGitHubHttps("http://github.com/putuwahyu29/huaface"))
        assertTrue(AppUpdateChecker.isAllowedGitHubHttps("https://github.com/putuwahyu29/huaface/releases"))
    }
}
