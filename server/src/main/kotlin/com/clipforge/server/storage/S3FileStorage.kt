package com.clipforge.server.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.HeadObjectRequest
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Settings for S3-compatible storage. See server/README.md for MinIO on your computer. */
data class S3Settings(
    /** e.g. "http://localhost:9000" for MinIO; null for Amazon S3 itself. */
    val endpoint: String?,
    val region: String,
    val bucket: String,
    val accessKey: String,
    val secretKey: String,
)

/**
 * Keeps uploaded files in an S3 bucket, using the official AWS SDK. Works with anything that
 * speaks the S3 protocol: MinIO, Cloudflare R2, Amazon S3, Google Cloud Storage.
 *
 * The presigned link is signed with AWS "Signature Version 4": the same idea as
 * [LocalFileStorage]'s HMAC, but the storage service checks it, so the video never touches
 * this server at all.
 */
class S3FileStorage(private val settings: S3Settings, private val clock: Clock) : FileStorage {

    private val credentials = StaticCredentialsProvider.create(
        AwsBasicCredentials.create(settings.accessKey, settings.secretKey),
    )

    // Path-style URLs (http://host/bucket/key) work with MinIO and on any host name.
    private val s3Config = S3Configuration.builder().pathStyleAccessEnabled(true).build()

    private val presigner: S3Presigner = S3Presigner.builder()
        .region(Region.of(settings.region))
        .credentialsProvider(credentials)
        .serviceConfiguration(s3Config)
        .apply { settings.endpoint?.let { endpointOverride(URI.create(it)) } }
        .build()

    private val client: S3Client = S3Client.builder()
        .region(Region.of(settings.region))
        .credentialsProvider(credentials)
        .serviceConfiguration(s3Config)
        .httpClient(UrlConnectionHttpClient.create())
        .apply { settings.endpoint?.let { endpointOverride(URI.create(it)) } }
        .build()

    override fun presignUpload(key: String, contentType: String, sizeBytes: Long, expiresAt: Instant): PresignedUpload {
        val put = PutObjectRequest.builder()
            .bucket(settings.bucket)
            .key(key)
            .contentType(contentType) // signed: uploading with another type is refused
            .build()
        val presigned = presigner.presignPutObject(
            PutObjectPresignRequest.builder()
                .signatureDuration(Duration.between(clock.instant(), expiresAt))
                .putObjectRequest(put)
                .build(),
        )
        return PresignedUpload(
            url = presigned.url().toString(),
            method = "PUT",
            headers = mapOf("Content-Type" to contentType),
        )
    }

    override fun presignDownload(key: String, contentType: String, expiresAt: Instant): String {
        val get = GetObjectRequest.builder()
            .bucket(settings.bucket)
            .key(key)
            .responseContentType(contentType) // S3 answers with this type, so players recognise the video
            .build()
        return presigner.presignGetObject(
            GetObjectPresignRequest.builder()
                .signatureDuration(Duration.between(clock.instant(), expiresAt))
                .getObjectRequest(get)
                .build(),
        ).url().toString()
    }

    override suspend fun sizeOf(key: String): Long? = withContext(Dispatchers.IO) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(settings.bucket).key(key).build()).contentLength()
        } catch (e: NoSuchKeyException) {
            null
        } catch (e: S3Exception) {
            if (e.statusCode() == 404) null else throw e
        }
    }

    override suspend fun download(key: String, target: Path) {
        withContext(Dispatchers.IO) {
            Files.deleteIfExists(target) // the SDK refuses to overwrite
            client.getObject(GetObjectRequest.builder().bucket(settings.bucket).key(key).build(), target)
        }
    }

    override suspend fun upload(key: String, source: Path, contentType: String) {
        withContext(Dispatchers.IO) {
            client.putObject(
                PutObjectRequest.builder().bucket(settings.bucket).key(key).contentType(contentType).build(),
                RequestBody.fromFile(source),
            )
        }
    }

    override suspend fun delete(key: String) {
        withContext(Dispatchers.IO) {
            client.deleteObject(DeleteObjectRequest.builder().bucket(settings.bucket).key(key).build())
        }
    }

    override suspend fun deleteFolder(prefix: String) {
        withContext(Dispatchers.IO) {
            val list = software.amazon.awssdk.services.s3.model.ListObjectsV2Request.builder().bucket(settings.bucket).prefix("$prefix/").build()
            // Up to 1000 keys per delete request, which is also the size of one page of the listing.
            client.listObjectsV2Paginator(list).forEach { page ->
                val ids = page.contents().map { software.amazon.awssdk.services.s3.model.ObjectIdentifier.builder().key(it.key()).build() }
                if (ids.isNotEmpty()) {
                    client.deleteObjects(
                        software.amazon.awssdk.services.s3.model.DeleteObjectsRequest.builder().bucket(settings.bucket)
                            .delete(software.amazon.awssdk.services.s3.model.Delete.builder().objects(ids).build()).build(),
                    )
                }
            }
        }
    }
}
