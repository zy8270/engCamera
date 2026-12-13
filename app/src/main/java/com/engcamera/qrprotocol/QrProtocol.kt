package com.engcamera.qrprotocol

/** 主程序与扫码插件共享的消息约定，无第三方依赖。 */
object QrProtocol {
    const val HOST_PACKAGE = "com.engcamera"
    const val PLUGIN_PACKAGE = "com.example.catscandemo"
    const val SERVICE_CLASS = "$PLUGIN_PACKAGE.QrScannerService"
    const val PERMISSION = "$HOST_PACKAGE.permission.USE_CATSCAN"
    const val VERSION_META = "com.engcamera.qr.PROTOCOL"
    const val VERSION = 1

    // HELLO 和 READY 的 arg1 是协议版本。其余消息的 arg1 是本次绑定内的帧序号。
    const val HELLO = 1
    const val READY = 2
    const val FRAME = 3
    const val RESULT = 4
    const val ERROR = 5

    const val WIDTH = "width"
    const val HEIGHT = "height"
    const val ROTATION = "rotation"
    const val PIPE = "pipe"
    const val TEXT = "text"
    const val MAX_SIDE = 1280
    const val MAX_TEXT = 8192

    fun accepts(width: Int, height: Int, rotation: Int): Boolean =
        width in 32..MAX_SIDE && height in 32..MAX_SIDE &&
            width % 2 == 0 && height % 2 == 0 &&
            rotation in 0..270 && rotation % 90 == 0
}
