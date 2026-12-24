import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The Clipforge backend: a plain Kotlin/JVM app running a Ktor web server.
plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization) // turns @Serializable classes into JSON
    application                             // adds `./gradlew :server:run`
}

group = "com.clipforge"
version = "0.1.0"

application {
    mainClass.set("com.clipforge.server.ApplicationKt")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // Newer versions of libraries that come in through others, for known security problems:
    // Netty (Ktor's network engine: request smuggling and denial-of-service fixes), Guava (via the
    // Google key library) and OpenTelemetry (via the Anthropic client). See docs/SECURITY_REVIEW.md.
    implementation(platform(libs.netty.bom))
    constraints {
        implementation(libs.guava) { because("GHSA-xxph-c9ww-hj94") }
        implementation(libs.opentelemetry.api) { because("GHSA-ccrj-gw8r-854m") }
    }
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)                 // the HTTP engine
    implementation(libs.ktor.server.content.negotiation)   // JSON in / JSON out
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.status.pages)          // errors -> clean JSON responses
    implementation(libs.ktor.server.call.logging)          // one log line per request
    implementation(libs.ktor.server.rate.limit)            // slows down password guessing
    implementation(libs.ktor.server.partial.content)       // "Range" requests, so players can seek
    implementation(libs.ktor.server.auth.jwt)              // JWT (access token) support
    implementation(libs.bcrypt)                            // password hashing

    // Database
    implementation(libs.exposed.core)                      // write SQL queries in Kotlin
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.java.time)                 // date/time columns
    implementation(libs.hikari)                            // connection pool
    implementation(libs.flyway.core)                       // versioned table changes (migrations)
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)                        // driver for PostgreSQL
    implementation(libs.logback.classic)
    implementation(libs.angus.mail)                        // sends "forgot password" emails (SMTP_HOST)
    implementation(libs.anthropic.java)                    // optional Claude edit planner (ANTHROPIC_API_KEY)
    implementation(libs.onnxruntime)                       // object detection in video frames (VISION_MODEL)

    // File storage for uploaded videos (S3, MinIO, Cloudflare R2...). Only the small built-in
    // HTTP client is used: the SDK's Netty and Apache clients are left out.
    implementation(libs.aws.s3) {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
        exclude(group = "software.amazon.awssdk", module = "apache-client")
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
    }
    implementation(libs.aws.url.connection.client)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)         // runs the server in memory for tests
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.h2)                            // in-memory database for tests, no install needed
}

tasks.test {
    useJUnitPlatform()
}
