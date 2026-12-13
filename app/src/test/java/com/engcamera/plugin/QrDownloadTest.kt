package com.engcamera.plugin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class QrDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val api = "https://api.github.com/repos/diulilaomu/CatScan/releases/latest"
    private val prefix = "https://github.com/diulilaomu/CatScan/releases/download/v4.3.6/"
    private val name = "app-arm64-v8a-release.apk"
    private val bytes = ByteArray(96 * 1024) { (it % 237).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val release = QrRelease("4.3.6", "arm64-v8a", bytes.size.toLong(), sha, prefix + name)
    private val target get() = folder.root.resolve("download.apk")

    private open class Response(
        url: URL,
        val data: ByteArray = byteArrayOf(),
        val status: Int = 200,
        val redirect: String? = null,
        val advertised: Long = -1,
    ) : HttpURLConnection(url) {
        override fun getResponseCode() = status
        override fun getHeaderField(key: String?) = if (key == "Location") redirect else null
        override fun getContentLengthLong() = advertised
        override fun getInputStream(): InputStream = data.inputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    private fun asset(
        file: String,
        digest: String? = "sha256:$sha",
        state: String = "uploaded",
        size: Long = bytes.size.toLong(),
    ) = """{"name":"$file","state":"$state","size":$size,"digest":${digest?.let { "\"$it\"" }},"browser_download_url":"$prefix$file"}"""

    private fun json(vararg assets: String) =
        """{"tag_name":"v4.3.6","draft":false,"prerelease":false,"body":"支持工程水印相机离线识别。","assets":[${assets.joinToString(",")}]}""".toByteArray()

    private fun metadata(vararg assets: String, transform: (String) -> String = { it }) = QrReleaseClient(open = { url ->
        assertEquals(api, url.toString())
        Response(url, transform(json(*assets).decodeToString()).toByteArray())
    })

    @Test fun catScanUsesDeviceAbiOrderThenUniversal() = runBlocking {
        val client = metadata(
            asset("app-universal-release.apk", size = 207_662_635),
            asset("app-armeabi-v7a-release.apk"),
            asset("app-x86_64-release.apk", state = "starter"),
            asset(name),
            asset("app-x86-debug.apk"),
        )
        assertEquals(release, client.latest(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("armeabi-v7a", client.latest(listOf("armeabi-v7a", "arm64-v8a")).abi)
        val fallback = client.latest(listOf("x86_64", "x86"))
        assertEquals("universal", fallback.abi)
        assertEquals(207_662_635L, fallback.size)
        assertEquals(prefix + "app-universal-release.apk", fallback.downloadUrl)
    }

    @Test fun requiresStableVersionNewerThan435RegardlessOfReleaseNotes() {
        for ((old, new) in listOf(
            "v4.3.6" to "v4.3.5", "v4.3.6" to "v4.2.99", "v4.3.6" to "v4.3.6-rc1",
            "\"draft\":false" to "\"draft\":true", "\"prerelease\":false" to "\"prerelease\":true",
        )) {
            val client = metadata(asset(name)) { it.replace(old, new) }
            assertThrows(QrReleaseNotFoundException::class.java) {
                runBlocking { client.latest(listOf("arm64-v8a")) }
            }
        }
        for (tag in listOf("v4.3.10", "4.4.0", "v5.0.0")) {
            val client = metadata(asset(name)) { it.replace("v4.3.6", tag).replace("支持工程水印相机离线识别。", "") }
            val picked = runBlocking { client.latest(listOf("arm64-v8a")) }
            assertEquals(tag.removePrefix("v"), picked.version)
        }
    }

    @Test fun compareNumericVersionsBeforeCheckingApkMetadata() {
        assertTrue(newerCatScan("4.3.10", "4.3.9"))
        assertTrue(newerCatScan("4.4.0", "4.3.99"))
        assertFalse(newerCatScan("4.3.6", "4.3.6"))
        assertFalse(newerCatScan("4.3.6", "4.3.12"))
        assertFalse(newerCatScan("4.3.6-rc", null))
    }

    @Test fun onlyExactCatScanAssetLinksAndSizesUpTo320MiBAreAccepted() {
        val maximum = 320L * 1024 * 1024
        val accepted = runBlocking { metadata(asset(name, size = maximum)).latest(listOf("arm64-v8a")) }
        assertEquals(maximum, accepted.size)
        for (client in listOf(
            metadata(asset(name, size = maximum + 1)),
            metadata(asset(name)) { it.replace(prefix, prefix.replace("CatScan", "other")) },
            metadata(asset(name)) { it.replace(prefix, prefix.replace("v4.3.6", "v4.3.7")) },
            metadata(asset(name)) { it.replace(prefix, prefix + "../") },
        )) {
            assertThrows(QrIntegrityException::class.java) {
                runBlocking { client.latest(listOf("arm64-v8a")) }
            }
        }
    }

    @Test fun sha256SidecarIsUsedOnlyWhenNoDigestAndMustMatchName() {
        fun sidecar(filename: String) = QrReleaseClient(open = { url ->
            val body = when (url.toString()) {
                api -> json(asset(name, null), asset("$name.sha256"))
                prefix + name + ".sha256" -> "${sha.uppercase()}  $filename\r\n".toByteArray()
                else -> error("Unexpected request")
            }
            Response(url, body)
        })
        assertEquals(release, runBlocking { sidecar(name).latest(listOf("arm64-v8a")) })
        assertThrows(QrIntegrityException::class.java) {
            runBlocking { sidecar("other.apk").latest(listOf("arm64-v8a")) }
        }
        for (digest in listOf("md5:$sha", "sha256:abc", null)) {
            assertThrows(QrIntegrityException::class.java) {
                runBlocking { metadata(asset(name, digest)).latest(listOf("arm64-v8a")) }
            }
        }
    }

    @Test fun missingReleaseOrIncompatibleAbiDiffersFromNetworkFailure() {
        assertThrows(QrReleaseNotFoundException::class.java) {
            runBlocking { metadata(asset(name)).latest(listOf("x86")) }
        }
        val missing = QrReleaseClient(open = { Response(it, status = 404) })
        assertThrows(QrReleaseNotFoundException::class.java) { runBlocking { missing.latest(emptyList()) } }
        val busy = QrReleaseClient(open = { Response(it, status = 503) })
        val error = assertThrows(IOException::class.java) { runBlocking { busy.latest(emptyList()) } }
        assertFalse(error is QrReleaseNotFoundException)
    }

    @Test fun redirectedDownloadReportsSpeedAndWritesOnlyAfterVerification() = runBlocking {
        var clock = 0L
        var requests = 0
        val destination = "https://release-assets.githubusercontent.com/github-production-release-asset/file?token=test"
        val client = QrReleaseClient(
            open = { url ->
                requests++
                when (url.toString()) {
                    prefix + name -> Response(url, status = 302, redirect = destination)
                    destination -> Response(url, bytes)
                    else -> error("Unexpected request")
                }
            },
            now = { clock += 500_000_000L; clock },
        )
        val reports = mutableListOf<Pair<Long, Long>>()
        client.download(release, target) { count, rate ->
            assertFalse(target.exists())
            reports += count to rate
        }
        assertEquals(2, requests)
        assertEquals(listOf(0L to 0L, 32768L to 65536L, 65536L to 65536L, 98304L to 65536L), reports)
        assertArrayEquals(bytes, target.readBytes())
        assertEquals(listOf(target), folder.root.listFiles()!!.toList())
    }

    @Test fun redirectsRejectHttpThirdPartyUnexpectedPortAndCredentials() {
        for (url in listOf(
            "http://github.com/bad", "https://github.com.invalid/a",
            "https://github.com:80/a", "https://unexpected@github.com/a",
            "https://github.com/other/repo/releases/download/v4.3.6/$name",
            "https://release-assets.githubusercontent.com.invalid/a",
        )) {
            var opened = 0
            val client = QrReleaseClient(open = { opened++; Response(it, status = 307, redirect = url) })
            assertThrows(QrIntegrityException::class.java) {
                runBlocking { client.download(release, target) { _, _ -> } }
            }
            assertEquals(1, opened)
            assertTrue(folder.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun corruptTruncatedOversizedOrUntrustedInputPreservesExistingApk() {
        target.writeText("previous")
        for (bad in listOf(bytes.copyOf(bytes.size - 1), bytes + 1, ByteArray(bytes.size))) {
            val client = QrReleaseClient(open = { Response(it, bad) })
            assertThrows(QrIntegrityException::class.java) {
                runBlocking { client.download(release, target) { _, _ -> } }
            }
            assertEquals("previous", target.readText())
            assertEquals(listOf(target), folder.root.listFiles()!!.toList())
        }
        val untrusted = release.copy(downloadUrl = "https://github.com/other/repo/plugin.apk")
        val client = QrReleaseClient(open = { error("Untrusted URL should not be opened") })
        for (bad in listOf(
            untrusted, release.copy(size = 0), release.copy(size = 320L * 1024 * 1024 + 1),
            release.copy(version = "4.3.5"), release.copy(abi = "x86"),
        )) {
            assertThrows(QrIntegrityException::class.java) {
                runBlocking { client.download(bad, target) { _, _ -> } }
            }
        }
    }

    @Test fun cancellationDisconnectsBlockedReadAndRemovesTemporaryFile() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val disconnected = CountDownLatch(1)
        val client = QrReleaseClient(open = { url ->
            object : Response(url) {
                override fun getInputStream() = object : InputStream() {
                    override fun read(): Int {
                        started.complete(Unit)
                        check(disconnected.await(5, TimeUnit.SECONDS))
                        throw IOException("Cancelled")
                    }
                }
                override fun disconnect() = disconnected.countDown()
            }
        })
        val job = launch { client.download(release, target) { _, _ -> } }
        withTimeout(3000) {
            started.await()
            job.cancelAndJoin()
        }
        assertTrue(job.isCancelled)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }
}
