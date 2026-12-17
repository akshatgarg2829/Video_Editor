package com.clipforge.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.clipforge.app.data.remote.GallerySaver
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Saves exported videos where the phone's gallery shows them, without asking for any permission:
 * - Android 10 and newer: into Movies/Clipforge through MediaStore (apps may add their own files there).
 * - Older Android: into the app's own Movies folder, shared through a FileProvider (writing to the
 *   shared Movies folder would need the storage permission on those versions).
 */
class AndroidGallerySaver(private val context: Context) : GallerySaver {

    override suspend fun saveVideo(fileName: String, sizeBytes: Long, source: ByteReadChannel, onProgress: (Long) -> Unit): String =
        withContext(Dispatchers.IO) {
            val input = source.toInputStream()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(fileName, input, onProgress) else saveToAppFolder(fileName, input, onProgress)
        }

    override suspend fun saveImage(fileName: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Clipforge")
            }
            val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("Couldn't create the picture in the gallery")
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Couldn't write the picture")
            uri.toString()
        } else {
            val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir, "Clipforge").apply { mkdirs() }
            val file = File(folder, fileName)
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, context.packageName + ".files", file).toString()
        }
    }

    override fun cacheBytes(): Long = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    override fun clearCache() {
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun saveToMediaStore(fileName: String, input: InputStream, onProgress: (Long) -> Unit): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Clipforge")
            // Hidden from other apps until it's complete.
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("Couldn't create the video in the gallery")
        try {
            resolver.openOutputStream(uri)?.use { out -> copy(input, out, onProgress) } ?: error("Couldn't write the video")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri.toString()
        } catch (e: Exception) {
            resolver.delete(uri, null, null) // don't leave half a video in the gallery
            throw e
        }
    }

    private fun saveToAppFolder(fileName: String, input: InputStream, onProgress: (Long) -> Unit): String {
        val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir, "Clipforge").apply { mkdirs() }
        val file = File(folder, fileName)
        file.outputStream().use { out -> copy(input, out, onProgress) }
        return FileProvider.getUriForFile(context, context.packageName + ".files", file).toString()
    }

    private fun copy(input: InputStream, out: OutputStream, onProgress: (Long) -> Unit) {
        val buffer = ByteArray(256 * 1024)
        var total = 0L
        var lastReported = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            total += n
            if (total - lastReported >= 1_000_000) {
                onProgress(total)
                lastReported = total
            }
        }
        onProgress(total)
    }
}
