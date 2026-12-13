package com.engcamera.qrprotocol

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

// 两个软件保留各自的签名。只比较公开的当前签名证书摘要，不接收调用者自报的身份。
private const val CAMERA_SHA256 = "0fcd6ce4441fb98934575e5d72909772d830b39a9006eaa4bb43a149b85e2485"
private const val CATSCAN_SHA256 = "d19a642620f6a42be8caf3251008e12d05daad4dbbfcf00e52044c0f4823fa73"

@Suppress("DEPRECATION")
internal val signingFlags: Int
    get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

@Suppress("DEPRECATION")
internal fun PackageInfo.signerHash(): String? {
    val signer = (if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures)
        ?.singleOrNull() ?: return null
    return MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
}

internal fun PackageInfo.trustedSigner(): Boolean = when (packageName) {
    QrProtocol.HOST_PACKAGE -> signerHash() == CAMERA_SHA256
    QrProtocol.PLUGIN_PACKAGE -> signerHash() == CATSCAN_SHA256
    else -> false
}

@Suppress("DEPRECATION")
internal fun Context.trustedPeer(expected: String, uid: Int): Boolean = try {
    val info = packageManager.getPackageInfo(expected, signingFlags)
    uid >= 0 && info.applicationInfo?.uid == uid && info.packageName == expected &&
        packageManager.getPackagesForUid(uid)?.singleOrNull() == expected && info.trustedSigner()
} catch (_: Exception) {
    false
}
