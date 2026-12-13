package com.engcamera.plugin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.engcamera.qrprotocol.QrProtocol as Qr
import com.engcamera.scan.BarcodeAnalyzer
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 由相机 ViewModel 持有。关闭设置不打断下载，离开相机则立即解绑识别服务。 */
internal class QrPluginManager(
    private val app: Context,
    private val scope: CoroutineScope,
    onResult: (String) -> Unit,
) {
    private val prefs = app.getSharedPreferences("qr-plugin", Context.MODE_PRIVATE)
    private val packages = QrPackages(app)
    private val directory = File(app.cacheDir, "qr-installer")
    private val mutable = MutableStateFlow(QrPluginState())
    val state = mutable.asStateFlow()
    val analyzer = BarcodeAnalyzer(app, onResult)
    private var foreground = false
    private var watching = false
    private var job: Job? = null
    private var retry = QrAction.DOWNLOAD
    private var pending: VerifiedQr? = null

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart != Qr.PLUGIN_PACKAGE) return
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            analyzer.stop()
            refresh()
        }
    }

    init {
        // 授权安装来源时系统可能重启应用。只恢复先前校验过的私有缓存，安装前再验一次。
        val name = prefs.getString("file", null)
        val hash = prefs.getString("hash", null)
        val code = prefs.getInt("code", 0)
        if (name != null && name.matches(Regex("[0-9a-f-]{36}\\.apk")) && hash != null && code > 0) {
            val file = File(directory, name)
            if (file.isFile) {
                pending = VerifiedQr(file, code, hash)
                mutable.update { it.copy(stage = QrStage.READY) }
            }
        }
        scope.launch {
            analyzer.failed.collect { failed -> mutable.update { it.copy(connectionFailed = failed) } }
        }
        scope.launch(Dispatchers.IO) {
            directory.listFiles()?.filter { it.name != name && System.currentTimeMillis() - it.lastModified() > 86_400_000 }
                ?.forEach { it.delete() }
        }
    }

    fun resume() {
        foreground = true
        if (!watching) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            watching = runCatching {
                ContextCompat.registerReceiver(app, changes, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }.isSuccess
        }
        refresh()
    }

    fun pause() {
        foreground = false
        analyzer.stop()
        if (watching) {
            watching = false
            runCatching { app.unregisterReceiver(changes) }
        }
    }

    fun release() {
        job?.cancel()
        pause()
        analyzer.release()
    }

    private fun needsPermission(): Boolean = Build.VERSION.SDK_INT >= 26 &&
        !runCatching { app.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    private fun refresh() {
        val installed = packages.installed()
        val enabled = installed.status == QrStatus.INSTALLED && prefs.getBoolean("enabled", false)
        val changed = installed.status != state.value.status || installed.code != state.value.installedCode
        val staged = pending
        val consumed = staged != null && (installed.code >= staged.code || !staged.file.isFile ||
            installed.status == QrStatus.UNTRUSTED)
        if (consumed) clearPending()
        mutable.update { old ->
            old.copy(
                status = installed.status, enabled = enabled,
                updateAvailable = if (changed) false else old.updateAvailable,
                availableVersion = if (changed) null else old.availableVersion,
                installedVersion = installed.version, installedCode = installed.code,
                stage = when {
                    consumed || (changed && old.stage == QrStage.ERROR) -> QrStage.IDLE
                    old.stage == QrStage.INSTALLING -> QrStage.READY
                    else -> old.stage
                },
                needsPermission = pending != null && needsPermission(),
                connectionFailed = false,
                error = if (changed) null else old.error,
            )
        }
        if (foreground && enabled) analyzer.start() else analyzer.stop()
    }

    private fun clearPending() {
        pending?.file?.delete()
        pending = null
        prefs.edit().remove("file").remove("hash").remove("code").apply()
    }

    private fun ready(value: VerifiedQr) {
        pending = value
        prefs.edit().putString("file", value.file.name).putString("hash", value.sha256).putInt("code", value.code).apply()
        mutable.update { it.copy(stage = QrStage.READY, needsPermission = needsPermission(), bytesPerSecond = 0, error = null) }
    }

    private fun fail(reason: QrError) {
        mutable.update { it.copy(stage = QrStage.ERROR, error = reason, bytesPerSecond = 0) }
    }

    fun action(action: QrAction, uri: Uri? = null) {
        when (action) {
            QrAction.ENABLE, QrAction.DISABLE -> {
                prefs.edit().putBoolean("enabled", action == QrAction.ENABLE).apply()
                refresh()
            }
            QrAction.CANCEL -> {
                job?.cancel()
                job = null
                mutable.update { it.copy(
                    stage = if (pending == null) QrStage.IDLE else QrStage.READY,
                    needsPermission = pending != null && needsPermission(),
                    error = null, bytes = 0, bytesPerSecond = 0,
                ) }
            }
            QrAction.RETRY -> {
                if (state.value.stage == QrStage.ERROR) action(retry) else refresh()
            }
            QrAction.CHECK, QrAction.DOWNLOAD -> obtain(action, null)
            QrAction.IMPORT -> if (uri != null) obtain(action, uri)
            QrAction.INSTALL -> install()
        }
    }

    fun pickerFailed() {
        retry = QrAction.IMPORT
        fail(QrError.FILE)
    }

    fun retryNeedsPicker() = state.value.stage == QrStage.ERROR && retry == QrAction.IMPORT

    private fun obtain(action: QrAction, uri: Uri?) {
        if (job?.isActive == true) return
        if (Build.VERSION.SDK_INT < 26) {
            fail(QrError.INCOMPATIBLE)
            return
        }
        retry = action
        clearPending()
        val target = File(directory, UUID.randomUUID().toString() + ".apk")
        mutable.update { it.copy(
            stage = if (uri != null) QrStage.VERIFYING else QrStage.CHECKING,
            error = null, bytes = 0, bytesPerSecond = 0, totalBytes = 0, needsPermission = false,
        ) }
        job = scope.launch {
            try {
                val release = if (uri == null) QrDownload.latest(Build.SUPPORTED_ABIS.toList()) else null
                if (release != null) {
                    val newer = newerCatScan(release.version, state.value.installedVersion)
                    mutable.update { it.copy(
                        availableVersion = release.version,
                        updateAvailable = newer,
                        totalBytes = release.size,
                    ) }
                    if (action == QrAction.CHECK || !newer) {
                        if (state.value.status == QrStatus.INCOMPATIBLE) fail(QrError.INCOMPATIBLE)
                        else mutable.update { it.copy(stage = QrStage.IDLE) }
                        return@launch
                    }
                }
                withContext(Dispatchers.IO) {
                    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) throw QrRejected(QrError.STORAGE)
                    if (release != null && directory.usableSpace < release.size) throw QrRejected(QrError.STORAGE)
                }
                if (release != null) {
                    mutable.update { it.copy(stage = QrStage.DOWNLOADING) }
                    val owner = currentCoroutineContext()[Job]!!
                    QrDownload.download(release, target) { bytes, speed ->
                        mutable.update { s ->
                            if (owner.isActive && s.stage == QrStage.DOWNLOADING) s.copy(bytes = bytes, bytesPerSecond = speed) else s
                        }
                    }
                } else {
                    copyLocal(checkNotNull(uri), target)
                }
                mutable.update { it.copy(stage = QrStage.VERIFYING) }
                ready(withContext(Dispatchers.IO) { packages.verify(target, release) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                fail(when (e) {
                    is QrRejected -> e.reason
                    is QrReleaseNotFoundException -> QrError.NOT_PUBLISHED
                    is QrIntegrityException -> QrError.INTEGRITY
                    else -> when {
                        uri != null -> QrError.FILE
                        e is IOException && e.message?.contains("ENOSPC") == true -> QrError.STORAGE
                        else -> QrError.NETWORK
                    }
                })
            } finally {
                if (pending?.file != target) target.delete()
            }
        }
    }

    private suspend fun copyLocal(uri: Uri, target: File) = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") throw QrRejected(QrError.FILE)
        val input = app.contentResolver.openInputStream(uri) ?: throw QrRejected(QrError.FILE)
        input.use {
            target.outputStream().use { output ->
                var total = 0L
                val buffer = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > QrPackages.MAX_SIZE) throw QrRejected(QrError.FILE)
                    try {
                        output.write(buffer, 0, n)
                    } catch (_: IOException) {
                        throw QrRejected(QrError.STORAGE)
                    }
                }
            }
        }
    }

    private fun install() {
        if (job?.isActive == true) return
        val value = pending ?: return
        retry = QrAction.INSTALL
        if (needsPermission()) {
            launchSystem(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)))
            return
        }
        mutable.update { it.copy(stage = QrStage.VERIFYING, needsPermission = false, error = null) }
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { packages.verify(value.file, expected = value.sha256) }
                if (!foreground || pending != value) {
                    if (pending == value) ready(value)
                    return@launch
                }
                val uri = FileProvider.getUriForFile(app, app.packageName + ".qr-apk", value.file)
                mutable.update { it.copy(stage = QrStage.INSTALLING) }
                launchSystem(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (pending == value) {
                    clearPending()
                    retry = QrAction.DOWNLOAD
                    fail((e as? QrRejected)?.reason ?: QrError.FILE)
                }
            }
        }
    }

    private fun launchSystem(intent: Intent) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            fail(QrError.INSTALL)
        }
    }
}

@Composable
internal fun QrPluginSettings(manager: QrPluginManager) {
    val state by manager.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) manager.action(QrAction.IMPORT, uri)
    }
    QrPluginPanel(state) { action ->
        if (action == QrAction.IMPORT || (action == QrAction.RETRY && manager.retryNeedsPicker())) {
            runCatching {
                picker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
            }.onFailure { manager.pickerFailed() }
        } else {
            manager.action(action)
        }
    }
}
