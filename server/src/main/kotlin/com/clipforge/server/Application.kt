package com.clipforge.server

import com.clipforge.server.auth.AuthService
import com.clipforge.server.auth.BCryptPasswordHasher
import com.clipforge.server.auth.DatabaseRefreshTokenRepository
import com.clipforge.server.auth.DatabaseUserRepository
import com.clipforge.server.auth.DemoUser
import com.clipforge.server.auth.JwtTokenService
import com.clipforge.server.auth.RefreshTokenService
import com.clipforge.server.config.AppConfig
import com.clipforge.server.config.StorageConfig
import com.clipforge.server.db.DatabaseFactory
import com.clipforge.server.jobs.DatabaseJobRepository
import com.clipforge.server.jobs.JobService
import com.clipforge.server.jobs.JobWorker
import com.clipforge.server.media.DatabaseMediaRepository
import com.clipforge.server.video.FfmpegVideoProcessor
import com.clipforge.server.video.VideoProcessor
import com.clipforge.server.media.MediaService
import com.clipforge.server.media.PlaybackService
import com.clipforge.server.storage.LocalFileStorage
import com.clipforge.server.storage.S3FileStorage
import com.clipforge.server.projects.DatabaseProjectRepository
import com.clipforge.server.projects.DemoProjects
import com.clipforge.server.projects.ProjectService
import com.clipforge.server.plugins.configureMonitoring
import com.clipforge.server.plugins.configureRateLimits
import com.clipforge.server.plugins.configureSecurity
import com.clipforge.server.plugins.configureSerialization
import com.clipforge.server.plugins.configureStatusPages
import com.clipforge.server.routes.configureRouting
import com.clipforge.server.captions.CaptionService
import com.clipforge.server.captions.DatabaseCaptionRepository
import com.clipforge.server.captions.Transcriber
import com.clipforge.server.captions.WhisperTranscriber
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopPreparing
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import java.time.Clock

/**
 * Entry point: `./gradlew :server:run` starts this.
 * It reads the settings, then starts a Netty web server that runs [module].
 */
fun main() {
    val config = AppConfig.fromEnvironment()
    embeddedServer(Netty, port = config.port, host = config.host) {
        module(config)
    }.start(wait = true)
}

/**
 * Builds the whole server: installs the plugins, creates the objects the routes need
 * (by hand, so you can see every piece) and registers the routes.
 *
 * Tests call this same function with their own [config], so they test the real server.
 */
fun Application.module(
    config: AppConfig = AppConfig.fromEnvironment(),
    /** Tests pass a fake; normally FFmpeg does the editing. */
    videoProcessor: VideoProcessor? = null,
    /** Tests pass a fake; normally Whisper makes captions, if WHISPER_MODEL is set. */
    transcriber: Transcriber? = null,
) {
    // 1. Plugins: cross-cutting behaviour that applies to every request.
    configureSerialization()
    configureMonitoring()
    configureStatusPages()
    configureRateLimits(config)
    configureSecurity(config.jwt)

    // 2. Database: connect, create/update the tables, and close it when the server stops.
    val databaseFactory = DatabaseFactory(config.database)
    val database = databaseFactory.connect()
    monitor.subscribe(ApplicationStopped) { databaseFactory.close() }

    // 3. Dependencies, wired by hand. The order mirrors the layers:
    //    repository (data)  ->  service (business rules)  ->  routes (HTTP).
    val clock = Clock.systemUTC()
    val passwordHasher = BCryptPasswordHasher()
    val userRepository = DatabaseUserRepository(database)
    val projectRepository = DatabaseProjectRepository(database)
    runBlocking {
        DemoUser.ensureExists(userRepository, passwordHasher)
        DemoProjects.ensureExist(projectRepository, clock)
    }
    val tokenService = JwtTokenService(config.jwt, clock)
    val refreshTokenService = RefreshTokenService(
        DatabaseRefreshTokenRepository(database), clock, config.jwt.refreshTokenTtlSeconds,
    )
    val authService = AuthService(userRepository, passwordHasher, tokenService, refreshTokenService)


    // Uploaded videos: a folder on this computer, or an S3 bucket (see UploadConfig).
    val storage = when (val s = config.uploads.storage) {
        is StorageConfig.Local -> LocalFileStorage(Path.of(s.directory).toAbsolutePath(), s.signingSecret, clock)
        is StorageConfig.S3 -> S3FileStorage(s.settings, clock)
    }
    log.info("Uploads are stored in: {}", when (storage) {
        is LocalFileStorage -> "the folder " + (config.uploads.storage as StorageConfig.Local).directory
        else -> "S3 bucket " + (config.uploads.storage as StorageConfig.S3).settings.bucket
    })
    val mediaService = MediaService(
        DatabaseMediaRepository(database), storage, clock,
        maxUploadBytes = config.uploads.maxUploadBytes,
        uploadLinkTtlSeconds = config.uploads.linkTtlSeconds,
    )

    // Thumbnail links change once an hour (not on every request), so the app can cache the pictures.
    val projectService = ProjectService(projectRepository, clock, thumbnailLink = { key ->
        val hour = clock.instant().epochSecond / 3600
        storage.presignDownload(key, "image/jpeg", java.time.Instant.ofEpochSecond((hour + 2) * 3600))
    })

    // AI edits: a background worker runs queued jobs with FFmpeg (see jobs/JobWorker.kt).
    val mediaRepository = DatabaseMediaRepository(database)
    val jobRepository = DatabaseJobRepository(database)
    val captionRepository = DatabaseCaptionRepository(database)
    // Captions: speech-to-text with Whisper, only when a model file is configured.
    val speechToText = transcriber ?: config.jobs.whisperModel?.let { model ->
        WhisperTranscriber(config.jobs.whisperPath, model, config.jobs.ffmpegPath, config.jobs.captionLanguage, config.jobs.whisperThreads, config.jobs.whisperVadModel)
    }
    log.info(
        when {
            speechToText == null -> "Captions: off (set WHISPER_MODEL to turn them on)"
            config.jobs.whisperVadModel != null -> "Captions: on (Whisper, with voice detection)"
            else -> "Captions: on (Whisper)"
        },
    )
    val worker = JobWorker(
        jobRepository, projectRepository, mediaRepository, storage,
        videoProcessor ?: FfmpegVideoProcessor(config.jobs.ffmpegPath, config.jobs.ffprobePath),
        clock, Path.of(config.jobs.workDir),
        captions = captionRepository,
        transcriber = speechToText,
    )
    worker.start()
    // Stop the worker *before* the database closes (ApplicationStopPreparing comes first).
    monitor.subscribe(ApplicationStopPreparing) { worker.stop() }
    val jobService = JobService(jobRepository, projectRepository, mediaRepository, clock, onQueued = worker::wakeUp)

    val playbackService = PlaybackService(
        projectRepository, jobRepository, mediaRepository, storage, clock,
        linkTtlSeconds = config.uploads.linkTtlSeconds,
    )

    // 4. Routes: which URL runs which code.
    val captionService = CaptionService(captionRepository)
    configureRouting(authService, projectService, mediaService, playbackService, captionService, storage as? LocalFileStorage, jobService)
}
