package com.engcamera.plugin

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.engcamera.qrprotocol.signingFlags
import com.engcamera.qrprotocol.signerHash
import com.engcamera.qrprotocol.trustedSigner
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.engcamera.qrprotocol.QrProtocol as Qr
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

class QrApkProvider : FileProvider()

internal class QrRejected(val reason: QrError) : Exception()
internal data class QrInstalled(val status: QrStatus, val version: String? = null, val code: Int = 0)
internal data class VerifiedQr(val file: File, val code: Int, val sha256: String)

@Suppress("DEPRECATION")
internal class QrPackages(private val context: Context) {
    private val pm = context.packageManager
    private val flags = PackageManager.GET_META_DATA or PackageManager.GET_SERVICES or signingFlags

    private fun PackageInfo.compatible() =
        PackageInfoCompat.getLongVersionCode(this) >= 53 &&
            applicationInfo?.metaData?.getInt(Qr.VERSION_META) == Qr.VERSION &&
            applicationInfo?.enabled == true && services.orEmpty().any {
                it.name == Qr.SERVICE_CLASS && it.enabled && it.exported && it.permission == Qr.PERMISSION
            }

    fun installed(): QrInstalled = try {
        val info = pm.getPackageInfo(Qr.PLUGIN_PACKAGE, flags)
        when {
            !info.trustedSigner() -> QrInstalled(QrStatus.UNTRUSTED)
            else -> QrInstalled(
                if (info.compatible()) QrStatus.INSTALLED else QrStatus.INCOMPATIBLE,
                info.versionName, PackageInfoCompat.getLongVersionCode(info).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
        }
    } catch (_: PackageManager.NameNotFoundException) {
        QrInstalled(QrStatus.ABSENT)
    } catch (_: Exception) {
        QrInstalled(QrStatus.UNTRUSTED)
    }

    /** 在私有目录内校验实际将交给安装器的文件，不能仅凭文件名或 GitHub 的摘要判断。 */
    fun verify(file: File, release: QrRelease? = null, expected: String? = release?.sha256): VerifiedQr {
        if (file.length() !in 1L..MAX_SIZE) throw QrRejected(QrError.FILE)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (expected != null && hash != expected) throw QrRejected(QrError.INTEGRITY)
        val info = pm.getPackageArchiveInfo(file.absolutePath, flags)
        if (info?.packageName != Qr.PLUGIN_PACKAGE) throw QrRejected(QrError.WRONG_PACKAGE)
        if (!info.trustedSigner()) throw QrRejected(QrError.SIGNATURE)
        val code = PackageInfoCompat.getLongVersionCode(info)
        if (release != null && info.versionName != release.version) {
            throw QrRejected(QrError.INTEGRITY)
        }
        if (!info.compatible() || (info.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) > Build.VERSION.SDK_INT ||
            code !in 1..Int.MAX_VALUE.toLong() ||
            !ZipFile(file).use { apk ->
                Build.SUPPORTED_ABIS.any { abi -> apk.getEntry("lib/$abi/libbarhopper_v3.so") != null }
            }
        ) throw QrRejected(QrError.INCOMPATIBLE)
        val previous = installed()
        if (previous.status == QrStatus.UNTRUSTED) throw QrRejected(QrError.SIGNATURE)
        if (previous.status != QrStatus.ABSENT &&
            pm.getPackageInfo(Qr.PLUGIN_PACKAGE, signingFlags).signerHash() != info.signerHash()
        ) throw QrRejected(QrError.SIGNATURE)
        if (previous.code >= code) throw QrRejected(QrError.DOWNGRADE)
        return VerifiedQr(file, code.toInt(), hash)
    }

    companion object {
        const val MAX_SIZE = 320L * 1024 * 1024
    }
}
