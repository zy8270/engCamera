package com.engcamera.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n
import kotlinx.coroutines.delay
import java.util.Locale

/** 进度跟随控制器，收起抽屉不会中断下载。 */
@Composable
internal fun QrPluginPanel(state: QrPluginState, onAction: (QrAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val installed = state.status == QrStatus.INSTALLED
    val unsafe = state.status == QrStatus.UNTRUSTED
    val canUpdate = installed && state.updateAvailable
    val failed = installed && state.enabled && state.connectionFailed
    val checking = state.stage == QrStage.CHECKING
    val verifying = state.stage == QrStage.VERIFYING
    val busy = checking || verifying || state.stage == QrStage.DOWNLOADING
    val install = state.stage == QrStage.READY || state.stage == QrStage.INSTALLING
    val request = remember { BringIntoViewRequester() }
    // 展开位置靠近抽屉底部。等分组动画结束再滚入可见区，不跟随每帧下载进度滚动。
    LaunchedEffect(state.stage, state.needsPermission) {
        delay(220)
        request.bringIntoView()
    }
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(request)
            .background(colors.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.QrCodeScanner, contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier
                    .background(colors.primaryContainer, RoundedCornerShape(10.dp))
                    .padding(7.dp).size(22.dp),
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    I18n.t("猫头枪 · 二维码插件"), color = colors.onSurface,
                    style = type.titleSmall, fontWeight = FontWeight.SemiBold,
                )
                val status = when (state.status) {
                    QrStatus.ABSENT -> I18n.t("未安装")
                    QrStatus.INCOMPATIBLE -> I18n.t("版本不兼容")
                    QrStatus.UNTRUSTED -> I18n.t("签名不匹配")
                    QrStatus.INSTALLED -> state.installedVersion?.let { "v$it" } ?: I18n.t("已安装")
                }
                Text(
                    status, style = type.labelMedium,
                    color = if (unsafe || state.status == QrStatus.INCOMPATIBLE) colors.error else colors.onSurfaceVariant,
                )
            }
            if (installed) {
                val description = I18n.t("启用离线扫码")
                Switch(
                    checked = state.enabled,
                    onCheckedChange = { onAction(if (it) QrAction.ENABLE else QrAction.DISABLE) },
                    modifier = Modifier.semantics { contentDescription = description },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (state.stage == QrStage.DOWNLOADING) {
            DownloadProgress(state)
        } else {
            val message = when {
                checking -> I18n.t("正在检查 GitHub 上的版本…")
                verifying -> I18n.t("正在校验插件…")
                state.stage == QrStage.ERROR -> errorText(state.error)
                install && state.needsPermission -> I18n.t("请允许本应用安装未知应用，然后返回继续安装。")
                state.stage == QrStage.INSTALLING -> I18n.t("请在系统安装界面确认。")
                install -> I18n.t("插件校验通过，可以安装。")
                unsafe -> I18n.t("无法验证猫头枪签名，已停止连接。请保留现有应用和数据。")
                state.status == QrStatus.INCOMPATIBLE -> I18n.t("当前猫头枪未提供扫码接口，请更新至兼容版本。")
                failed -> I18n.t("无法连接扫码插件，请重试。")
                canUpdate -> I18n.t("发现新版本 {v}").replace("{v}", "v${state.availableVersion.orEmpty()}")
                installed && state.availableVersion != null -> I18n.t("已是最新版本")
                installed && state.enabled -> I18n.t("在取景框中离线识别二维码和条形码。")
                installed -> I18n.t("开启后，猫头枪会在本机识别取景画面，不写入采集记录。")
                else -> I18n.t("安装兼容版猫头枪即可使用，无需额外安装扫码插件。")
            }
            val warn = state.stage == QrStage.ERROR || (state.stage == QrStage.IDLE && (unsafe || failed))
            Text(message, style = type.bodySmall, color = if (warn) colors.error else colors.onSurfaceVariant)
            if (checking || verifying) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(8.dp))
        if (busy) {
            FilledTonalButton(
                onClick = { onAction(QrAction.CANCEL) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(I18n.t("取消")) }
        } else if (!unsafe) {
            val (action, label) = when {
                install && state.needsPermission -> QrAction.INSTALL to I18n.t("允许安装")
                install -> QrAction.INSTALL to I18n.t("安装猫头枪")
                state.stage == QrStage.ERROR || failed -> QrAction.RETRY to I18n.t("重试")
                canUpdate || state.status == QrStatus.INCOMPATIBLE -> QrAction.DOWNLOAD to I18n.t("下载更新")
                installed -> QrAction.CHECK to I18n.t("检查更新")
                else -> QrAction.DOWNLOAD to I18n.t("从 GitHub 下载")
            }
            Button(
                onClick = { onAction(action) },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(8.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(label, textAlign = TextAlign.Center)
            }
            TextButton(
                onClick = { onAction(QrAction.IMPORT) },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text(I18n.t("选择 APK")) }
        }
    }
}

@Composable
private fun DownloadProgress(state: QrPluginState) {
    val size = state.totalBytes
    val bytes = state.bytes.coerceAtLeast(0)
    val fraction = if (size > 0) (bytes.toDouble() / size).coerceIn(0.0, 1.0) else 0.0
    val speed = state.bytesPerSecond.coerceAtLeast(0)
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(I18n.t("正在下载"), color = colors.onSurface, style = type.labelLarge)
        if (size > 0) {
            Text("${(fraction * 100).toInt()}%", color = colors.primary, style = type.labelLarge)
        }
    }
    Spacer(Modifier.height(6.dp))
    if (size > 0) {
        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Spacer(Modifier.height(6.dp))
    val amount = if (size > 0) {
        String.format(Locale.US, "%.1f / %.1f MB", bytes / 1e6, size / 1e6)
    } else {
        String.format(Locale.US, "%.1f MB", bytes / 1e6)
    }
    val rate = when {
        speed >= 1_000_000 -> String.format(Locale.US, "%.2f MB/s", speed / 1e6)
        speed >= 1_000 -> String.format(Locale.US, "%.1f KB/s", speed / 1e3)
        else -> "$speed B/s"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(amount, color = colors.onSurfaceVariant, style = type.labelSmall, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        Text(rate, color = colors.primary, style = type.labelSmall)
    }
}

private fun errorText(error: QrError?): String = when (error) {
    QrError.NOT_PUBLISHED -> I18n.t("GitHub 暂无兼容版猫头枪，可选择本地 APK。")
    QrError.NETWORK -> I18n.t("无法从 GitHub 下载，请检查网络后重试。")
    QrError.INTEGRITY -> I18n.t("文件校验失败，请重新下载。")
    QrError.WRONG_PACKAGE -> I18n.t("请选择猫头枪的 APK 文件。")
    QrError.INCOMPATIBLE -> I18n.t("猫头枪需要 Android 8 或更高版本及兼容的扫码接口。")
    QrError.SIGNATURE -> I18n.t("猫头枪签名不匹配。已阻止安装，请勿卸载原版。")
    QrError.DOWNGRADE -> I18n.t("请选择比已安装版本更新的插件。")
    QrError.STORAGE -> I18n.t("无法保存插件，请检查存储空间。")
    QrError.INSTALL -> I18n.t("无法启动安装程序，请重试。")
    QrError.FILE -> I18n.t("无法读取文件，请重新选择 APK。")
    null -> I18n.t("未知错误")
}
