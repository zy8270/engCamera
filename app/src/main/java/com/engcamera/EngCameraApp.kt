package com.engcamera

import android.app.Application
import com.engcamera.data.AppContainer

class EngCameraApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 品牌 logo 默认图标预热（渲染器是纯函数、拿不到 Context，必须提前光栅化）
        com.engcamera.util.BrandLogo.init(this)
        // 右下角品牌角标的导入图片存储（同上：渲染器拿不到 Context）
        com.engcamera.util.BrandBadgeImage.init(this)
        // 图片水印的导入图片存储（v0.6.63：同上契约，渲染器无 Context）
        com.engcamera.util.WatermarkImageStore.init(this)
        // 巡逻模板时间字体 Bahnschrift 预热（同上：渲染器拿不到 Context）
        com.engcamera.watermark.WatermarkRenderer.ensureFonts(this)
    }
}
