package com.clipforge.server.captions

sealed interface CaptionsResult {
    data class Success(val captions: CaptionsDto) : CaptionsResult
    /** The video has no captions: none were asked for, or making them failed. */
    data object NoCaptions : CaptionsResult
}

/** The business rules behind `GET /api/v1/media/{id}/captions`. */
class CaptionService(private val captions: CaptionRepository) {
    suspend fun forMedia(userId: String, mediaId: String): CaptionsResult {
        // find() only returns this user's captions: someone else's look exactly like "none".
        val transcript = captions.find(userId, mediaId) ?: return CaptionsResult.NoCaptions
        return CaptionsResult.Success(transcript.toDto(mediaId))
    }
}
