package com.clipforge.server.storage

import java.nio.file.Path
import java.time.Instant

/**
 * Where uploaded video files are kept. The database only stores each file's *key*
 * (its name in storage), never the bytes.
 *
 * Two implementations:
 * - [LocalFileStorage]: a folder on this computer. Nothing to install; the default.
 * - [S3FileStorage]: any S3-compatible storage (MinIO on your computer, Cloudflare R2,
 *   Amazon S3, Google Cloud Storage...). What you'd use once the server is online.
 *
 * The important idea is the **presigned upload**: the server never receives the video in
 * an API call. Instead it hands the app a short-lived link that allows exactly one thing
 * (putting one file, of one type, under one key), and the app sends the bytes there.
 */
interface FileStorage {
    /** A link the app can PUT the file to, valid until [expiresAt]. */
    fun presignUpload(key: String, contentType: String, sizeBytes: Long, expiresAt: Instant): PresignedUpload

    /** The size of the stored file in bytes, or null if there's no file under [key]. */
    suspend fun sizeOf(key: String): Long?

    /** Deletes the file if it exists. */
    suspend fun delete(key: String)

    /** Deletes every file whose key starts with [prefix] + "/" (e.g. all of one user's thumbnails). */
    suspend fun deleteFolder(prefix: String)

    /**
     * A link that lets anyone holding it *read* the file at [key] until [expiresAt], served as
     * [contentType]. The video player uses it: players fetch the file in pieces ("Range"
     * requests) and can't easily add our login header, so the link itself is the permission.
     */
    fun presignDownload(key: String, contentType: String, expiresAt: Instant): String

    /** Copies the stored file to [target] on this computer (the video worker needs a local file). */
    suspend fun download(key: String, target: Path)

    /** Stores the file at [source] under [key] (e.g. an edited video). */
    suspend fun upload(key: String, source: Path, contentType: String)
}

/** What the app needs to upload a file: where, how, and with which headers. */
data class PresignedUpload(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
)
