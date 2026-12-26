package com.engcamera.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.Xml
import androidx.core.graphics.PathParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/** 只持久化 online:编号。面板和前台复查共用快照，网络失败时撤掉失效的图。 */
object OnlineBadges {
    private const val ROOT = "https://dl.mlmm.eu.org/badges/v1/"
    private val idPattern = Regex("[a-zA-Z0-9_-]{1,40}")
    private val lock = Mutex()
    private val images = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val current = images.asStateFlow()

    fun isOnline(key: String) = key.startsWith("online:")

    /** false 表示至少一个请求失败，仍允许选择成功加载的项。 */
    suspend fun refresh(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val ids = runCatching {
                val list = JSONArray(fetch("index.json"))
                require(list.length() <= 8)
                List(list.length()) { list.getString(it).also { id -> require(idPattern.matches(id)) } }
            }.getOrNull()
            val loaded = ids.orEmpty().distinct().map { id ->
                async {
                    runCatching { "online:$id" to render(fetch("$id.svg")) }.getOrNull()
                }
            }.awaitAll().filterNotNull().toMap()
            images.value = loaded
            ids != null && ids.size == loaded.size
        }
    }

    private fun fetch(file: String): String {
        val connection = URL(ROOT + file).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Cache-Control", "no-cache")
            check(connection.responseCode == 200)
            return connection.inputStream.use { input ->
                val bytes = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    require(bytes.size() + n <= 32768)
                    bytes.write(buf, 0, n)
                }
                bytes.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** 仅接受零原点、纯色 path 的 SVG，不执行脚本或加载外部资源。 */
    internal fun render(svg: String): Bitmap {
        require("<!" !in svg)
        val parser = Xml.newPullParser()
        parser.setInput(svg.reader())
        require(parser.nextTag() == XmlPullParser.START_TAG && parser.name == "svg")
        val box = parser.getAttributeValue(null, "viewBox").trim().split(Regex("\\s+")).map(String::toInt)
        require(box.size == 4 && box[0] == 0 && box[1] == 0)
        val w = box[2]
        val h = box[3]
        require(w in 1..4096 && h in 1..4096)
        val scale = 1024f / maxOf(w, h)
        val bitmap = Bitmap.createBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var count = 0
        while (parser.nextTag() == XmlPullParser.START_TAG) {
            require(parser.name == "path" && ++count <= 16)
            val fill = parser.getAttributeValue(null, "fill")
            paint.color = if (fill == "#fff") Color.WHITE else Color.parseColor(fill)
            val data = parser.getAttributeValue(null, "d")
            require(data.matches(Regex("[MLHVQCZmlhvqcz0-9 .,-]+")))
            val path = PathParser.createPathFromPathData(data)
            if (parser.getAttributeValue(null, "fill-rule") == "evenodd") path.fillType = Path.FillType.EVEN_ODD
            canvas.drawPath(path, paint)
            require(parser.nextTag() == XmlPullParser.END_TAG)
        }
        require(count > 0 && parser.name == "svg")
        return bitmap
    }
}
