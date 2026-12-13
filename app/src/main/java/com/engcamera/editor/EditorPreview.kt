package com.engcamera.editor

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.engcamera.data.DynamicValues
import com.engcamera.data.WatermarkState
import com.engcamera.watermark.WatermarkRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

private val previewDispatcher = Dispatchers.Default.limitedParallelism(2)

internal class EditorPreview(val bitmap: Bitmap, val glass: Bitmap?)

/**
 * 模板缩略图和高亮面板共用的原生预览。只保留一帧正在绘制和最新一次请求，
 * 拖动时保留上一张已完成的预览，避免共享队列堆满过时的缩略图或拉杆停下前一直空白。
 */
@Composable
internal fun rememberEditorPreview(
    state: WatermarkState,
    width: Int,
    dynamic: DynamicValues,
): EditorPreview? = key(state.templateId, width) {
    val latest by rememberUpdatedState(state to dynamic)
    val preview by produceState<EditorPreview?>(null) {
        snapshotFlow { latest }.conflate().collect { (snapshot, values) ->
            value = withContext(previewDispatcher) {
                val block = runCatching {
                    WatermarkRenderer.render(snapshot, width, values)
                }.getOrNull() ?: return@withContext null
                if (block.width <= 1) return@withContext null
                val glass = if (snapshot.style.layout == "LIQUID_GLASS") {
                    runCatching {
                        WatermarkRenderer.renderGlassCard(
                            snapshot, width, block.width, block.height, null, placeholder = true,
                        )
                    }.getOrNull()
                } else null
                EditorPreview(block.bitmap, glass)
            }
        }
    }
    preview
}
