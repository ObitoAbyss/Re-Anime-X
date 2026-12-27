package com.obitoabyss.reanimex.web

import java.io.File
import java.security.MessageDigest

/**
 * Trust anchor for extension APKs that Re-Anime-X installs and loads in-process.
 *
 * Every extension APK must match a SHA-256 pin for its exact package name and version code.
 * Upstream Aniyomi extension APKs are currently unsigned, so integrity is pinned by digest.
 * When a new helper version ships, add its reviewed SHA-256 below. Until then it fails closed.
 */
object ExtensionIntegrity {
    private val TRUSTED_EXTENSION_SHA256: Map<String, Map<Long, String>> = mapOf(
        "eu.kanade.tachiyomi.animeextension.en.reanime" to mapOf(
            22L to "c97f116ec598ecbd4cfac35f0ec37fceb795b1a32964c276745afd7fd5161986"
        )
    )

    fun expectedSha256(pkgName: String, versionCode: Long): String? =
        TRUSTED_EXTENSION_SHA256[pkgName.trim()]?.get(versionCode)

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
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyApk(file: File, pkgName: String, versionCode: Long): Result<Unit> = runCatching {
        require(file.isFile) { "Extension APK is missing: ${file.name}" }
        require(file.length() > 1024L) { "Extension APK is too small: ${file.name}" }
        val expected = expectedSha256(pkgName, versionCode)
            ?: error("Extension ${pkgName} v${versionCode} is not approved by this app version.")
        val actual = sha256Hex(file)
        val expectedBytes = expected.toByteArray(Charsets.US_ASCII)
        val actualBytes = actual.toByteArray(Charsets.US_ASCII)
        if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
            error("Extension APK failed SHA-256 verification for ${pkgName} v${versionCode}.")
        }
    }
}
