package com.engcamera.camera

import com.engcamera.data.FrameRatio

/** 每个会话只有一种输出，避免 16:9 录像流限制 4:3 照片的可见区域。 */
internal data class CameraStreamPlan(
    val video: Boolean,
    val analysis: Boolean = false,
    val native4x3: Boolean = false,
    val sharedViewport: Boolean = true,
)

/** 按优先级尝试硬件支持的组合。扫码是可选流，不能为它牺牲原生拍照视野。 */
internal fun cameraStreamPlans(
    ratio: FrameRatio,
    videoMode: Boolean,
    scan: Boolean,
): List<CameraStreamPlan> = buildList {
    if (videoMode) {
        if (ratio == FrameRatio.STANDARD) add(CameraStreamPlan(video = true, native4x3 = true))
        // 编码器不支持当前档位的 4:3 时，仍按选中的画幅同步裁剪预览和录像。
        add(CameraStreamPlan(video = true))
    } else {
        fun photo(native4x3: Boolean, sharedViewport: Boolean) {
            val plan = CameraStreamPlan(video = false, native4x3 = native4x3, sharedViewport = sharedViewport)
            if (scan) add(plan.copy(analysis = true))
            add(plan)
        }
        if (ratio == FrameRatio.STANDARD) {
            // CameraX 共享视口会取所有流的交集。原生照片不应随预览或分析流缩小。
            photo(native4x3 = true, sharedViewport = false)
        } else {
            photo(native4x3 = false, sharedViewport = true)
        }
        // 部分镜头没有原生 4:3，部分设备不支持共享视口。仅在照片端按需要裁一次。
        photo(native4x3 = false, sharedViewport = false)
    }
}

/** 按实际协商到的 JPEG 缓冲区判断，横竖持机都保留完整的原生画面。 */
internal fun FrameRatio.matchesBuffer(width: Int, height: Int): Boolean =
    minOf(width, height).toLong() * portraitHeight == maxOf(width, height).toLong() * portraitWidth

internal data class PreviewRecovery(val skipAnalysis: Boolean, val smallPreview: Boolean)

internal fun previewRecovery(video: Boolean, timeouts: Int) = PreviewRecovery(
    skipAnalysis = !video && timeouts >= 1,
    smallPreview = !video && timeouts >= 2,
)

// 旋转或保留原片时可能同时持有两张 ARGB 位图。常规 4:3 的 4096 档保持原尺寸。
internal fun photoSampleSize(width: Int, height: Int, heapBytes: Long): Int {
    val pixelBudget = maxOf(4096L * 3072, heapBytes / 2 / 8)
    var sample = 1
    while (maxOf(width, height) / sample >= 8192 ||
        (width / sample).toLong() * (height / sample) > pixelBudget
    ) sample *= 2
    return sample
}
