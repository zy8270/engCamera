package com.engcamera.plugin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

internal data class QrRelease(
    val version: String,
    val abi: String,
    val size: Long,
    val sha256: String,
    val downloadUrl: String,
)

internal class QrReleaseNotFoundException : IOException("No compatible QR plugin release")
internal class QrIntegrityException : IOException("Invalid QR plugin asset")

/** 只接受 CatScan 明确声明支持相机扫码协议的最新正式版。 */
internal object QrDownload {
    private val client = QrReleaseClient()

    suspend fun latest(abis: List<String>): QrRelease = client.latest(abis)

    suspend fun download(release: QrRelease, target: File, onProgress: (Long, Long) -> Unit) =
        client.download(release, target, onProgress)
}

private const val REPO = "diulilaomu/CatScan"
private const val API = "https://api.github.com/repos/$REPO/releases/latest"
private const val ASSETS = "https://github.com/$REPO/releases/download/"
private const val MAX_APK = 320L * 1024 * 1024
private val versionPattern = Regex("""([0-9]{1,9})\.([0-9]{1,9})\.([0-9]{1,9})""")
private val knownAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal")
private val hashPattern = Regex("[0-9a-fA-F]{64}")
private val assetCdnHosts = setOf(
    "release-assets.githubusercontent.com",
    "objects.githubusercontent.com", "github-releases.githubusercontent.com",
)

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun invalid(): Nothing = throw QrIntegrityException()

/** 发布文案只供人阅读，按标签比较三段数值。下载后另查签名、实际版本代码、协议及服务。 */
internal fun newerCatScan(version: String, installed: String?): Boolean {
    val latest = versionPattern.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt) ?: return false
    val local = installed?.let { versionPattern.matchEntire(it.removePrefix("v")) }
        ?.groupValues?.drop(1)?.map(String::toInt) ?: return true
    for (i in latest.indices) if (latest[i] != local[i]) return latest[i] > local[i]
    return false
}

private fun compatibleVersion(version: String) = newerCatScan(version, "4.3.5")

