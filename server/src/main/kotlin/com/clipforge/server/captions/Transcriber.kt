package com.clipforge.server.captions

import java.nio.file.Path

/**
 * Turns the speech in a video into text with timings (speech-to-text).
 *
 * The real one is [WhisperTranscriber]; tests use a fake that answers instantly.
 */
interface Transcriber {
    /**
     * Listens to the video at [video] and returns what was said. [workDir] is a folder for
     * temporary files, deleted by the caller afterwards. Throws
     * [com.clipforge.server.video.VideoProcessingException] if it can't.
     */
    suspend fun transcribe(video: Path, workDir: Path): Transcript
}
