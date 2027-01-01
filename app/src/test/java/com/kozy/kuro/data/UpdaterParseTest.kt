package com.kozy.kuro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterParseTest {

    @Test
    fun picksVersionedReleaseApkFromLatestRelease() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/KozyPy/kuro-android/releases/tag/v1.2.0",
              "assets": [
                {"name": "app-debug.apk", "browser_download_url": "https://example.test/app-debug.apk", "size": 100},
                {"name": "app-release.apk", "browser_download_url": "https://example.test/app-release.apk", "size": 200},
                {"name": "kuro-release-v1.2.0.apk", "browser_download_url": "https://example.test/kuro-release-v1.2.0.apk", "size": 300}
              ]
            }
        """.trimIndent()
        val info = Updater.parseLatestRelease(json)
        assertNotNull(info)
        assertEquals("1.2.0", info!!.versionName)
        assertEquals("v1.2.0", info.tagName)
        assertEquals("https://example.test/kuro-release-v1.2.0.apk", info.apkUrl)
        assertEquals(300L, info.sizeBytes)
        assertEquals("https://github.com/KozyPy/kuro-android/releases/tag/v1.2.0", info.releaseUrl)
    }

    @Test
    fun fallsBackToAppReleaseApk() {
        val json = """
            {
              "tag_name": "v1.0.4",
              "assets": [
                {"name": "app-debug.apk", "browser_download_url": "https://example.test/app-debug.apk", "size": 100},
                {"name": "app-release.apk", "browser_download_url": "https://example.test/app-release.apk", "size": 200}
              ]
            }
        """.trimIndent()
        val info = Updater.parseLatestRelease(json)!!
        assertEquals("1.0.4", info.versionName)
        assertEquals("https://example.test/app-release.apk", info.apkUrl)
        assertEquals(Updater.FALLBACK_RELEASE_URL, info.releaseUrl)
    }

    @Test
    fun parsesBackendUpdatePayloadAsMandatoryByDefault() {
        val json = """
            {
              "version": "1.2.0",
              "tagName": "v1.2.0",
              "apkUrl": "https://example.test/kuro-release-v1.2.0.apk",
              "sizeBytes": 300,
              "releaseUrl": "https://github.com/KozyPy/kuro-android/releases/tag/v1.2.0",
              "mandatory": true
            }
        """.trimIndent()
        val info = Updater.parseBackendRelease(json)
        assertNotNull(info)
        assertEquals("1.2.0", info!!.versionName)
        assertEquals("v1.2.0", info.tagName)
        assertEquals("https://example.test/kuro-release-v1.2.0.apk", info.apkUrl)
        assertEquals(300L, info.sizeBytes)
        assertEquals(true, info.mandatory)
        assertNull(Updater.parseBackendRelease("""{"version":"1.2.0"}"""))
        assertNull(Updater.parseBackendRelease("not json"))
    }

    @Test
    fun ignoresDebugOnlyReleasesAndBadJson() {
        val debugOnly = """
            {"tag_name": "v9.9.9", "assets": [{"name": "app-debug.apk", "browser_download_url": "https://example.test/app-debug.apk", "size": 1}]}
        """.trimIndent()
        assertNull(Updater.parseLatestRelease(debugOnly))
        assertNull(Updater.parseLatestRelease("not json"))
        assertNull(Updater.parseLatestRelease("{\"assets\": []}"))
        assertNull(Updater.parseLatestRelease("{\"tag_name\": \"\"}"))
    }
}
