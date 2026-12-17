package com.focusguard.app.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

enum class BuildKind(val label: String) {
    OFFICIAL("Official build"),
    UNOFFICIAL("Unofficial build"),
    UNKNOWN("Build not checked"),
}

object BuildIdentity {
    const val RELEASE_CERT_SHA256 = "87e3d8daf0a7b920674f85d7450c5fb0da7e09e43cb26aa3ecd517393f38db6b"

    fun kind(fingerprints: List<String>): BuildKind = when {
        fingerprints.isEmpty() -> BuildKind.UNKNOWN
        fingerprints.all { it.equals(RELEASE_CERT_SHA256, ignoreCase = true) } -> BuildKind.OFFICIAL
        else -> BuildKind.UNOFFICIAL
    }

    fun fingerprint(cert: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(cert).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun read(context: Context): BuildKind = kind(signingCerts(context).map(::fingerprint))

    @SuppressLint("PackageManagerGetSignatures")
    @Suppress("DEPRECATION")
    private fun signingCerts(context: Context): List<ByteArray> = try {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            when {
                info == null -> emptyList()
                info.hasMultipleSigners() -> info.apkContentsSigners.map { it.toByteArray() }
                else -> info.signingCertificateHistory.takeLast(1).map { it.toByteArray() }
            }
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty().map { it.toByteArray() }
        }
    } catch (e: PackageManager.NameNotFoundException) {
        emptyList()
    } catch (e: RuntimeException) {
        emptyList()
    }
}
