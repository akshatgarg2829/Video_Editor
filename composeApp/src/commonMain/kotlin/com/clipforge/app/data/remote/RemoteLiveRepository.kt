package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.LiveBox
import com.clipforge.app.domain.model.LiveSpan
import com.clipforge.app.domain.model.LiveView
import com.clipforge.app.domain.model.SeenThing
import com.clipforge.app.domain.repository.LiveRepository

/** The live view from the server (`/api/v1/jobs/{id}/live`). */
class RemoteLiveRepository(
    private val api: JobsApi,
    /** The server's address, to make the browser link absolute. */
    private val baseUrl: String,
) : LiveRepository {
    override suspend fun live(jobId: String): LiveView? = try {
        api.live(jobId).toDomain()
    } catch (e: ApiException.Http) {
        if (e.status == 404) null else throw e
    }

    override suspend fun frame(jobId: String): ByteArray? = try {
        api.liveFrame(jobId)
    } catch (e: ApiException.Http) {
        if (e.status == 404) null else throw e
    }

    override suspend fun browserLink(jobId: String): String? = try {
        baseUrl.trimEnd('/') + api.liveLink(jobId).path
    } catch (e: ApiException.Http) {
        if (e.status == 404) null else throw e
    }
}

fun LiveDto.toDomain() = LiveView(
    step = step,
    progress = progress,
    footageSeconds = footageSeconds,
    frameAt = frameAt,
    frameVersion = frameVersion,
    frameWidth = frameWidth,
    frameHeight = frameHeight,
    boxes = boxes.map { LiveBox(it.label, it.confidence, it.x1.toFloat(), it.y1.toFloat(), it.x2.toFloat(), it.y2.toFloat()) },
    sideways = sideways,
    brightness = brightness,
    piecesLooked = piecesLooked,
    seen = seen.map { SeenThing(it.label, it.seconds) },
    badShots = badShots.map { LiveSpan(it.start, it.end, it.label) },
    kind = kind,
    understood = understood,
    kept = kept.map { LiveSpan(it.start, it.end, it.label) },
    cut = cut.map { LiveSpan(it.start, it.end, it.label) },
    shorts = shorts.map { LiveSpan(it.start, it.end, it.label) },
    rendering = rendering,
    log = log,
    finished = finished,
    error = error,
)
