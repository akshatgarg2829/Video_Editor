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
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)                 // the HTTP engine
    implementation(libs.ktor.server.content.negotiation)   // JSON in / JSON out
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.status.pages)          // errors -> clean JSON responses
    implementation(libs.ktor.server.call.logging)          // one log line per request
    implementation(libs.ktor.server.rate.limit)            // slows down password guessing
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

    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)         // runs the server in memory for tests
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.h2)                            // in-memory database for tests, no install needed
}

tasks.test {
    useJUnitPlatform()
}
