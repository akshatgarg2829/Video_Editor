package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate

/**
 * The real [MediaRepository]: uploads the picked video to the server's storage.
 *
 * [upload] runs the three steps of [MediaApi] and turns them into [UploadState]s for the screen.
 * Any failure becomes [UploadState.Failed] with a message to show; nothing is thrown.
 */
class RemoteMediaRepository(
    private val api: MediaApi,
    private val reader: VideoFileReader,
    /** Download links for finished videos (several Shorts); null in tests that don't need it. */
    private val engine: EngineApi? = null,
) : MediaRepository {

    /** Media this app uploaded, so the next screen doesn't have to ask the server again. */
    private val known = mutableMapOf<String, MediaFile>()

    override fun upload(video: PickedVideo): Flow<UploadState> = channelFlow {
        send(UploadState.InProgress(video, 0))
        try {
            // 1. Ask for an upload link.
            val ticket = api.createUpload(
                CreateUploadRequestDto(video.fileName, video.mimeType, video.sizeBytes, video.durationSeconds),
            )
            // 2. Send the file, reporting progress.
            val body = try {
                reader.open(video.uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("ClipforgeApi: can't open ${video.uri}: ${e.message}")
                throw ApiException.UnexpectedResponse(Strings.Errors.VIDEO_UNREADABLE, e)
            }
            api.uploadFile(ticket.upload, body, video.sizeBytes, video.mimeType) { sent ->
                send(UploadState.InProgress(video, sent))
            }
            // 3. Tell the server it's there.
            val media = api.complete(ticket.media.id).toDomain()
            known[media.id] = media
            send(UploadState.Done(media))
        } catch (e: ApiException) {
            send(UploadState.Failed(video, e.message ?: Strings.Errors.REQUEST_FAILED))
        }
    }
        // Progress can arrive thousands of times a second; the screen only needs the latest.
        .conflate()

    override suspend fun playbackFor(projectId: String): VideoSource? = try {
        api.playback(projectId).toDomain()
    } catch (e: ApiException.Http) {
        // No video for this project (e.g. a sample project): show the placeholder, not an error.
        if (e.status == 404) null else throw e
    }

    override suspend fun sourceFor(mediaId: String): VideoSource? {
        val link = engine?.download(mediaId) ?: return null
        // A Short is a finished edit: its captions, if any, are drawn into the picture.
        return VideoSource(link.url, durationSeconds = 0, edited = true, burnedCaptions = true, mediaId = mediaId)
    }

    override suspend fun captionsFor(mediaId: String): List<Caption>? = try {
        api.captions(mediaId).segments.map { Caption(it.startMs, it.endMs, it.text) }
    } catch (e: ApiException.Http) {
        // 404: this video has no captions (they weren't asked for, or speech-to-text is off).
        if (e.status == 404) null else throw e
    }

    override suspend fun getMedia(id: String): MediaFile? {
        known[id]?.let { return it }
        return try {
            api.get(id).toDomain().also { known[id] = it }
        } catch (e: ApiException) {
            null
        }
    }
}

fun PlaybackDto.toDomain() = VideoSource(url = url, durationSeconds = durationSeconds, edited = edited, mediaId = mediaId, burnedCaptions = burnedCaptions)

fun MediaDto.toDomain() = MediaFile(id = id, fileName = fileName, sizeBytes = sizeBytes, durationSeconds = durationSeconds)
