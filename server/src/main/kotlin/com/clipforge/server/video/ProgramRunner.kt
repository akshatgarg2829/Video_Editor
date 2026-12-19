package com.clipforge.server.video

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

private val log = LoggerFactory.getLogger("com.clipforge.server.video.ProgramRunner")

/**
 * Runs an outside program (FFmpeg, Whisper...) the way you would in a terminal, and hands each
 * line it prints to [onLine] (its normal and error output together).
 *
 * - The program isn't installed: fails with [missingMessage].
 * - It exits with an error: logs its last lines and fails with [failedMessage].
 * - The coroutine is cancelled (server stopping): the program is stopped too.
 *
 * Both messages are shown to the user, so keep them friendly.
 */
internal suspend fun runProgram(
    command: List<String>,
    missingMessage: String,
    failedMessage: String,
    /** Folder the program runs in (relative file names are found there); null: the server's own. */
    directory: java.nio.file.Path? = null,
    onLine: suspend (String) -> Unit = {},
) = withContext(Dispatchers.IO) {
    val process = try {
        ProcessBuilder(command).redirectErrorStream(true).apply { if (directory != null) directory(directory.toFile()) }.start()
    } catch (e: IOException) {
        throw VideoProcessingException(missingMessage, e)
    }
    LiveProcesses.add(process)
    val tail = ArrayDeque<String>()
    try {
        process.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                ensureActive() // stop reading if the job was cancelled
                onLine(line)
                tail.addLast(line)
                if (tail.size > 15) tail.removeFirst()
            }
        }
        val exit = runInterruptible { process.waitFor() }
        if (exit != 0) {
            log.warn("{} failed ({}):\n{}", command.first(), exit, tail.joinToString("\n"))
            throw VideoProcessingException(failedMessage)
        }
    } catch (e: CancellationException) {
        process.destroyForcibly()
        throw e
    } finally {
        if (process.isAlive) process.destroyForcibly()
        LiveProcesses.remove(process)
    }
}

/**
 * The outside programs running right now. If the server is stopped mid-edit (Ctrl+C, or the
 * operating system asks it to stop), a JVM shutdown hook kills them, so no FFmpeg or Whisper
 * keeps running on its own. The job itself is picked up again on the next start
 * (see JobWorker.start).
 */
private object LiveProcesses {
    private val processes = java.util.concurrent.ConcurrentHashMap.newKeySet<Process>()

    init {
        Runtime.getRuntime().addShutdownHook(Thread { processes.forEach { it.destroyForcibly() } })
    }

    fun add(process: Process) { processes.add(process) }
    fun remove(process: Process) { processes.remove(process) }
}

/**
 * Like [runProgram], but the program's normal output is data (raw video frames), not text:
 * [onOutput] reads it as a stream. Its error output (FFmpeg's messages) is kept for the log.
 */
internal suspend fun runProgramStreaming(
    command: List<String>,
    missingMessage: String,
    failedMessage: String,
    onOutput: suspend (java.io.InputStream) -> Unit,
) = withContext(Dispatchers.IO) {
    val process = try {
        ProcessBuilder(command).start()
    } catch (e: IOException) {
        throw VideoProcessingException(missingMessage, e)
    }
    LiveProcesses.add(process)
    val tail = java.util.concurrent.ConcurrentLinkedDeque<String>()
    // Error output is read on its own thread, so a chatty FFmpeg never blocks.
    val errors = Thread {
        try {
            process.errorStream.bufferedReader().forEachLine { line ->
                tail.addLast(line)
                while (tail.size > 15) tail.pollFirst()
            }
        } catch (_: IOException) {
        }
    }.apply { isDaemon = true; start() }
    try {
        process.inputStream.use { onOutput(it) }
        val exit = runInterruptible { process.waitFor() }
        if (exit != 0) {
            errors.join(1000)
            log.warn("{} failed ({}):\n{}", command.first(), exit, tail.joinToString("\n"))
            throw VideoProcessingException(failedMessage)
        }
    } catch (e: CancellationException) {
        process.destroyForcibly()
        throw e
    } finally {
        if (process.isAlive) process.destroyForcibly()
        LiveProcesses.remove(process)
    }
}
