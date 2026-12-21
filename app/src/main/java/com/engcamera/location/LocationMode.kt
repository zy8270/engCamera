package com.engcamera.location

import com.engcamera.data.ProjectGroups
import com.engcamera.data.needsNavigationFix

/** 自动档只在找首点时高频取点。持续定位和导航码共用一组监听器。 */
internal enum class LocationMode(val intervalMs: Long, val keepTracking: Boolean) {
    AUTOMATIC(LocationSource.ACQUIRE_INTERVAL_MS, false),
    NAVIGATION(5_000L, true),
    CONTINUOUS(LocationSource.ACQUIRE_INTERVAL_MS, true),
}

internal fun ProjectGroups.locationMode(cameraActive: Boolean): LocationMode {
    val project = currentEntry ?: return LocationMode.AUTOMATIC
    return when {
        cameraActive && project.continuousLocation -> LocationMode.CONTINUOUS
        project.state.needsNavigationFix() -> LocationMode.NAVIGATION
        else -> LocationMode.AUTOMATIC
    }
}
