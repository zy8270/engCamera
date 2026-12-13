package com.engcamera.location

import com.engcamera.data.NavigationLinks

/**
 * 本次开机中最近一次有效测量。按测量的单调时钟判断，不因读取、切换页面、
 * 地址反查完成、系统调时或 provider 重发旧点而续期。仅在主线程使用。
 */
internal class NavigationFixCache {
    private var point: Pair<Double, Double>? = null
    private var measuredAt = 0L
    private var precise = false

    fun clear() {
        point = null
        measuredAt = 0L
    }

    fun offer(lat: Double, lng: Double, measuredNanos: Long, nowNanos: Long, fine: Boolean): Boolean {
        current(nowNanos, fine)
        if (measuredNanos <= measuredAt || measuredNanos > nowNanos ||
            nowNanos - measuredNanos > MAX_AGE_NANOS || !NavigationLinks.valid(lat, lng)
        ) return false
        point = lat to lng
        measuredAt = measuredNanos
        precise = fine
        return true
    }

    fun current(nowNanos: Long, fine: Boolean): Pair<Double, Double>? {
        if (point == null) return null
        if ((precise && !fine) || nowNanos < measuredAt || nowNanos - measuredAt > MAX_AGE_NANOS) clear()
        return point
    }

    fun matches(lat: Double, lng: Double, measuredNanos: Long): Boolean =
        measuredNanos == measuredAt && point?.first == lat && point?.second == lng

    fun needsRefresh(nowNanos: Long): Boolean =
        point == null || nowNanos - measuredAt >= 30_000_000_000L

    private companion object {
        const val MAX_AGE_NANOS = 10L * 60 * 1_000_000_000
    }
}
