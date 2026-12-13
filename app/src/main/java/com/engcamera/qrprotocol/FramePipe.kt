package com.engcamera.qrprotocol

import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.IOException

/** Binder 只传文件描述符。进程被暂停或退出时有界等待，不永久占住分析线程。 */
internal fun ParcelFileDescriptor.transferLuma(bytes: ByteArray, count: Int, write: Boolean) {
    val descriptor = fileDescriptor
    val nonBlocking = Build.VERSION.SDK_INT >= 30
    if (nonBlocking) {
        val flags = Os.fcntlInt(descriptor, OsConstants.F_GETFL, 0)
        Os.fcntlInt(descriptor, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
    }
    val event = if (write) OsConstants.POLLOUT else OsConstants.POLLIN
    val poll = arrayOf(StructPollfd().apply {
        fd = descriptor
        events = event.toShort()
    })
    val deadline = SystemClock.elapsedRealtime() + 1500L
    var offset = 0
    while (offset < count) {
        val timeout = (deadline - SystemClock.elapsedRealtime()).toInt()
        if (timeout <= 0) throw IOException("QR frame timeout")
        try {
            if (Os.poll(poll, timeout) <= 0 || poll[0].revents.toInt() and event == 0) {
                throw IOException("QR pipe closed")
            }
            // API 24–29 无公开的 fcntlInt，管道只有一个写方。每次 POLLOUT 后至多写
            // Linux PIPE_BUF 大小，避免对端中途退出时大块阻塞写拖住相机线程。
            val remaining = count - offset
            val n = if (write) {
                Os.write(descriptor, bytes, offset, if (nonBlocking) remaining else minOf(4096, remaining))
            } else {
                Os.read(descriptor, bytes, offset, remaining)
            }
            if (n <= 0) throw IOException("Incomplete QR frame")
            offset += n
        } catch (e: ErrnoException) {
            if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw e
        }
    }
}
