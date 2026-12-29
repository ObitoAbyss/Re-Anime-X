package com.obitoabyss.reanimex.web

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Cryptographic trust anchor for extension APKs that Re:anime X installs and loads in-process.
 *
 * - On Android 9+ (API 28+), verifies the APK's full cryptographic signature (APK Signature Scheme
 *   v2/v3) via `PackageManager.GET_SIGNING_CERTIFICATES`, confirms the archive's actual package
 *   name matches the expected allowlisted package, and pins the signing certificate's SHA-256
 *   fingerprint. This blocks any unsigned, tampered, or attacker-signed APK while allowing
 *   official upstream helper updates signed by the same maintainer key to work automatically.
 * - On Android < 9 (API < 28), falls back to an exact full-file SHA-256 digest pin.
 * - Fails closed for any unapproved package name, missing signature, or digest mismatch.
 */
object ExtensionIntegrity {
    const val OFFICIAL_REANIME_PKG = "eu.kanade.tachiyomi.animeextension.en.reanime"

    /**
     * Verified APK Signature Scheme v2 certificate SHA-256 fingerprints per allowlisted package.
     * Official Yuzono Re:ANIME signing key (CN=Cuong Tran, O=Poupa Ltd.).
     */
    private val TRUSTED_SIGNING_CERT_SHA256: Map<String, Set<String>> = mapOf(
        OFFICIAL_REANIME_PKG to setOf(
            "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905"
        )
    )

    /**
     * Exact full-file SHA-256 pins used as the API < 28 fallback (where GET_SIGNING_CERTIFICATES
     * is unavailable).
     */
    private val TRUSTED_EXTENSION_FILE_SHA256: Map<String, Map<Long, String>> = mapOf(
        OFFICIAL_REANIME_PKG to mapOf(
            22L to "c97f116ec598ecbd4cfac35f0ec37fceb795b1a32964c276745afd7fd5161986"
        )
    )

    fun expectedCertSha256(pkgName: String): Set<String>? =
        TRUSTED_SIGNING_CERT_SHA256[pkgName.trim()]

    fun expectedFileSha256(pkgName: String, versionCode: Long): String? =
        TRUSTED_EXTENSION_FILE_SHA256[pkgName.trim()]?.get(versionCode)

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun constantTimeEqualsAscii(expected: String, actual: String): Boolean {
        val expectedBytes = expected.lowercase(Locale.US).toByteArray(Charsets.US_ASCII)
        val actualBytes = actual.lowercase(Locale.US).toByteArray(Charsets.US_ASCII)
        return MessageDigest.isEqual(expectedBytes, actualBytes)
    }

    /**
     * Pure verification helper for signing certificate SHA-256 digests (also unit-testable on JVM).
     */
    fun verifyCertDigests(pkgName: String, certSha256List: List<String>, requireAll: Boolean = false): Result<Unit> = runCatching {
        val cleanPkg = pkgName.trim()
        val allowed = expectedCertSha256(cleanPkg)
            ?: error("Extension package $cleanPkg is not allowlisted by this app.")
        if (certSha256List.isEmpty()) {
            error("Extension APK for $cleanPkg is unsigned or failed signature verification.")
        }
        val matched = if (requireAll) {
            certSha256List.all { actual ->
                allowed.any { expected -> constantTimeEqualsAscii(expected, actual) }
            }
        } else {
            certSha256List.any { actual ->
                allowed.any { expected -> constantTimeEqualsAscii(expected, actual) }
            }
        }
        if (!matched) {
            error("Extension APK signing certificate for $cleanPkg does not match trusted maintainer key.")
        }
    }

    /**
     * Exact full-file SHA-256 verification fallback (used on API < 28 and testable on JVM).
     */
    fun verifyFileHashFallback(file: File, pkgName: String, versionCode: Long): Result<Unit> = runCatching {
        require(file.isFile) { "Extension APK is missing: ${file.name}" }
        require(file.length() > 1024L) { "Extension APK is too small: ${file.name}" }
        val cleanPkg = pkgName.trim()
        val expected = expectedFileSha256(cleanPkg, versionCode)
            ?: error("Extension $cleanPkg v$versionCode is not pinned for Android < 9.")
        val actual = sha256Hex(file)
        if (!constantTimeEqualsAscii(expected, actual)) {
            error("Extension APK failed SHA-256 verification for $cleanPkg v$versionCode.")
        }
    }

    /**
     * Verifies an extension APK on-device before installation or class loading.
     */
    fun verifyApk(
        context: Context,
        file: File,
        expectedPkgName: String,
        versionCode: Long
    ): Result<Unit> = runCatching {
        require(file.isFile) { "Extension APK is missing: ${file.name}" }
        require(file.length() > 1024L) { "Extension APK is too small: ${file.name}" }
        val cleanPkg = expectedPkgName.trim()
        require(cleanPkg.isNotBlank()) { "Extension package name is blank." }
        if (expectedCertSha256(cleanPkg) == null) {
            error("Extension package $cleanPkg is not allowlisted by this app.")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pm = context.applicationContext.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(file.absolutePath, flags)
            } ?: error("Extension APK signature could not be parsed or verified: ${file.name}")

            if (pkgInfo.packageName != cleanPkg) {
                error("Extension APK package mismatch: expected $cleanPkg, found ${pkgInfo.packageName}")
            }

            val signingInfo = pkgInfo.signingInfo
                ?: error("Extension APK has no valid signingInfo: ${file.name}")
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }.orEmpty()

            val digests = signers.map { sig -> sha256Hex(sig.toByteArray()) }
            verifyCertDigests(cleanPkg, digests, requireAll = signingInfo.hasMultipleSigners()).getOrThrow()
        } else {
            verifyFileHashFallback(file, cleanPkg, versionCode).getOrThrow()
        }
    }
}
