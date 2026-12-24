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
import com.clipforge.server.engine.AiEditEngine
import com.clipforge.server.engine.ClaudePlanner
import com.clipforge.server.engine.FfmpegRenderer
import com.clipforge.server.engine.MediaAnalyzer
import com.clipforge.server.engine.WhisperWordRecognizer
import com.clipforge.server.notifications.DatabaseNotificationRepository
import com.clipforge.server.account.AccountService
import com.clipforge.server.account.LogMailer
import com.clipforge.server.account.SmtpMailer
import com.clipforge.server.reports.ReportService
import com.clipforge.server.routes.appRoutes
import com.clipforge.server.routes.deviceRoutes
import com.clipforge.server.routes.liveRoutes
import com.clipforge.server.routes.liveWebRoutes
import io.ktor.server.routing.routing
import com.clipforge.server.routes.meRoutes
import com.clipforge.server.routes.studioRoutes
import com.clipforge.server.routes.trainingRoutes
import kotlinx.coroutines.cancel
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
import com.clipforge.server.plugins.configureBodyLimit
import com.clipforge.server.plugins.configureSerialization
import com.clipforge.server.plugins.configureStatusPages
import com.clipforge.server.routes.configureRouting
import com.clipforge.server.captions.CaptionService
import com.clipforge.server.captions.DatabaseCaptionRepository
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
    /** Tests pass a fake; normally the AI edit engine (FFmpeg + Whisper) does the editing. */
    videoProcessor: VideoProcessor? = null,
    /** Tests pass a fake to read the emails; normally SMTP (or the log). */
    mailer: com.clipforge.server.account.Mailer? = null,
    /** Tests pass a fake; normally Google's keys check the ID token (with GOOGLE_CLIENT_IDS). */
    googleVerifier: com.clipforge.server.account.GoogleTokenVerifier? = null,
    /** Tests pass a fake; normally Firebase Cloud Messaging (with FIREBASE_SERVICE_ACCOUNT). */
    pushSender: com.clipforge.server.notifications.PushSender? = null,
) {
    // 1. Plugins: cross-cutting behaviour that applies to every request.
    configureSerialization()
    configureBodyLimit()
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
    val profiles = com.clipforge.server.account.DatabaseProfileRepository(database)
    if (config.demoAccount) {
        runBlocking {
            DemoUser.ensureExists(userRepository, passwordHasher)
            profiles.setEmailVerified(DemoUser.ID, true)
            DemoProjects.ensureExist(projectRepository, clock)
        }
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
    val notificationRepository = DatabaseNotificationRepository(database)
    // Speech-to-text (word by word) with Whisper, only when a model file is configured. Without it
    // the engine still edits from sound and picture, but can't cut filler words or make captions.
    val speech = config.jobs.whisperModel?.let { model ->
        WhisperWordRecognizer(config.jobs.whisperPath, model, config.jobs.ffmpegPath, config.jobs.captionLanguage, config.jobs.whisperThreads, config.jobs.whisperVadModel)
    }
    log.info(
        when {
            speech == null -> "Speech-to-text: off (set WHISPER_MODEL for captions and filler-word removal)"
            config.jobs.whisperVadModel != null -> "Speech-to-text: on (Whisper, with voice detection)"
            else -> "Speech-to-text: on (Whisper)"
        },
    )
    // The optional Claude planner: only with an Anthropic API key (then transcripts are sent to Anthropic).
    val claude = config.jobs.claudeModel?.let { ClaudePlanner(it) }
    log.info(if (claude != null) "Edit planner: Claude (${config.jobs.claudeModel}) with the built-in planner as fallback" else "Edit planner: built-in")
    // Scene detection: what's in each half second (people, cars, bikes…) and dark, blurry or
    // sideways shots. The picture checks always run; objects need the model file (VISION_MODEL).
    val detector = config.jobs.visionModel?.let { model ->
        try {
            com.clipforge.server.engine.vision.YoloxDetector(
                Path.of(model), config.jobs.visionThreads ?: maxOf(1, Runtime.getRuntime().availableProcessors() / 2),
            ).also { log.info("Scene detection: on (objects with {}, plus dark/blurry/sideways checks)", Path.of(model).fileName) }
        } catch (e: Exception) {
            log.error("Scene detection: objects off (couldn't load VISION_MODEL: {})", e.message)
            null
        }
    }
    if (detector == null && config.jobs.visionModel == null) {
        log.info("Scene detection: dark/blurry checks only (set VISION_MODEL to also find objects and sideways shots)")
    }
    val scenes = com.clipforge.server.engine.vision.SceneAnalyzer(
        config.jobs.ffmpegPath, detector, config.jobs.visionModel?.let { Path.of(it).fileName.toString().substringBeforeLast('.') },
    )
    val engine = videoProcessor ?: AiEditEngine(
        MediaAnalyzer(config.jobs.ffmpegPath, config.jobs.ffprobePath, speech, scenes),
        FfmpegRenderer(config.jobs.ffmpegPath),
        smartPlanner = claude,
    )
    // Emails: codes and "your edit is ready" go by SMTP when SMTP_HOST is set, otherwise to the log.
    val mail = mailer ?: config.smtp?.let { SmtpMailer(it) } ?: LogMailer()
    log.info(if (config.smtp != null) "Email: SMTP via ${config.smtp.host}" else "Email: off (set SMTP_HOST); emails are written to the log")
    val emailScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    monitor.subscribe(ApplicationStopped) { emailScope.cancel() }
    // Tests (with their own mailer) send inline so they can read the email straight away.
    // Push notifications to the user's phones, with Firebase Cloud Messaging.
    val deviceTokens = com.clipforge.server.notifications.DatabaseDeviceTokenRepository(database)
    val push = pushSender ?: config.account.firebaseServiceAccountFile?.let { file ->
        try {
            com.clipforge.server.notifications.FcmPushSender(Path.of(file)).also { log.info("Push notifications: on (Firebase project {})", it.projectId) }
        } catch (e: Exception) {
            log.error("Push notifications: off (couldn't read FIREBASE_SERVICE_ACCOUNT: {})", e.message)
            null
        }
    }
    if (push == null && pushSender == null && config.account.firebaseServiceAccountFile == null) {
        log.info("Push notifications: off (set FIREBASE_SERVICE_ACCOUNT)")
    }
    val notifier = com.clipforge.server.notifications.Notifier(
        notificationRepository, userRepository, profiles, mail, scope = if (mailer == null) emailScope else null,
        push = push, devices = deviceTokens,
    )
    // Live view: what each running edit is doing, for the app and a browser page.
    val liveBoard = com.clipforge.server.engine.LiveBoard(config.jwt.secret, clock)
    val worker = JobWorker(
        jobRepository, projectRepository, mediaRepository, storage, engine,
        clock, Path.of(config.jobs.workDir),
        captions = captionRepository,
        notifications = notifier,
        live = liveBoard,
    )
    worker.start()
    // Stop the worker *before* the database closes (ApplicationStopPreparing comes first).
    monitor.subscribe(ApplicationStopPreparing) { worker.stop() }
    val usageMeter = com.clipforge.server.account.UsageMeter(jobRepository, mediaRepository, profiles, clock)
    // Speech-to-text training data from caption fixes (made below, once the Studio exists).
    var training: com.clipforge.server.training.CaptionTrainingService? = null
    val jobService = JobService(
        jobRepository, projectRepository, mediaRepository, clock, onQueued = worker::wakeUp,
        usage = usageMeter,
        settings = { profiles.get(it)?.settings },
        stopRunning = worker::cancel,
        onManualEdit = { userId, base, timeline -> training?.recordCorrections(userId, base, timeline) },
    )

    val playbackService = PlaybackService(
        projectRepository, jobRepository, mediaRepository, storage, clock,
        linkTtlSeconds = config.uploads.linkTtlSeconds,
    )

    // 4. Routes: which URL runs which code.
    val captionService = CaptionService(captionRepository)
    // Accounts: forgot-password codes go by email when SMTP_HOST is set, otherwise to the log.
    val accountService = AccountService(
        userRepository, passwordHasher, DatabaseRefreshTokenRepository(database), mediaRepository, storage, database,
        mail, clock, profiles,
    )
    val reportService = ReportService(jobRepository, mediaRepository, clock, usageMeter)
    val meService = com.clipforge.server.account.MeService(
        userRepository, profiles, mediaRepository, storage, usageMeter, clock, config.uploads.linkTtlSeconds,
        trainingEnabled = { training?.enabled(it) ?: false },
    )
    // Google sign-in: only with GOOGLE_CLIENT_IDS. Purchases: a Play service account, or test mode.
    val google = googleVerifier ?: config.account.googleClientIds.takeIf { it.isNotEmpty() }?.let { com.clipforge.server.account.JwksGoogleTokenVerifier(it) }
    val purchaseVerifier = when {
        config.account.playServiceAccountFile != null ->
            com.clipforge.server.account.GooglePlayVerifier(config.account.playPackage, Path.of(config.account.playServiceAccountFile))
        config.account.billingTestMode -> com.clipforge.server.account.TestPurchaseVerifier(clock).also {
            log.warn("BILLING_TEST_MODE is on: purchase tokens starting with \"test-\" make an account Pro. Never use this for real users.")
        }
        else -> null
    }
    log.info("Google sign-in: {}. Purchases: {}", if (google != null) "on" else "off (set GOOGLE_CLIENT_IDS)", if (purchaseVerifier != null) "on" else "off")
    val billingService = com.clipforge.server.account.BillingService(
        purchaseVerifier, config.account.productIds, profiles, meService, database, clock,
    )
    val studioService = com.clipforge.server.studio.StudioService(
        projectRepository, jobRepository, mediaRepository, storage, engine, jobService, clock,
        linkTtlSeconds = config.uploads.linkTtlSeconds,
        thumbnailLink = { key -> storage.presignDownload(key, "image/jpeg", clock.instant().plusSeconds(config.uploads.linkTtlSeconds)) },
        workDir = Path.of(config.jobs.workDir),
    )
    training = com.clipforge.server.training.CaptionTrainingService(
        config.account.trainingEmails, userRepository, jobRepository, projectRepository, mediaRepository, storage, studioService,
        database, clock, Path.of(config.jobs.workDir), engine,
    )
    if (config.account.trainingEmails.isNotEmpty()) log.info("Caption training data: collected for {} account(s)", config.account.trainingEmails.size)
    configureRouting(
        authService, projectService, mediaService, playbackService, captionService, storage as? LocalFileStorage, jobService,
        afterSignUp = { userId -> accountService.sendVerification(userId) },
    ) {
        appRoutes(jobService, playbackService, notificationRepository, reportService, accountService, clock)
        studioRoutes(studioService, jobService)
        trainingRoutes(training!!)
        deviceRoutes(deviceTokens, clock)
        liveRoutes(liveBoard)
        meRoutes(authService, accountService, meService, profiles, billingService, google, config.account.googleClientIds.firstOrNull())
    }
    // The live view's browser page (outside /api/v1: a signed link, no login).
    routing { liveWebRoutes(liveBoard) }
}
