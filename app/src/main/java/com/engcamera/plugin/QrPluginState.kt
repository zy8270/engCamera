package com.engcamera.plugin

internal enum class QrStatus { ABSENT, INSTALLED, INCOMPATIBLE, UNTRUSTED }
internal enum class QrStage { IDLE, CHECKING, DOWNLOADING, VERIFYING, READY, INSTALLING, ERROR }
internal enum class QrError {
    NOT_PUBLISHED, NETWORK, INTEGRITY, WRONG_PACKAGE, INCOMPATIBLE, SIGNATURE, DOWNGRADE, STORAGE, INSTALL, FILE
}
internal enum class QrAction { CHECK, DOWNLOAD, CANCEL, INSTALL, IMPORT, ENABLE, DISABLE, RETRY }

internal data class QrPluginState(
    val status: QrStatus = QrStatus.ABSENT,
    val stage: QrStage = QrStage.IDLE,
    val installedVersion: String? = null,
    val installedCode: Int = 0,
    val enabled: Boolean = false,
    val connectionFailed: Boolean = false,
    val availableVersion: String? = null,
    val updateAvailable: Boolean = false,
    val totalBytes: Long = 0,
    val bytes: Long = 0,
    val bytesPerSecond: Long = 0,
    val error: QrError? = null,
    val needsPermission: Boolean = false,
)
