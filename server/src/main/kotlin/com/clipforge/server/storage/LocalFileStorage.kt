package com.clipforge.server.storage

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Keeps uploaded files in a folder on this computer ([directory], "uploads/" by default).
 *
 * It imitates how S3 presigned links work, so the app's code is the same for both:
 * the upload link points at this server (`PUT /api/v1/storage/{key}`) and carries an
 * expiry time and a **signature**. The signature is an HMAC: a fingerprint of
 * "key + expiry + size + type" made with a secret only the server knows. Change any part of
 * the link and the fingerprint no longer matches, so a link can't be reused for another file,
 * a bigger file, or after it expires. That's why the upload route needs no login token.
 */
class LocalFileStorage(
    private val directory: Path,
    signingSecret: String,
    private val clock: Clock,
) : FileStorage {

    private val key = SecretKeySpec(signingSecret.toByteArray(), "HmacSHA256")

    init {
        Files.createDirectories(directory)
    }

    override fun presignUpload(key: String, contentType: String, sizeBytes: Long, expiresAt: Instant): PresignedUpload {
        val expires = expiresAt.epochSecond
        val signature = sign(key, expires, sizeBytes, contentType)
        val query = "expires=$expires&size=$sizeBytes&type=${encode(contentType)}&signature=$signature"
        return PresignedUpload(
            url = "$ROUTE_PREFIX/$key?$query", // a path on this server; the app adds the address
            method = "PUT",
            headers = mapOf("Content-Type" to contentType),
        )
    }

    override fun presignDownload(key: String, contentType: String, expiresAt: Instant): String {
        val expires = expiresAt.epochSecond
        val signature = signDownload(key, expires, contentType)
        return "$ROUTE_PREFIX/$key?expires=$expires&type=${encode(contentType)}&signature=$signature"
    }

    /** Checks a download link. Returns null if it's fine, otherwise the reason it isn't. */
    fun verifyDownload(key: String, expires: Long?, contentType: String?, signature: String?): LinkProblem? {
        if (expires == null || contentType == null || signature == null || !isValidKey(key)) return LinkProblem.Invalid
        val expected = signDownload(key, expires, contentType)
        if (!MessageDigest.isEqual(expected.toByteArray(), signature.toByteArray())) return LinkProblem.Invalid
        if (clock.instant().epochSecond > expires) return LinkProblem.Expired
        return null
    }

    /** The stored file for [key], or null if there is none. Used to send it to a player. */
    fun fileOrNull(key: String): java.io.File? =
        pathOf(key).takeIf { Files.isRegularFile(it) }?.toFile()

    /** Checks an upload link. Returns null if it's fine, otherwise the reason it isn't. */
    fun verify(key: String, expires: Long?, sizeBytes: Long?, contentType: String?, signature: String?): LinkProblem? {
        if (expires == null || sizeBytes == null || contentType == null || signature == null || !isValidKey(key)) {
            return LinkProblem.Invalid
        }
        val expected = sign(key, expires, sizeBytes, contentType)
        // Compared in constant time, so the response time doesn't reveal how much of a guess was right.
        if (!MessageDigest.isEqual(expected.toByteArray(), signature.toByteArray())) return LinkProblem.Invalid
        if (clock.instant().epochSecond > expires) return LinkProblem.Expired
        return null
    }

    /**
     * Saves the request body under [key]. Accepts at most [maxBytes]; returns the number of
     * bytes written, or null if the body was bigger (nothing is kept then).
     *
     * Writes to a temporary file first and renames it at the end, so a half-finished upload
     * never looks like a complete file.
     */
    suspend fun write(key: String, body: ByteReadChannel, maxBytes: Long): Long? = withContext(Dispatchers.IO) {
        val target = pathOf(key)
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "upload-", ".part")
        try {
            var written = 0L
            val buffer = ByteArray(64 * 1024)
            Files.newOutputStream(temp).use { out ->
                while (true) {
                    val read = body.readAvailable(buffer)
                    if (read == -1) break
                    written += read
                    if (written > maxBytes) return@withContext null
                    out.write(buffer, 0, read)
                }
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            written
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override suspend fun sizeOf(key: String): Long? = withContext(Dispatchers.IO) {
        pathOf(key).takeIf { Files.isRegularFile(it) }?.let { Files.size(it) }
    }

    override suspend fun delete(key: String) {
        withContext(Dispatchers.IO) { Files.deleteIfExists(pathOf(key)) }
    }

    override suspend fun deleteFolder(prefix: String) {
        withContext(Dispatchers.IO) {
            val folder = pathOf(prefix)
            if (Files.isDirectory(folder)) folder.toFile().deleteRecursively()
        }
    }

    override suspend fun download(key: String, target: Path) {
        withContext(Dispatchers.IO) { Files.copy(pathOf(key), target, StandardCopyOption.REPLACE_EXISTING) }
    }

    override suspend fun upload(key: String, source: Path, contentType: String) {
        withContext(Dispatchers.IO) {
            val path = pathOf(key)
            Files.createDirectories(path.parent)
            Files.copy(source, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** The file for [key], refusing anything that could escape [directory] (like "../"). */
    private fun pathOf(key: String): Path {
        require(isValidKey(key)) { "Invalid storage key" }
        return directory.resolve(key).normalize().also { require(it.startsWith(directory.normalize())) }
    }

    private fun sign(key: String, expires: Long, sizeBytes: Long, contentType: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(this@LocalFileStorage.key) }
        val bytes = mac.doFinal("$key\n$expires\n$sizeBytes\n$contentType".toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // "GET" first, so an upload signature can never be used as a download one (or the other way round).
    private fun signDownload(key: String, expires: Long, contentType: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(this@LocalFileStorage.key) }
        val bytes = mac.doFinal("GET\n$key\n$expires\n$contentType".toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8)

    enum class LinkProblem { Invalid, Expired }

    companion object {
        const val ROUTE_PREFIX = "/api/v1/storage"
        private val KEY_PATTERN = Regex("^[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*$")
        fun isValidKey(key: String) = key.length <= 200 && KEY_PATTERN.matches(key)
    }
}
