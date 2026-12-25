package com.clipforge.server.config

import com.clipforge.server.storage.S3Settings
import org.slf4j.LoggerFactory

/**
 * All server settings in one place. Values come from environment variables so the
 * same build can run on your laptop and on a real server with different secrets.
 */
data class AppConfig(
    val host: String,
    val port: Int,
    val jwt: JwtConfig,
    val loginRateLimit: RateLimitConfig,
    val database: DatabaseConfig,
    val uploads: UploadConfig = UploadConfig(),
    val jobs: JobConfig = JobConfig(),
    /** Where "forgot password" emails go out; null: they're written to the log instead. */
    val smtp: com.clipforge.server.account.SmtpConfig? = null,
    val account: AccountConfig = AccountConfig(),
    /** Creates demo@clipforge.ai (with its public password) and sample projects. Off in production. */
    val demoAccount: Boolean = true,
) {
    companion object {
        /** A secret that is only safe on your own machine. Never use it in production. */
        const val DEV_JWT_SECRET = "dev-only-secret-change-me-in-production-please"

        private val log = LoggerFactory.getLogger(AppConfig::class.java)

        /** Shortest JWT_SECRET accepted in production: 32 characters (256 bits for HMAC-SHA256). */
        const val MIN_SECRET_LENGTH = 32

        fun fromEnvironment(env: Map<String, String> = System.getenv()): AppConfig {
            // APP_ENV=production: the server is for real users, so unsafe development defaults are refused.
            val production = env["APP_ENV"].equals("production", ignoreCase = true)
            val secret = env["JWT_SECRET"]?.takeIf { it.isNotBlank() }
            if (production) {
                check(secret != null && secret.length >= MIN_SECRET_LENGTH) {
                    "APP_ENV=production needs JWT_SECRET set to a long random value (at least $MIN_SECRET_LENGTH characters)."
                }
                check(!env["BILLING_TEST_MODE"].equals("true", ignoreCase = true)) {
                    "BILLING_TEST_MODE can't be on with APP_ENV=production: anyone could make their account Pro for free."
                }
            }
            // On your PC the server only listens to this computer (the phone reaches it through adb
            // reverse; the emulator through 10.0.2.2). In production it listens on every address.
            val host = env["HOST"]?.takeIf { it.isNotBlank() } ?: if (production) "0.0.0.0" else "127.0.0.1"
            if (secret == null) {
                check(host in LOCAL_HOSTS) {
                    "JWT_SECRET isn't set, so the server would use the public development secret while listening on $host, " +
                        "where other computers can reach it and could forge logins. Set JWT_SECRET, or use HOST=127.0.0.1."
                }
                log.warn("JWT_SECRET is not set: using the development secret. Fine on your PC; set it before deploying.")
            }
            return AppConfig(
                demoAccount = env["DEMO_ACCOUNT"]?.toBooleanStrictOrNull() ?: !production,
                host = host,
                port = env["PORT"]?.toIntOrNull() ?: 8080,
                jwt = JwtConfig(
                    secret = secret ?: DEV_JWT_SECRET,
                    issuer = env["JWT_ISSUER"] ?: "clipforge-api",
                    audience = env["JWT_AUDIENCE"] ?: "clipforge-app",
                    accessTokenTtlSeconds = env["JWT_TTL_SECONDS"]?.toLongOrNull() ?: 3600,
                    refreshTokenTtlSeconds = env["REFRESH_TTL_SECONDS"]?.toLongOrNull() ?: JwtConfig.THIRTY_DAYS,
                ),
                loginRateLimit = RateLimitConfig(
                    // Per address. Generous, because many people share one address on mobile
                    // networks; guessing one account's password is stopped per email (LoginGuard).
                    maxAttempts = env["LOGIN_MAX_ATTEMPTS"]?.toIntOrNull() ?: 20,
                    perSeconds = env["LOGIN_WINDOW_SECONDS"]?.toLongOrNull() ?: 60,
                    trustProxy = env["TRUST_PROXY"].equals("true", ignoreCase = true),
                ),
                // Defaults match the local setup in server/README.md (database and user "clipforge").
                database = DatabaseConfig(
                    url = env["DATABASE_URL"] ?: "jdbc:postgresql://localhost:5432/clipforge",
                    user = env["DATABASE_USER"] ?: "clipforge",
                    password = env["DATABASE_PASSWORD"] ?: "clipforge",
                    maxPoolSize = env["DATABASE_POOL_SIZE"]?.toIntOrNull() ?: 10,
                ),
                uploads = UploadConfig(
                    maxUploadBytes = env["MAX_UPLOAD_MB"]?.toLongOrNull()?.let { it * 1024 * 1024 } ?: UploadConfig.TWO_GIGABYTES,
                    linkTtlSeconds = env["UPLOAD_LINK_TTL_SECONDS"]?.toLongOrNull() ?: 3600,
                    storage = storageFrom(env, secret ?: DEV_JWT_SECRET),
                ),
                smtp = env["SMTP_HOST"]?.takeIf { it.isNotBlank() }?.let { host ->
                    com.clipforge.server.account.SmtpConfig(
                        host = host,
                        port = env["SMTP_PORT"]?.toIntOrNull() ?: 587,
                        user = env["SMTP_USER"]?.takeIf { it.isNotBlank() },
                        password = env["SMTP_PASSWORD"],
                        from = env["MAIL_FROM"] ?: env["SMTP_USER"] ?: "no-reply@clipforge.app",
                    )
                },
                account = AccountConfig(
                    googleClientIds = env["GOOGLE_CLIENT_IDS"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                    playPackage = env["GOOGLE_PLAY_PACKAGE"]?.takeIf { it.isNotBlank() } ?: "com.clipforge.app",
                    playServiceAccountFile = env["GOOGLE_PLAY_SERVICE_ACCOUNT"]?.takeIf { it.isNotBlank() },
                    billingTestMode = env["BILLING_TEST_MODE"].equals("true", ignoreCase = true),
                    productIds = env["PLAY_PRODUCT_IDS"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOf("clipforge_pro_monthly", "clipforge_pro_yearly"),
                    firebaseServiceAccountFile = env["FIREBASE_SERVICE_ACCOUNT"]?.takeIf { it.isNotBlank() },
                    trainingEmails = env["TRAINING_COLLECT_EMAILS"].orEmpty().split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet(),
                ),
                jobs = JobConfig(
                    ffmpegPath = env["FFMPEG_PATH"] ?: "ffmpeg",
                    ffprobePath = env["FFPROBE_PATH"] ?: "ffprobe",
                    workDir = env["JOB_WORK_DIR"] ?: JobConfig.defaultWorkDir(),
                    whisperPath = env["WHISPER_PATH"] ?: "whisper-cli",
                    whisperModel = env["WHISPER_MODEL"]?.takeIf { it.isNotBlank() },
                    captionLanguage = env["CAPTION_LANGUAGE"] ?: "auto",
                    whisperThreads = env["WHISPER_THREADS"]?.toIntOrNull() ?: 4,
                    whisperVadModel = env["WHISPER_VAD_MODEL"]?.takeIf { it.isNotBlank() },
                    visionModel = env["VISION_MODEL"]?.takeIf { it.isNotBlank() },
                    visionThreads = env["VISION_THREADS"]?.toIntOrNull(),
                    // Claude plans edits only when an API key is set, unless EDIT_PLANNER=local.
                    claudeModel = if (!env["ANTHROPIC_API_KEY"].isNullOrBlank() && env["EDIT_PLANNER"] != "local") {
                        env["CLAUDE_MODEL"]?.takeIf { it.isNotBlank() } ?: com.clipforge.server.engine.ClaudePlanner.DEFAULT_MODEL
                    } else {
                        null
                    },
                ),
            )
        }

        private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "::1")

        /** STORAGE=s3 uses an S3 bucket (see README); anything else keeps files in a local folder. */
        private fun storageFrom(env: Map<String, String>, jwtSecret: String): StorageConfig =
            if (env["STORAGE"].equals("s3", ignoreCase = true)) {
                StorageConfig.S3(
                    S3Settings(
                        endpoint = env["S3_ENDPOINT"],
                        region = env["S3_REGION"] ?: "us-east-1",
                        bucket = env["S3_BUCKET"] ?: "clipforge-uploads",
                        accessKey = env["S3_ACCESS_KEY"] ?: error("S3_ACCESS_KEY is required when STORAGE=s3"),
                        secretKey = env["S3_SECRET_KEY"] ?: error("S3_SECRET_KEY is required when STORAGE=s3"),
                    ),
                )
            } else {
                StorageConfig.Local(
                    directory = env["UPLOAD_DIR"] ?: "uploads",
                    // Its own secret if given; otherwise derived from the JWT secret, so the two can't be swapped.
                    signingSecret = env["UPLOAD_SIGNING_SECRET"] ?: "uploads:$jwtSecret",
                )
            }
    }
}

/** Settings for the tokens the login API hands out. */
data class JwtConfig(
    val secret: String,
    val issuer: String,
    val audience: String,
    /** How long an access token (JWT) works. Short, because it can't be cancelled. */
    val accessTokenTtlSeconds: Long,
    /** How long a refresh token works. Each refresh starts this countdown again. */
    val refreshTokenTtlSeconds: Long = THIRTY_DAYS,
) {
    companion object {
        const val THIRTY_DAYS = 30L * 24 * 60 * 60
    }
}

/** How many login attempts one client may make in a time window. */
data class RateLimitConfig(
    val maxAttempts: Int,
    val perSeconds: Long,
    /** A reverse proxy sits in front: take the caller's address from X-Forwarded-For (see ClientAddress.kt). */
    val trustProxy: Boolean = false,
)

/** Where the database is and how to log in to it. */
data class DatabaseConfig(
    /** JDBC address: "jdbc:<database type>://<host>:<port>/<database name>". */
    val url: String,
    val user: String,
    val password: String,
    /** How many connections the server keeps open and reuses. */
    val maxPoolSize: Int,
)

/** Upload limits and where the files go. */
data class UploadConfig(
    /** The biggest file accepted, in bytes. */
    val maxUploadBytes: Long = TWO_GIGABYTES,
    /** How long an upload link works. Long enough for a slow connection to start a big file. */
    val linkTtlSeconds: Long = 3600,
    val storage: StorageConfig = StorageConfig.Local("uploads", "uploads:dev"),
) {
    companion object {
        const val TWO_GIGABYTES = 30L * 1024 * 1024 * 1024
    }
}

/** Where uploaded files are kept. */
sealed interface StorageConfig {
    /** A folder on this computer, relative to where the server runs (e.g. server/uploads). */
    data class Local(val directory: String, val signingSecret: String) : StorageConfig

    /** An S3-compatible bucket: MinIO, Cloudflare R2, Amazon S3... */
    data class S3(val settings: S3Settings) : StorageConfig
}

/**
 * Settings for the AI edit worker. FFmpeg must be installed (see server/README.md); if it isn't on
 * the PATH, give the full path to the programs, e.g. FFMPEG_PATH=C:\\ffmpeg\\bin\\ffmpeg.exe.
 */
data class JobConfig(
    val ffmpegPath: String = "ffmpeg",
    val ffprobePath: String = "ffprobe",
    /** Temporary files while a job runs. */
    val workDir: String = defaultWorkDir(),
    /** Object detection model (yolox_s.onnx) for seeing what's in each piece of video; null = only picture checks. */
    val visionModel: String? = null,
    /** CPU threads for object detection; null = half the cores. */
    val visionThreads: Int? = null,
    /** The whisper.cpp program that makes captions (see server/README.md, "Captions"). */
    val whisperPath: String = "whisper-cli",
    /** The Whisper model file, e.g. C:\\whisper\\ggml-base.bin. Null: captions are off. */
    val whisperModel: String? = null,
    /** "auto" detects the language; or force one, e.g. "en" or "hi". */
    val captionLanguage: String = "auto",
    val whisperThreads: Int = 4,
    /** Optional voice-activity model (ggml-silero-….bin): Whisper then only hears the parts with a voice. */
    val whisperVadModel: String? = null,
    /** The Claude model that plans edits; null: the built-in planner only. */
    val claudeModel: String? = null,
) {
    companion object {
        fun defaultWorkDir(): String = System.getProperty("java.io.tmpdir") + "/clipforge-jobs"
    }
}

/**
 * Google sign-in and Google Play purchases. GOOGLE_CLIENT_IDS: the OAuth client ids whose ID tokens
 * are accepted (the first one, the "Web application" client, is also given to the app). Purchases
 * are checked with a service account key (GOOGLE_PLAY_SERVICE_ACCOUNT, a JSON file path), or, for
 * trying it out, BILLING_TEST_MODE=true.
 */
data class AccountConfig(
    val googleClientIds: List<String> = emptyList(),
    val playPackage: String = "com.clipforge.app",
    val playServiceAccountFile: String? = null,
    val billingTestMode: Boolean = false,
    val productIds: List<String> = listOf("clipforge_pro_monthly", "clipforge_pro_yearly"),
    /** Accounts whose caption fixes are kept as speech-to-text training data (TRAINING_COLLECT_EMAILS). */
    val trainingEmails: Set<String> = emptySet(),
    /** Firebase service account key file for push notifications (FIREBASE_SERVICE_ACCOUNT); null = off. */
    val firebaseServiceAccountFile: String? = null,
)
