package com.engcamera.scan

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.engcamera.qrprotocol.QrProtocol as Qr
import com.engcamera.qrprotocol.transferLuma
import com.engcamera.qrprotocol.trustedPeer
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 相机仅负责传送取景框的亮度平面，不加载识别库。每次绑定独立握手、独立序号，
 * 解绑后丢弃迟到的连接和结果；只有签名与协议匹配的插件通过握手才允许传帧。
 */
class BarcodeAnalyzer(
    applicationContext: Context,
    private val onResult: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val context = applicationContext.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val component = ComponentName(Qr.PLUGIN_PACKAGE, Qr.SERVICE_CLASS)
    private val _connected = MutableStateFlow(false)
    private val _failed = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    @Volatile private var current: Connection? = null
    private var released = false

    @MainThread
    @Suppress("DEPRECATION")
    fun start() {
        if (released || current != null) return
        _failed.value = false
        try {
            val service = context.packageManager.getServiceInfo(component, 0)
            val uid = service.applicationInfo.uid
            if (service.permission != Qr.PERMISSION || !context.trustedPeer(Qr.PLUGIN_PACKAGE, uid)) {
                _failed.value = true
                return
            }
            val connection = Connection(uid)
            current = connection
            main.postDelayed(connection.timeout, TIMEOUT_MS)
            if (!context.bindService(Intent().setComponent(component).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES), connection, Context.BIND_AUTO_CREATE)) {
                connection.fail()
            }
        } catch (_: Exception) {
            stop()
            _failed.value = true
        }
    }

    @MainThread
    fun stop() {
        val connection = current
        current = null
        _connected.value = false
        _failed.value = false
        if (connection != null) {
            main.removeCallbacks(connection.timeout)
            runCatching { context.unbindService(connection) }
        }
    }

    @MainThread
    fun release() {
        released = true
        stop()
    }

    private inner class Connection(val uid: Int) : ServiceConnection {
        val timeout = Runnable { fail() }
        val busy = AtomicBoolean(false)
        val sampler = LumaSampler()
        val stable = StableBarcode()
        var lastFrameAt = -THROTTLE_MS
        @Volatile var sequence = 0
        @Volatile var remote: Messenger? = null
        private var pending: Messenger? = null
        val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (current === this && message.sendingUid == uid) {
                when {
                    message.what == Qr.READY && remote == null -> {
                        if (message.arg1 != Qr.VERSION || pending == null) {
                            fail()
                        } else {
                            main.removeCallbacks(timeout)
                            remote = pending
                            _connected.value = true
                        }
                    }
                    message.what == Qr.ERROR -> fail()
                    message.what == Qr.RESULT && message.arg1 == sequence && busy.get() -> {
                        main.removeCallbacks(timeout)
                        val text = stable.accept(message.data.getString(Qr.TEXT))
                        busy.set(false)
                        if (text != null) onResult(text)
                    }
                }
            }
            true
        })

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (current !== this) return
            if (name != component) return fail()
            try {
                val server = Messenger(service)
                pending = server
                server.send(Message.obtain().apply {
                    what = Qr.HELLO
                    arg1 = Qr.VERSION
                    replyTo = replies
                })
            } catch (_: Exception) {
                fail()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) = fail()
        override fun onBindingDied(name: ComponentName) = fail()
        override fun onNullBinding(name: ComponentName) = fail()

        fun fail() {
            if (current !== this) return
            stop()
            _failed.value = true
        }
    }

    /** CameraX 的分析线程执行取样和有超时的管道发送。相机缓冲区在 IPC 之前归还。 */
    override fun analyze(image: ImageProxy) {
        val connection = current
        val server = connection?.remote
        val now = SystemClock.elapsedRealtime()
        if (connection == null || server == null || now - connection.lastFrameAt < THROTTLE_MS ||
            !connection.busy.compareAndSet(false, true)
        ) {
            image.close()
            return
        }
        val sampler = connection.sampler
        try {
            val rotation: Int
            try {
                val crop = image.cropRect
                val y = image.planes.first()
                rotation = image.imageInfo.rotationDegrees
                if (!sampler.copy(
                        y.buffer, y.rowStride, y.pixelStride,
                        crop.left, crop.top, crop.width(), crop.height(),
                    ) || !Qr.accepts(sampler.width, sampler.height, rotation)
                ) {
                    connection.busy.set(false)
                    return
                }
                connection.lastFrameAt = now
            } finally {
                image.close()
            }
            if (current !== connection) return
            val (reader, writer) = ParcelFileDescriptor.createPipe()
            writer.use {
                reader.use {
                    if (current !== connection) return
                    val frame = Message.obtain().apply {
                        what = Qr.FRAME
                        arg1 = ++connection.sequence
                        replyTo = connection.replies
                        data.putInt(Qr.WIDTH, sampler.width)
                        data.putInt(Qr.HEIGHT, sampler.height)
                        data.putInt(Qr.ROTATION, rotation)
                        data.putParcelable(Qr.PIPE, reader)
                    }
                    main.postDelayed(connection.timeout, TIMEOUT_MS)
                    server.send(frame)
                }
                writer.transferLuma(sampler.pixels, sampler.pixels.size, write = true)
            }
        } catch (_: Exception) {
            main.post { connection.fail() }
        }
    }

    private companion object {
        const val THROTTLE_MS = 300L
        const val TIMEOUT_MS = 10_000L
    }
}