/** 仅 URL 连接和单调时钟可替换，离线测试也走相同的重定向、限流和摘要校验。 */
internal class QrReleaseClient(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val now: () -> Long = System::nanoTime,
) {
    suspend fun latest(abis: List<String>): QrRelease = withContext(Dispatchers.IO) {
        val body = readText(API, 1024L * 1024)
        val info = try {
            Json.parseToJsonElement(body) as? JsonObject ?: invalid()
        } catch (_: IllegalArgumentException) {
            invalid()
        }
        val tag = info.text("tag_name") ?: throw QrReleaseNotFoundException()
        val version = tag.removePrefix("v")
        if (info.text("draft") == "true" || info.text("prerelease") == "true" || !compatibleVersion(version)) {
            throw QrReleaseNotFoundException()
        }
        val assets = (info["assets"] as? JsonArray ?: invalid()).filterIsInstance<JsonObject>()
            .filter { it.text("state") == "uploaded" }
            .associateBy { it.text("name") }
        val supported = abis.filter { it != "universal" } + "universal"
        val abi = supported.firstOrNull { it in knownAbis && "app-$it-release.apk" in assets }
            ?: throw QrReleaseNotFoundException()

        val name = "app-$abi-release.apk"
        val asset = assets.getValue(name)
        val link = "$ASSETS$tag/$name"
        if (asset.text("browser_download_url") != link) invalid()
        val size = asset.text("size")?.toLongOrNull()?.takeIf { it in 1L..MAX_APK } ?: invalid()
        val digest = asset.text("digest")
        val hash = if (digest.isNullOrBlank()) {
            // 旧资源没有 API 摘要时支持 sha256sum 输出，文件名必须对应本次选中的 APK。
            val checksum = assets["$name.sha256"] ?: invalid()
            val sidecar = link + ".sha256"
            if (checksum.text("browser_download_url") != sidecar) invalid()
            val parts = readText(sidecar, 4096L).trim().split(Regex("""[ \t]+"""), limit = 2)
            if (parts.size == 2 && parts[1].removePrefix("*") != name) invalid()
            parts.first()
        } else {
            if (!digest.startsWith("sha256:")) invalid()
            digest.removePrefix("sha256:")
        }
        if (!hashPattern.matches(hash)) invalid()
        QrRelease(version, abi, size, hash.lowercase(Locale.ROOT), link)
    }

    /** 只向独立临时文件写入。摘要和字节数全部匹配后，在同一目录原子替换。 */
    suspend fun download(release: QrRelease, target: File, onProgress: (Long, Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val path = "${release.version}/app-${release.abi}-release.apk"
            if (!compatibleVersion(release.version) || release.abi !in knownAbis ||
                (release.downloadUrl != ASSETS + "v" + path && release.downloadUrl != ASSETS + path) ||
                release.size !in 1L..MAX_APK || !hashPattern.matches(release.sha256)
            ) invalid()
            val directory = target.absoluteFile.parentFile ?: throw IOException("Missing download directory")
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw IOException("Cannot create download directory")
            }
            val partial = File.createTempFile("qr-", ".part", directory)
            try {
                val sha = MessageDigest.getInstance("SHA-256")
                var total = 0L
                var lastBytes = 0L
                var lastTime = now()
                onProgress(0L, 0L)
                fun report(final: Boolean) {
                    val time = now()
                    val elapsed = time - lastTime
                    if (!final && elapsed < 250_000_000L) return
                    val speed = (total - lastBytes) * 1_000_000_000L / elapsed.coerceAtLeast(1_000_000L)
                    onProgress(total, speed)
                    lastBytes = total
                    lastTime = time
                }
                partial.outputStream().use { out ->
                    transfer(release.downloadUrl, release.size) { buffer, length ->
                        out.write(buffer, 0, length)
                        sha.update(buffer, 0, length)
                        total += length
                        if (total < release.size) report(false)
                    }
                }
                val actual = sha.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
                if (total != release.size || !actual.equals(release.sha256, ignoreCase = true)) invalid()
                report(true)
                currentCoroutineContext().ensureActive()
                if (!partial.renameTo(target)) throw IOException("Cannot commit plugin download")
            } finally {
                partial.delete()
            }
        }

    private suspend fun readText(url: String, limit: Long): String {
        val output = ByteArrayOutputStream()
        transfer(url, limit) { bytes, length -> output.write(bytes, 0, length) }
        return output.toString("UTF-8")
    }

    private suspend fun transfer(source: String, limit: Long, write: (ByteArray, Int) -> Unit) {
        var url = URL(source)
        repeat(6) {
            currentCoroutineContext().ensureActive()
            val cdn = source != API && url.host.lowercase(Locale.ROOT) in assetCdnHosts
            if (url.protocol != "https" || (url.toString() != source && !cdn) ||
                url.userInfo != null || (url.port != -1 && url.port != 443)
            ) invalid()
            val conn = open(url)
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("User-Agent", "engCamera-qr-plugin")
                conn.setRequestProperty("Accept-Encoding", "identity")
                // HttpURLConnection 的阻塞读取不感知协程取消。取消时在 IO 线程主动断开。
                val next = suspendCancellableCoroutine<URL?> { task ->
                    task.invokeOnCancellation { Dispatchers.IO.asExecutor().execute { conn.disconnect() } }
                    task.resumeWith(runCatching {
                        task.context.ensureActive()
                        when (val status = conn.responseCode) {
                            301, 302, 303, 307, 308 -> URL(url, conn.getHeaderField("Location") ?: invalid())
                            404 -> throw QrReleaseNotFoundException()
                            200 -> {
                                if (conn.contentLengthLong > limit) invalid()
                                val buffer = ByteArray(32 * 1024)
                                var count = 0L
                                conn.inputStream.use { input ->
                                    while (true) {
                                        task.context.ensureActive()
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        count += n
                                        if (count > limit) invalid()
                                        write(buffer, n)
                                    }
                                }
                                null
                            }
                            else -> throw IOException("GitHub HTTP $status")
                        }
                    })
                }
                url = next ?: return
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many GitHub redirects")
    }
}
